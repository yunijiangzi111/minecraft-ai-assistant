package mcassistant.core;

import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.LocalAnswerProvider;
import mcassistant.core.local.PresetCatalog;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 在玩家本机提交本地查询或模型问答，并按问答公开开关选择显示位置。
 * 会改变世界的白名单预设仍由独立确认命令执行。
 */
public final class QueryEngine {
    public static final int MAX_QUESTION_CHARS = 180;

    private final Consumer<String> localChat;
    private final Consumer<String> publicChat;
    private final Supplier<AssistantSettings> settingsSupplier;
    private final Supplier<String> keySupplier;
    private final Supplier<String> searchKeySupplier;
    private final ChatClient client;
    private final Diagnostics diagnostics;
    private final Executor background;
    private final Executor clientThread;

    private LocalAnswerProvider localProvider = question -> null;
    private Consumer<String> commandRunner = command -> {
    };

    private Supplier<?> proposalContext = () -> null;
    private Predicate<String> proposalAllowed = command -> false;
    private BiConsumer<String, String> confirmationControls = (token, command) -> {};
    private Function<String, Action> actionResolver = question -> null;
    private Supplier<List<String>> commandRoots = List::of;
    private Function<String, String> commandUsage = root -> "";

    public void setCommandCatalog(Supplier<List<String>> roots, Function<String, String> usage) {
        commandRoots = roots;
        commandUsage = usage;
    }
    private PendingCommand pendingCommand;
    private int proposalRevision;
    private boolean publicAnswers;
    private boolean publicReply;
    private int requests;
    private int nextId = 1;
    private volatile int generation;
    private boolean inFlight;

    private record PendingCommand(String token, String command, LevelProposal proposal, Object context,
                                  int requestId, boolean announced, Action action) {}

    /** 只在玩家确认后调用 execute。无法执行时，仅显示说明。 */
    public record Action(String preview, Runnable execute) {}

    public void setActionResolver(Function<String, Action> resolver) {
        this.actionResolver = Objects.requireNonNull(resolver);
    }

    public QueryEngine(Consumer<String> localChat,
                       Consumer<String> publicChat,
                       Supplier<AssistantSettings> settingsSupplier,
                       Supplier<String> keySupplier,
                       Supplier<String> searchKeySupplier,
                       ChatClient client,
                       Diagnostics diagnostics,
                       Executor background,
                       Executor clientThread) {
        this.localChat = localChat;
        this.publicChat = publicChat;
        this.settingsSupplier = settingsSupplier;
        this.keySupplier = keySupplier;
        this.searchKeySupplier = searchKeySupplier;
        this.client = client;
        this.diagnostics = diagnostics;
        this.background = background;
        this.clientThread = clientThread;
    }

    /** 本地数据查询入口（Minecraft 层实现）；不设置时本地级直接跳过。 */
    public void setLocalProvider(LocalAnswerProvider provider) {
        this.localProvider = provider == null ? question -> null : provider;
    }

    /** 本地预设的执行入口（Minecraft 层实现，走玩家自己的命令通道，权限由服务器校验）。 */
    public void setCommandRunner(Consumer<String> runner) {
        this.commandRunner = runner == null ? command -> {
        } : runner;
    }

    public void setProposalChecks(Supplier<?> context, Predicate<String> allowed) {
        this.proposalContext = context;
        this.proposalAllowed = allowed;
    }

    public void setConfirmationControls(BiConsumer<String, String> controls) {
        this.confirmationControls = controls;
    }

