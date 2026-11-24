package mcassistant.core;

import mcassistant.core.local.LocalAnswer;
import mcassistant.core.local.LocalAnswerProvider;
import mcassistant.core.local.PresetCatalog;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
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

    private PresetCatalog.PresetAction pendingPreset;
    private boolean publicAnswers;
    private boolean publicReply;
    private int requests;
    private int nextId = 1;
    private int generation;
    private boolean inFlight;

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

    /** 提交问答。只有会改变世界的预设需要再确认。 */
    public void submit(String raw) {
        cancelPreset();
        String question = raw == null ? "" : raw.strip();
        String error = questionError(question);
        if (error != null) {
            localChat.accept("[DS] " + error);
            return;
        }
        String key = keySupplier.get();
        String searchKey = searchKeySupplier.get();
        if (Redactor.hasSensitive(question, key, searchKey)) {
            localChat.accept("[DS] 问题包含疑似密钥或凭据，已拒绝提交");
            return;
        }
        LocalAnswer local = localProvider.answer(question);
        if (local != null) {
            answerLocal(question, local, key, searchKey);
            return;
        }
        PresetCatalog.PresetAction preset = PresetCatalog.match(question);
        if (preset != null) {
            previewPreset(preset);
            return;
        }
        askModel(question, key, searchKey);
    }

    private void answerLocal(String question, LocalAnswer answer, String key, String searchKey) {
        if (!answer.isAvailable()) {
            localChat.accept("[DS 本地] " + Redactor.scrubForSharing(answer.unavailableReason(), key, searchKey));
            return;
        }
        String joined = Redactor.scrubForSharing(String.join("；", answer.lines()), key, searchKey);
        List<String> chunks = ChatText.chunks(joined);
        if (chunks.isEmpty()) {
            localChat.accept("[DS 本地] 本地答案为空");
            return;
        }
        int id = nextId++;
        Consumer<String> output = publicAnswers ? publicChat : localChat;
        output.accept("[DS #" + id + " 提问] " + question);
        for (int i = 0; i < chunks.size(); i++) {
            String prefix = i == 0 ? "[DS #" + id + " 本地] " : "[DS #" + id + " 本地·续] ";
            output.accept(prefix + chunks.get(i));
        }
    }

    private void previewPreset(PresetCatalog.PresetAction preset) {
        pendingPreset = preset;
        localChat.accept("[DS 预设] /" + preset.command() + "。确认后用 /ds apply 执行一次。");
    }

    private void askModel(String question, String key, String searchKey) {
        if (inFlight) {
            localChat.accept("[DS] 上一个请求仍在进行，请稍后再试");
            return;
        }
        AssistantSettings settings = settingsSupplier.get();
        if (settings == null || !settings.isConfigured()) {
            localChat.accept("[DS] 尚未完成配置，请按 F8 打开设置");
            return;
        }
        if (key == null || key.isBlank()) {
            localChat.accept("[DS] 本机没有可用的 API Key，请按 F8 打开设置重新保存");
            return;
        }
        String endpointError = AssistantSettings.endpointError(settings.endpoint(), key);
        if (endpointError == null) {
            endpointError = AssistantSettings.endpointError(settings.endpoint(), searchKey);
        }
        if (endpointError != null) {
            localChat.accept("[DS] " + endpointError);
            return;
        }
        if (Redactor.hasSensitive(settings.model(), key, searchKey)) {
            localChat.accept("[DS] 模型配置包含疑似密钥或凭据，请按 F8 更正");
            return;
        }

        int id = nextId++;
        inFlight = true;
        publicReply = publicAnswers;
        requests++;
        int startedGeneration = generation;
        Consumer<String> output = publicReply ? publicChat : localChat;
        output.accept("[DS #" + id + " 提问] " + question);
        background.execute(() -> {
            long start = System.nanoTime();
            ApiResult result = askSafely(settings, key, question);
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            clientThread.execute(() -> finish(startedGeneration, id, settings.endpoint(), key, searchKey,
                    result, elapsedMs));
        });
    }

    /** 执行待确认的本地预设：只执行一次，执行完即清空。 */
    public void apply() {
        if (pendingPreset == null) {
            localChat.accept("[DS] 没有待执行的本地预设");
            return;
        }
        String command = pendingPreset.command();
        cancelPreset();
        commandRunner.accept(command);
        localChat.accept("[DS 本地] 已提交 /" + command + "，执行结果由游戏返回");
    }

    private ApiResult askSafely(AssistantSettings settings, String key, String question) {
        try {
            return client.ask(settings.endpoint(), settings.model(), key, question);
        } catch (RuntimeException e) {
            return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
        }
    }

    private void finish(int startedGeneration, int id, String endpoint, String key, String searchKey,
                        ApiResult result, long elapsedMs) {
        ApiOutcome outcome = result == null ? ApiOutcome.INVALID_RESPONSE : result.outcome();
        if (startedGeneration != generation) {
            // 断线或换世界：丢弃迟到结果，只在诊断里留痕。
            diagnostics.record("#" + id, outcome, elapsedMs, endpoint);
            return;
        }
        inFlight = false;
        Consumer<String> output = publicReply ? publicChat : localChat;
        if (outcome == ApiOutcome.SUCCESS) {
            String answer = result.answer();
            if (Redactor.hasSensitive(answer, key, searchKey)) {
                diagnostics.record("#" + id, ApiOutcome.UNSAFE_CONTENT, elapsedMs, endpoint);
                output.accept("[DS #" + id + " 状态] " + ApiOutcome.UNSAFE_CONTENT.publicText());
                localChat.accept("[DS 诊断] #" + id + " UNSAFE_CONTENT " + elapsedMs + "ms");
                return;
            }
            String safe = Redactor.scrubForSharing(answer, key, searchKey);
            List<String> chunks = ChatText.chunks(safe);
            if (chunks.isEmpty()) {
                diagnostics.record("#" + id, ApiOutcome.INVALID_RESPONSE, elapsedMs, endpoint);
                output.accept("[DS #" + id + " 状态] " + ApiOutcome.INVALID_RESPONSE.publicText());
                localChat.accept("[DS 诊断] #" + id + " INVALID_RESPONSE " + elapsedMs + "ms");
                return;
            }
            for (int i = 0; i < chunks.size(); i++) {
                String prefix = i == 0 ? "[DS #" + id + " 回复] " : "[DS #" + id + " 回复·续] ";
                output.accept(prefix + chunks.get(i));
            }
            diagnostics.record("#" + id, ApiOutcome.SUCCESS, elapsedMs, endpoint);
            localChat.accept("[DS 诊断] #" + id + " SUCCESS " + elapsedMs + "ms");
            return;
        }
        diagnostics.record("#" + id, outcome, elapsedMs, endpoint);
        output.accept("[DS #" + id + " 状态] " + outcome.publicText());
        localChat.accept("[DS 诊断] #" + id + " " + outcome.code() + " " + elapsedMs + "ms");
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

    public void cancelPreset() {
        pendingPreset = null;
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
