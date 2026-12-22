package mcassistant.core;

import static mcassistant.core.Messages.tr;

import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.LocalAnswerProvider;
import mcassistant.core.local.PresetCatalog;
import mcassistant.core.local.RecipeQuery;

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
    private final RequestWorker background;
    private final Executor clientThread;

    private ModelReceipts receipts = new ModelReceipts();
    private Consumer<RecipeQuery> showGuide;
    private BiConsumer<String, String> conversation = (q, a) -> {};

    public void setReceipts(ModelReceipts value) { receipts = Objects.requireNonNull(value); }
    public void setGuide(Consumer<RecipeQuery> presenter) { showGuide = Objects.requireNonNull(presenter); }
    public void setConversation(BiConsumer<String, String> recorder) { conversation = Objects.requireNonNull(recorder); }

    private LocalAnswerProvider localProvider = question -> null;
    private Consumer<List<RecipeQuery.Link>> recipeLinks = links -> {};

    public void setRecipeLinks(Consumer<List<RecipeQuery.Link>> links) {
        recipeLinks = links;
    }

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
    private int nextId = 1;
    private volatile int generation;
    private boolean inFlight;

    private record PendingCommand(String token, String command, Object context,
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
        this.background = new RequestWorker(background);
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
        submit(raw, false, null);
    }

    public void submit(String raw, ModelRoute route) {
        submit(raw, false, Objects.requireNonNull(route));
    }

    /** Read-only lookup. No model fallback, public output, command planning or execution. */
    public void submitLocal(String raw) {
        submit(raw, true, null);
    }

    private void submit(String raw, boolean localOnly, ModelRoute route) {
        cancelPreset();
        String question = raw == null ? "" : raw.strip();
        String error = questionError(question);
        if (error != null) {
            localChat.accept("[AI] " + error);
            return;
        }
        String key = route == null ? keySupplier.get() : route.key();
        String searchKey = searchKeySupplier.get();
        if (Redactor.hasSensitive(question, key, searchKey) || (route != null && Redactor.hasSensitive(question, keySupplier.get()))) {
            localChat.accept(tr("[AI] 问题包含疑似密钥或凭据，已拒绝提交", "[AI] Not sent: possible credentials in question."));
            return;
        }
        // An explicit command may itself contain words like "recipe". Preserve its arguments.
        boolean explicit = CommandRequest.explicit(question) != null;
        LocalAnswer local = null;
        if (!explicit) {
            if (!localOnly) local = localProvider.answer(question);
            else if (showGuide != null) local = localProvider.prepareView(question);
            else local = localProvider.answerPrivate(question);
        }
        if (local != null) {
            if (localOnly && local.view() != null && showGuide != null) {
                showGuide.accept(local.view());
                return;
            }
            answerLocal(question, local, key, searchKey, !localOnly && publicAnswers);
            if (localOnly && local.isAvailable() && !local.links().isEmpty()) {
                var safe = local.links().stream().filter(link -> !link.query().command().isEmpty()
                        && !Redactor.hasSensitive(link.query().command(), key, searchKey)).toList();
                if (!safe.isEmpty()) recipeLinks.accept(safe);
            }
            return;
        }
        if (localOnly) {
            localChat.accept(tr("[AI 本地] 支持主手、配方、材料、缺料、工序、备料、能做多少、能加工多少、比方案、摆法和用途。未联网，未公开。输入 /ai local 查看示例",
                    "[AI Local] Try held, recipe, plan, missing, process, supplies, capacity, machinecapacity, compareplans, grid or uses. Nothing sent. See /ai local for examples."));
            return;
        }
        LevelProposal.Intent intent = explicit ? null : LevelProposal.identify(question);
        if (intent != null) {
            if (intent.notice() != null) {
                localChat.accept(tr("[AI 提案] ", "[AI Proposal] ") + intent.notice());
            } else {
                askModel(question, key, searchKey, intent.expected(), route);
            }
            return;
        }
        PresetCatalog.PresetAction preset = explicit ? null : PresetCatalog.match(question);
        if (preset != null) {
            previewPreset(preset);
            return;
        }
        Action action = actionResolver.apply(question);
        if (action != null) {
            Object context = proposalContext.get();
            if (action.execute() == null || context == null) {
                localChat.accept("[AI] " + (context == null ? tr("请先进入世界", "Join a world first.") : action.preview()));
                return;
            }
            pendingCommand = new PendingCommand(UUID.randomUUID().toString(), action.preview(),
                    context, 0, false, action);
            confirmationControls.accept(pendingCommand.token(), action.preview());
            return;
        }
        askModel(question, key, searchKey, null, route);
    }

    /** Explicit export from a read-only screen. Never enters the network or public chat path. */
    public void printPrivate(LocalAnswer answer) {
        String key = keySupplier.get();
        String search = searchKeySupplier.get();
        answerLocal("", answer, key, search, false);
        if (!answer.isAvailable()) return;
        var safe = answer.links().stream().filter(link -> !link.query().command().isEmpty()
                && !Redactor.hasSensitive(link.query().command(), key, search)).toList();
        if (!safe.isEmpty()) recipeLinks.accept(safe);
    }

    private void answerLocal(String question, LocalAnswer answer, String key, String searchKey, boolean share) {
        if (!answer.isAvailable()) {
            localChat.accept(tr("[AI 本地] ", "[AI Local] ") + Redactor.scrubForSharing(answer.unavailableReason(), key, searchKey));
            return;
        }
        String separator = share ? tr("；", "; ") : "\n";
        String joined = String.join(separator, answer.lines().stream()
                .map(line -> ChatText.flatten(Redactor.scrubForSharing(line, key, searchKey)))
                .filter(line -> !line.isBlank()).toList());
        if (joined.isBlank()) {
            localChat.accept(tr("[AI 本地] 本地答案为空", "[AI Local] No local answer."));
            return;
        }
        int id = nextId++;
        if (!share) {
            if (!question.isBlank() && answer.view() == null)
                localChat.accept("[AI #" + id + tr(" 仅本机] ", " Private] ") + question);
            localChat.accept("[AI #" + id + tr(" 本地] ", " Local] ") + ChatText.privateBody(joined));
            return;
        }
        List<String> chunks = ChatText.chunks(joined);
        publicChat.accept("[AI #" + id + tr(" 提问] ", " Question] ") + question);
        for (int i = 0; i < chunks.size(); i++) {
            String prefix = i == 0 ? "[AI #" + id + tr(" 本地] ", " Local] ") : "[AI #" + id + tr(" 本地·续] ", " Local+] ");
            publicChat.accept(prefix + chunks.get(i));
        }
    }

    private void previewPreset(PresetCatalog.PresetAction preset) {
        Object context = proposalContext.get();
        if (context == null || !proposalAllowed.test(preset.command())) {
            proposalUnavailable();
            return;
        }
        PendingCommand pending = new PendingCommand(UUID.randomUUID().toString(), preset.command(), context, 0, false, null);
        pendingCommand = pending;
        localChat.accept(tr("[AI 预设] /", "[AI Preset] /") + preset.command());
        confirmationControls.accept(pending.token(), pending.command());
    }

    private void askModel(String question, String key, String searchKey, LevelProposal expected, ModelRoute route) {
        if (inFlight) {
            localChat.accept(tr("[AI] 上一个请求仍在进行，请稍后再试", "[AI] A request is still in progress."));
            return;
        }
        Object context = proposalContext.get();
        if (expected != null && (context == null || !proposalAllowed.test(expected.command()))) {
            proposalUnavailable();
            return;
        }
        AssistantSettings settings = route == null ? settingsSupplier.get() : route.settings();
        if (route != null && route.deepSeekOnly() && (!settings.isConfigured() || key == null || key.isBlank())) {
            localChat.accept(tr("[AI] /ds 只用 DeepSeek。请按 F8 选择 DeepSeek，保存模型 ID 和该接口的 Key。本次未联网。",
                    "[AI] /ds requires DeepSeek. Open F8 and save its model ID and key. Nothing was sent."));
            return;
        }
        if (settings == null || !settings.isConfigured()) {
            localChat.accept(tr("[AI] 尚未完成配置，请按 F8 打开设置", "[AI] Press F8 to configure a model."));
            return;
        }
        if (key == null || key.isBlank()) {
            localChat.accept(tr("[AI] 本机没有可用的 API Key，请按 F8 打开设置重新保存", "[AI] Press F8 to enter your API key."));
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
            localChat.accept(tr("[AI] 模型配置包含疑似密钥或凭据，请按 F8 更正", "[AI] Possible credentials in settings. Check F8."));
            return;
        }

        String modelQuestion = question;
        if (expected == null) {
            String facts = localProvider.modelContext(question);
            if (!facts.isBlank() && !Redactor.hasSensitive(facts, key, searchKey)) {
                modelQuestion = question + tr("\n\n当前客户端提供的游戏数据（只覆盖本次匹配项）：\n", "\n\nMatching client game data:\n") + facts;
            }
        }
        String submittedQuestion = modelQuestion;
        int id = nextId++;
        inFlight = true;
        publicReply = publicAnswers;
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
        output.accept("[AI #" + id + tr(" 提问] ", " Question] ") + question);
        background.execute(() -> {
            if (generation != startedGeneration) return;
            long start = System.nanoTime();
            ApiResult result = askSafely(settings, key, submittedQuestion, expected != null);
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            clientThread.execute(() -> finish(startedGeneration, id, settings, question, key, searchKey,
                    result, elapsedMs, expected, context, startedRevision));
        });
    }

    private record Plan(int id, int generation, int revision, Object context, AssistantSettings settings,
                        String key, String searchKey, String originalQuestion, String question) {}

    private void planCommand(Plan plan, String guide, String root) {
        background.execute(() -> {
            if (generation != plan.generation()) return;
            long start = System.nanoTime();
            ApiResult response;
            try {
                response = client.plan(plan.settings(), plan.key(),
                        plan.question(), guide, root != null);
            } catch (RuntimeException failure) {
                response = ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
            }
            ApiResult result = response;
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            clientThread.execute(() -> acceptPlan(plan, root, result, elapsed));
        });
    }

    private void acceptPlan(Plan plan, String root, ApiResult result, long elapsed) {
        if (generation != plan.generation()) return;
        if (proposalRevision != plan.revision() || !Objects.equals(plan.context(), proposalContext.get())) {
            inFlight = false;
            return;
        }
        if (result == null || result.directive() == null) {
            // A failed command inspection has no answer to share. Keep the original question private.
            if (result == null || result.outcome() != ApiOutcome.SUCCESS) publicReply = false;
            (publicReply ? publicChat : localChat).accept("[AI #" + plan.id() + tr(" 提问] ", " Question] ") + plan.originalQuestion());
            finish(generation, plan.id(), plan.settings(), plan.originalQuestion(), plan.key(), plan.searchKey(),
                    result, elapsed, null, plan.context(), plan.revision());
            return;
        }
        receipts.record(plan.settings(), ModelReceipts.safe(result.returnedModel(), plan.key(), plan.searchKey()));
        String value = result.directive();
        if (value.startsWith("/")) value = value.substring(1);
        if (!Redactor.hasSensitive(value, plan.key(), plan.searchKey()) && validCommandText(value)) {
            if (root == null && commandRoots.get().contains(value)) {
                String syntax = commandUsage.apply(value);
                if (!syntax.isBlank() && !Redactor.hasSensitive(syntax, plan.key(), plan.searchKey())) {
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
                        localChat.accept(tr("[AI] 已提交 /", "[AI] Submitted /") + command);
                    } else {
                        proposalUnavailable();
                    }
                });
                pendingCommand = new PendingCommand(UUID.randomUUID().toString(), command, plan.context(),
                        plan.id(), false, action);
                confirmationControls.accept(pendingCommand.token(), action.preview());
                return;
            }
        }
        inFlight = false;
        localChat.accept(tr("[AI] 生成的指令未通过当前游戏的命令校验。", "[AI] This command failed validation in the current game."));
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
            localChat.accept(tr("[AI] 这条操作已失效", "[AI] This action has expired."));
            return;
        }
        if (confirm) {
            apply();
        } else {
            dismissPending();
            localChat.accept(tr("[AI] 已取消操作", "[AI] Action cancelled."));
        }
    }

    /** 先消费待确认项，再通过玩家连接提交一次。 */
    public void apply() {
        PendingCommand pending = pendingCommand;
        if (pending == null) {
            localChat.accept(tr("[AI] 没有待执行的本地预设或操作提案", "[AI] No pending action."));
            return;
        }
        cancelPreset();
        if (pending.context() != null && !Objects.equals(pending.context(), proposalContext.get())) {
            localChat.accept(tr("[AI] 世界或角色已变更，请重新提出操作", "[AI] World or player changed. Request this action again."));
            return;
        }
        if (pending.action() != null) {
            pending.action().execute().run();
            return;
        }
        if (!proposalAllowed.test(pending.command())) {
            proposalUnavailable();
            return;
        }
        commandRunner.accept(pending.command());
        String submitted = tr("已提交 /", "Submitted /") + pending.command() + tr("，执行结果由游戏返回", ". Check the game for the result.");
        if (pending.announced() && publicAnswers) {
            publicChat.accept("[AI #" + pending.requestId() + tr(" 状态] ", " Status] ") + submitted);
        } else {
            localChat.accept(tr("[AI 本地] ", "[AI Local] ") + submitted);
        }
    }

    private void proposalUnavailable() {
        localChat.accept(tr("[AI 提案] 当前连接无法使用这条命令，请检查权限和服务端是否提供该指令", "[AI Proposal] Command unavailable. Check permissions and server support."));
    }

    private ApiResult askSafely(AssistantSettings settings, String key, String question, boolean proposal) {
        try {
            return proposal
                    ? client.proposeLevel(settings, key, question)
                    : client.ask(settings, key, question);
        } catch (RuntimeException e) {
            return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
        }
    }

    private void finish(int startedGeneration, int id, AssistantSettings settings, String question, String key, String searchKey,
                        ApiResult result, long elapsedMs, LevelProposal expected, Object context, int startedRevision) {
        String endpoint = settings.endpoint();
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
        if (outcome == ApiOutcome.SUCCESS) receipts.record(settings, ModelReceipts.safe(result.returnedModel(), key, searchKey));
        if (outcome == ApiOutcome.SUCCESS && result != null && result.proposal() != null) {
            if (result.proposal().equals(expected)) {
                previewProposal(expected, context, id);
            } else {
                outcome = ApiOutcome.INVALID_RESPONSE;
            }
            diagnostics.record("#" + id, outcome, elapsedMs, endpoint);
            if (outcome != ApiOutcome.SUCCESS) {
                localChat.accept(tr("[AI 诊断] #", "[AI Diagnostics] #") + id + " " + outcome.code() + " " + elapsedMs + "ms");
                localChat.accept(tr("[AI 提案] 模型返回的等级类型或数量与请求不一致", "[AI Proposal] The model returned a different level type or amount."));
            }
            return;
        }
        if (outcome == ApiOutcome.SUCCESS) {
            String answer = result.answer();
            String readable = ChatText.plainReply(answer);
            if (Redactor.hasSensitive(answer, key, searchKey) || Redactor.hasSensitive(readable, key, searchKey)) {
                diagnostics.record("#" + id, ApiOutcome.UNSAFE_CONTENT, elapsedMs, endpoint);
                output.accept("[AI #" + id + tr(" 状态] ", " Status] ") + ApiOutcome.UNSAFE_CONTENT.publicText());
                localChat.accept(tr("[AI 诊断] #", "[AI Diagnostics] #") + id + " UNSAFE_CONTENT " + elapsedMs + "ms");
                return;
            }
            if (readable.isEmpty()) {
                diagnostics.record("#" + id, ApiOutcome.INVALID_RESPONSE, elapsedMs, endpoint);
                output.accept("[AI #" + id + tr(" 状态] ", " Status] ") + ApiOutcome.INVALID_RESPONSE.publicText());
                localChat.accept(tr("[AI 诊断] #", "[AI Diagnostics] #") + id + " INVALID_RESPONSE " + elapsedMs + "ms");
                return;
            }
            conversation.accept(question, readable);
            ChatText.replyLines(id, readable, publicReply).forEach(output);
            diagnostics.record("#" + id, ApiOutcome.SUCCESS, elapsedMs, endpoint);
            return;
        }
        diagnostics.record("#" + id, outcome, elapsedMs, endpoint);
        output.accept("[AI #" + id + tr(" 状态] ", " Status] ") + outcome.publicText());
        localChat.accept(tr("[AI 诊断] #", "[AI Diagnostics] #") + id + " " + outcome.code() + " " + elapsedMs + "ms");
    }

    private void previewProposal(LevelProposal proposal, Object context, int id) {
        if (!proposalAllowed.test(proposal.command())) {
            proposalUnavailable();
            return;
        }
        PendingCommand pending = new PendingCommand(UUID.randomUUID().toString(), proposal.command(),
                context, id, publicReply, null);
        pendingCommand = pending;
        String detail = proposal.description() + tr("。实际命令 /", ". Command: /") + proposal.command();
        if (publicReply) {
            publicChat.accept("[AI #" + id + tr(" 提案] ", " Proposal] ") + detail);
        } else {
            localChat.accept(tr("[AI 提案] ", "[AI Proposal] ") + detail);
        }
        confirmationControls.accept(pending.token(), pending.command());
        if (proposal.kind() == LevelProposal.Kind.HOSTILITY) {
            localChat.accept(tr("[AI 提案] L2 难度受服务端上限影响，可用 /hostility player @s difficulty base get 读回基础等级。", "[AI Proposal] Server limits apply. Check with /hostility player @s difficulty base get."));
        }
    }

    public String status() {
        String state = inFlight ? tr("（请求进行中）", " (in progress)") : "";
        return tr("本次连接实际启动的请求次数：", "Model requests: ") + background.started() + state;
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

    /** Explicit /ai cancel also stops queued retries and drops replies already on the game queue. */
    public void cancel() {
        stopRequest();
        dismissPending();
    }

    private void stopRequest() {
        generation++;
        background.cancel();
        inFlight = false;
        publicReply = false;
    }

    private void dismissPending() {
        PendingCommand pending = pendingCommand;
        cancelPreset();
        if (pending != null && pending.announced() && publicAnswers) {
            publicChat.accept("[AI #" + pending.requestId() + tr(" 状态] 已取消提案", " Status] Proposal cancelled"));
        }
    }

    /** 切换凭据后拒收旧接口的迟到结果，保留本次连接的请求计数。 */
    public void invalidateModel() {
        stopRequest();
        cancelPreset();
        setPublicAnswers(false);
    }

    public void cancelPreset() {
        pendingCommand = null;
        proposalRevision++;
    }

    /** 换世界或断线后，待执行的预设和在途回复失效，问答恢复为仅本机显示。 */
    public void reset() {
        invalidateModel();
        background.reset();
        nextId = 1;
    }

    public static String questionError(String question) {
        if (question == null || question.isEmpty()) {
            return tr("问题不能为空", "Enter a question.");
        }
        if (question.length() > MAX_QUESTION_CHARS) {
            return tr("问题最多 ", "Question length limit: ") + MAX_QUESTION_CHARS + tr(" 个字符", " characters");
        }
        if (question.indexOf('§') >= 0) {
            return tr("问题不能包含格式控制符 §", "Remove the § formatting code.");
        }
        if (question.chars().anyMatch(Character::isISOControl)) {
            return tr("问题不能包含控制字符或换行", "Remove line breaks and control characters.");
        }
        return null;
    }
}