    /** 提交问答。会改变世界的操作都需要再确认。 */
    public void submit(String raw) {
        cancelPreset();
        String question = raw == null ? "" : raw.strip();
        String error = questionError(question);
        if (error != null) {
            localChat.accept("[AI] " + error);
            return;
        }
        String key = keySupplier.get();
        String searchKey = searchKeySupplier.get();
        if (Redactor.hasSensitive(question, key, searchKey)) {
            localChat.accept("[AI] 问题包含疑似密钥或凭据，已拒绝提交");
            return;
        }
        LocalAnswer local = localProvider.answer(question);
        if (local != null) {
            answerLocal(question, local, key, searchKey);
            return;
        }
        LevelProposal.Intent intent = LevelProposal.identify(question);
        if (intent != null) {
            if (intent.notice() != null) {
                localChat.accept("[AI 提案] " + intent.notice());
            } else {
                askModel(question, key, searchKey, intent.expected());
            }
            return;
        }
        PresetCatalog.PresetAction preset = PresetCatalog.match(question);
        if (preset != null) {
            previewPreset(preset);
            return;
        }
        Action action = actionResolver.apply(question);
        if (action != null) {
            Object context = proposalContext.get();
            if (action.execute() == null || context == null) {
                localChat.accept("[AI] " + (context == null ? "请先进入世界" : action.preview()));
                return;
            }
            pendingCommand = new PendingCommand(UUID.randomUUID().toString(), action.preview(), null,
                    context, 0, false, action);
            confirmationControls.accept(pendingCommand.token(), action.preview());
            return;
        }
        askModel(question, key, searchKey, null);
    }

    private void answerLocal(String question, LocalAnswer answer, String key, String searchKey) {
        if (!answer.isAvailable()) {
            localChat.accept("[AI 本地] " + Redactor.scrubForSharing(answer.unavailableReason(), key, searchKey));
            return;
        }
        String joined = Redactor.scrubForSharing(String.join("；", answer.lines()), key, searchKey);
        List<String> chunks = ChatText.chunks(joined);
        if (chunks.isEmpty()) {
            localChat.accept("[AI 本地] 本地答案为空");
            return;
        }
        int id = nextId++;
        Consumer<String> output = publicAnswers ? publicChat : localChat;
        output.accept("[AI #" + id + " 提问] " + question);
        for (int i = 0; i < chunks.size(); i++) {
            String prefix = i == 0 ? "[AI #" + id + " 本地] " : "[AI #" + id + " 本地·续] ";
            output.accept(prefix + chunks.get(i));
        }
    }

    private void previewPreset(PresetCatalog.PresetAction preset) {
        PendingCommand pending = new PendingCommand(UUID.randomUUID().toString(), preset.command(), null, proposalContext.get(), 0, false, null);
        pendingCommand = pending;
        localChat.accept("[AI 预设] /" + preset.command());
        confirmationControls.accept(pending.token(), pending.command());
    }

    private void askModel(String question, String key, String searchKey, LevelProposal expected) {
        if (inFlight) {
            localChat.accept("[AI] 上一个请求仍在进行，请稍后再试");
            return;
        }
        Object context = proposalContext.get();
        if (expected != null && (context == null || !proposalAllowed.test(expected.command()))) {
            proposalUnavailable();
            return;
        }
        AssistantSettings settings = settingsSupplier.get();
        if (settings == null || !settings.isConfigured()) {
            localChat.accept("[AI] 尚未完成配置，请按 F8 打开设置");
            return;
        }
        if (key == null || key.isBlank()) {
            localChat.accept("[AI] 本机没有可用的 API Key，请按 F8 打开设置重新保存");
            return;
        }
        String endpointError = AssistantSettings.endpointError(settings.endpoint(), key);
        if (endpointError == null) {
            endpointError = AssistantSettings.endpointError(settings.endpoint(), searchKey);
        }
        if (endpointError != null) {
            localChat.accept("[AI] " + endpointError);
            return;
        }
        if (Redactor.hasSensitive(settings.model(), key, searchKey)) {
            localChat.accept("[AI] 模型配置包含疑似密钥或凭据，请按 F8 更正");
            return;
        }

        String modelQuestion = question;
        if (expected == null) {
            String facts = localProvider.modelContext(question);
            if (!facts.isBlank() && !Redactor.hasSensitive(facts, key, searchKey)) {
                modelQuestion = question + "\n\n当前客户端提供的游戏数据（只覆盖本次匹配项）：\n" + facts;
            }
        }
        String submittedQuestion = modelQuestion;
        int id = nextId++;
        inFlight = true;
        publicReply = publicAnswers;
        requests++;
        int startedGeneration = generation;
        int startedRevision = proposalRevision;
        Consumer<String> output = publicReply ? publicChat : localChat;
        if (expected == null && context != null) {
            List<String> roots = commandRoots.get().stream()
                    .filter(name -> !Redactor.hasSensitive(name, key, searchKey)).toList();
            if (!roots.isEmpty()) {
                Plan plan = new Plan(id, startedGeneration, startedRevision, context, settings, key, searchKey, question, submittedQuestion);
                planCommand(plan, String.join(" ", roots), null);
                return;
            }
        }
        output.accept("[AI #" + id + " 提问] " + question);
        background.execute(() -> {
            if (generation != startedGeneration) return;
            long start = System.nanoTime();
            ApiResult result = askSafely(settings, key, submittedQuestion, expected != null);
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            clientThread.execute(() -> finish(startedGeneration, id, settings.endpoint(), key, searchKey,
                    result, elapsedMs, expected, context, startedRevision));
        });
    }

    private record Plan(int id, int generation, int revision, Object context, AssistantSettings settings,
                        String key, String searchKey, String originalQuestion, String question) {}

    private void planCommand(Plan plan, String guide, String root) {
        planCommand(plan, guide, root, false);
    }

    private void planCommand(Plan plan, String guide, String root, boolean retry) {
        background.execute(() -> {
            if (generation != plan.generation()) return;
            long start = System.nanoTime();
            ApiResult response;
            try {
                response = client.plan(plan.settings().endpoint(), plan.settings().model(), plan.key(),
                        plan.question(), guide, root != null);
            } catch (RuntimeException failure) {
                response = ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
            }
            ApiResult result = response;
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            clientThread.execute(() -> {
                if (!retry && result != null && result.outcome() == ApiOutcome.INVALID_RESPONSE
                        && generation == plan.generation() && proposalRevision == plan.revision()
                        && Objects.equals(plan.context(), proposalContext.get())) {
                    requests++;
                    String hint = root == null ? "inspect_game_command，参数 root" : "preview_game_command，参数 command";
                    planCommand(plan, guide + "\n上次响应格式无效。需要操作时只返回一个工具调用：" + hint
                            + "，参数必须是单个字符串字段。", root, true);
                    return;
                }
                acceptPlan(plan, root, result, elapsed);
            });
        });
    }

    private void acceptPlan(Plan plan, String root, ApiResult result, long elapsed) {
        if (generation != plan.generation()) return;
        if (proposalRevision != plan.revision() || !Objects.equals(plan.context(), proposalContext.get())) {
            inFlight = false;
            return;
        }
        if (root == null && result != null && result.outcome() == ApiOutcome.TOOL_UNAVAILABLE) {
            localChat.accept("[AI] 当前模型接口未接受指令工具，本次按普通问答处理。");
            requests++;
            background.execute(() -> {
                if (generation != plan.generation()) return;
                long start = System.nanoTime();
                ApiResult answer = askSafely(plan.settings(), plan.key(), plan.question(), false);
                long duration = (System.nanoTime() - start) / 1_000_000;
                clientThread.execute(() -> acceptPlan(plan, "", answer, duration));
            });
            return;
        }
        if (result == null || result.directive() == null) {
            (publicReply ? publicChat : localChat).accept("[AI #" + plan.id() + " 提问] " + plan.originalQuestion());
            finish(generation, plan.id(), plan.settings().endpoint(), plan.key(), plan.searchKey(),
                    result, elapsed, null, plan.context(), plan.revision());
            return;
        }
        String value = result.directive();
        if (value.startsWith("/")) value = value.substring(1);
        if (!Redactor.hasSensitive(value, plan.key(), plan.searchKey()) && validCommandText(value)) {
            if (root == null && commandRoots.get().contains(value)) {
                String syntax = commandUsage.apply(value);
                if (!syntax.isBlank() && !Redactor.hasSensitive(syntax, plan.key(), plan.searchKey())) {
                    requests++;
                    planCommand(plan, syntax, value);
                    return;
                }
            } else if (root != null && (value.equals(root) || value.startsWith(root + " "))
                    && commandRoots.get().contains(root) && proposalAllowed.test(value)) {
                inFlight = false;
                String command = value;
                Action action = new Action("/" + command, () -> {
                    if (commandRoots.get().contains(root) && proposalAllowed.test(command)) {
                        commandRunner.accept(command);
                        localChat.accept("[AI] 已提交 /" + command);
                    } else {
                        proposalUnavailable();
                    }
                });
                pendingCommand = new PendingCommand(UUID.randomUUID().toString(), command, null, plan.context(),
                        plan.id(), false, action);
                confirmationControls.accept(pendingCommand.token(), action.preview());
                return;
            }
        }
        inFlight = false;
        localChat.accept("[AI] 生成的指令未通过当前游戏的命令校验。");
    }

    private static boolean validCommandText(String text) {
        return !text.isBlank() && text.length() <= 256 && text.equals(text.strip())
                && text.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                        || c == '§' || c == 0x2028 || c == 0x2029);
    }

    /** 每个本地按钮只对显示它的那条待确认操作有效。 */
    public void clickConfirmation(String token, boolean confirm) {
        PendingCommand pending = pendingCommand;
        if (pending == null || !pending.token().equals(token)) {
            localChat.accept("[AI] 这条操作已失效");
            return;
        }
        if (confirm) {
            apply();
        } else {
            cancel();
            localChat.accept("[AI] 已取消操作");
        }
    }

    /** 先消费待确认项，再通过玩家连接提交一次。 */
    public void apply() {
        PendingCommand pending = pendingCommand;
        if (pending == null) {
            localChat.accept("[AI] 没有待执行的本地预设或操作提案");
            return;
        }
        cancelPreset();
        if (pending.context() != null && !Objects.equals(pending.context(), proposalContext.get())) {
            localChat.accept("[AI] 世界或角色已变更，请重新提出操作");
            return;
        }
        if (pending.action() != null) {
            pending.action().execute().run();
            return;
        }
        if (pending.proposal() != null
                && !proposalAllowed.test(pending.command())) {
            proposalUnavailable();
            return;
        }
        commandRunner.accept(pending.command());
        String submitted = "已提交 /" + pending.command() + "，执行结果由游戏返回";
        if (pending.announced() && publicAnswers) {
            publicChat.accept("[AI #" + pending.requestId() + " 状态] " + submitted);
        } else {
            localChat.accept("[AI 本地] " + submitted);
        }
    }

    private void proposalUnavailable() {
        localChat.accept("[AI 提案] 当前连接无法使用这条命令，请检查权限和服务端是否提供该指令");
    }

    private ApiResult askSafely(AssistantSettings settings, String key, String question, boolean proposal) {
        try {
            return proposal
                    ? client.proposeLevel(settings.endpoint(), settings.model(), key, question)
                    : client.ask(settings.endpoint(), settings.model(), key, question);
        } catch (RuntimeException e) {
            return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
        }
    }

    private void finish(int startedGeneration, int id, String endpoint, String key, String searchKey,
                        ApiResult result, long elapsedMs, LevelProposal expected, Object context, int startedRevision) {
        ApiOutcome outcome = result == null ? ApiOutcome.INVALID_RESPONSE : result.outcome();
        if (startedGeneration != generation) {
            // 断线或换世界：丢弃迟到结果，只在诊断里留痕。
            diagnostics.record("#" + id, outcome, elapsedMs, endpoint);
            return;
        }
        inFlight = false;
        if (expected != null
                && (startedRevision != proposalRevision || !Objects.equals(context, proposalContext.get()))) {
            diagnostics.record("#" + id, outcome, elapsedMs, endpoint);
            return;
        }
        Consumer<String> output = publicReply ? publicChat : localChat;
        if (outcome == ApiOutcome.SUCCESS && result != null && result.proposal() != null) {
            if (result.proposal().equals(expected)) {
                previewProposal(expected, context, id);
            } else {
                outcome = ApiOutcome.INVALID_RESPONSE;
            }
            diagnostics.record("#" + id, outcome, elapsedMs, endpoint);
            if (outcome != ApiOutcome.SUCCESS) {
                localChat.accept("[AI 诊断] #" + id + " " + outcome.code() + " " + elapsedMs + "ms");
                localChat.accept("[AI 提案] 模型返回的等级类型或数量与请求不一致");
            }
            return;
        }
        if (outcome == ApiOutcome.SUCCESS) {
            String answer = result.answer();
            String readable = ChatText.plainReply(answer);
            if (Redactor.hasSensitive(answer, key, searchKey) || Redactor.hasSensitive(readable, key, searchKey)) {
                diagnostics.record("#" + id, ApiOutcome.UNSAFE_CONTENT, elapsedMs, endpoint);
                output.accept("[AI #" + id + " 状态] " + ApiOutcome.UNSAFE_CONTENT.publicText());
                localChat.accept("[AI 诊断] #" + id + " UNSAFE_CONTENT " + elapsedMs + "ms");
                return;
            }
            if (readable.isEmpty()) {
                diagnostics.record("#" + id, ApiOutcome.INVALID_RESPONSE, elapsedMs, endpoint);
                output.accept("[AI #" + id + " 状态] " + ApiOutcome.INVALID_RESPONSE.publicText());
                localChat.accept("[AI 诊断] #" + id + " INVALID_RESPONSE " + elapsedMs + "ms");
                return;
            }
            ChatText.replyLines(id, readable, publicReply).forEach(output);
            diagnostics.record("#" + id, ApiOutcome.SUCCESS, elapsedMs, endpoint);
            return;
        }
        diagnostics.record("#" + id, outcome, elapsedMs, endpoint);
        output.accept("[AI #" + id + " 状态] " + outcome.publicText());
        localChat.accept("[AI 诊断] #" + id + " " + outcome.code() + " " + elapsedMs + "ms");
    }

    private void previewProposal(LevelProposal proposal, Object context, int id) {
        if (!proposalAllowed.test(proposal.command())) {
            proposalUnavailable();
            return;
        }
        PendingCommand pending = new PendingCommand(UUID.randomUUID().toString(), proposal.command(), proposal,
                context, id, publicReply, null);
        pendingCommand = pending;
        String detail = proposal.description() + "。实际命令 /" + proposal.command();
        if (publicReply) {
            publicChat.accept("[AI #" + id + " 提案] " + detail);
        } else {
            localChat.accept("[AI 提案] " + detail);
        }
        confirmationControls.accept(pending.token(), pending.command());
        if (proposal.kind() == LevelProposal.Kind.HOSTILITY) {
            localChat.accept("[AI 提案] L2 难度受服务端上限影响，可用 /hostility player @s difficulty base get 读回基础等级。");
        }
    }

    public String status(boolean english) {
        return english ? "Model requests: " + requests + (inFlight ? " (in progress)" : "") : status();
    }

    public String status() {
        String state = inFlight ? "（请求进行中）" : "";
        return "本次连接实际启动的请求次数：" + requests + state;
    }

    public boolean publicAnswers() {
        return publicAnswers;
    }

    public void setPublicAnswers(boolean enabled) {
        publicAnswers = enabled;
        if (!enabled) {
            publicReply = false;
        }
    }

    public void cancel() {
        PendingCommand pending = pendingCommand;
        cancelPreset();
        if (pending != null && pending.announced() && publicAnswers) {
            publicChat.accept("[AI #" + pending.requestId() + " 状态] 已取消提案");
        }
    }

    /** 切换凭据后拒收旧接口的迟到结果，保留本次连接的请求计数。 */
    public void invalidateModel() {
        generation++;
        inFlight = false;
        cancelPreset();
        setPublicAnswers(false);
    }

    public void cancelPreset() {
        pendingCommand = null;
        proposalRevision++;
    }

    /** 换世界或断线后，待执行的预设和在途回复失效，问答恢复为仅本机显示。 */
    public void reset() {
        cancelPreset();
        setPublicAnswers(false);
        inFlight = false;
        requests = 0;
        nextId = 1;
        generation++;
    }

    public static String questionError(String question) {
        if (question == null || question.isEmpty()) {
            return "问题不能为空";
        }
        if (question.length() > MAX_QUESTION_CHARS) {
            return "问题最多 " + MAX_QUESTION_CHARS + " 个字符";
        }
        if (question.indexOf('§') >= 0) {
            return "问题不能包含格式控制符 §";
        }
        if (question.chars().anyMatch(Character::isISOControl)) {
            return "问题不能包含控制字符或换行";
        }
        return null;
    }
}
