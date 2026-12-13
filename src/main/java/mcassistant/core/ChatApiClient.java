package mcassistant.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 单次非流式 OpenAI 兼容 Chat Completions 调用。
 * 问答、命令语法查询和操作预览使用独立的请求模式。
 */
public final class ChatApiClient implements ChatClient {
    public static final int MAX_RESPONSE_BYTES = 1 << 20;
    private static final String LEVEL_TOOL = "propose_self_level";
    private static final String LOOKUP = "inspect_game_command";
    private static final String PROPOSE = "preview_game_command";
    private static final String CHAT_STYLE = """
            你的回答会显示在 Minecraft 聊天栏。第一行直接给结论。
            必要时另起最多三行，一行一个步骤或要点，总计尽量控制在 180 个汉字或同等长度。
            使用纯文本，可用普通数字编号。省去 Markdown 标题、加粗、反引号、重复说明和例行追问。
            若附有客户端游戏数据，优先依据相应物品、版本和已同步配方回答。只把查到的数据当作本包事实，
            区分通用玩法与本包已核实的做法。材料列表不一定包含机器的流体、温度等额外条件。
            """;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private final HttpClient http;
    private final Duration requestTimeout;
    private final boolean allowInsecureLoopback;

    public ChatApiClient() {
        this(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build(), REQUEST_TIMEOUT, false);
    }

    /** 测试用：可指定请求超时；{@code allowInsecureLoopback} 仅允许 127.0.0.1/localhost 的 http，供离线测试。 */
    public ChatApiClient(HttpClient http, Duration requestTimeout, boolean allowInsecureLoopback) {
        this.http = http;
        this.requestTimeout = requestTimeout;
        this.allowInsecureLoopback = allowInsecureLoopback;
    }

    /** 阻塞调用，必须在后台线程执行。 */
    @Override
    public ApiResult ask(String endpoint, String model, String apiKey, String question) {
        return request(endpoint, model, apiKey, question, "", null);
    }

    @Override
    public ApiResult proposeLevel(String endpoint, String model, String apiKey, String question) {
        return request(endpoint, model, apiKey, question, "", LEVEL_TOOL);
    }

    @Override
    public ApiResult plan(String endpoint, String model, String apiKey, String question, String guide, boolean drafting) {
        return request(endpoint, model, apiKey, question, guide, drafting ? PROPOSE : LOOKUP);
    }

    private ApiResult request(String endpoint, String model, String apiKey, String question, String guide, String tool) {
        if (AssistantSettings.endpointError(endpoint, apiKey, allowInsecureLoopback) != null
                || AssistantSettings.modelError(model) != null
                || apiKey == null || apiKey.isBlank()
                || question == null || question.isBlank()) {
            return ApiResult.failure(ApiOutcome.NOT_CONFIGURED);
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(endpoint.strip()))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey.strip())
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody(endpoint, model, question, guide, tool), StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException e) {
            return ApiResult.failure(ApiOutcome.NOT_CONFIGURED);
        }
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            return ApiResult.failure(ApiOutcome.TIMEOUT);
        } catch (IOException e) {
            return ApiResult.failure(ApiOutcome.NETWORK);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ApiResult.failure(ApiOutcome.NETWORK);
        }
        int status = response.statusCode();
        if (status >= 300 && status < 400) {
            return ApiResult.failure(ApiOutcome.REDIRECT);
        }
        String body = response.body() == null ? "" : response.body();
        if (body.length() > MAX_RESPONSE_BYTES) {
            return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
        }
        if (status == 401 || status == 403) {
            return ApiResult.failure(ApiOutcome.AUTH);
        }
        if (status == 429) {
            return ApiResult.failure(ApiOutcome.RATE_LIMIT);
        }
        if (status >= 500) {
            return ApiResult.failure(ApiOutcome.SERVER_ERROR);
        }
        if (tool != null && (status == 400 || status == 404 || status == 422)) {
            return ApiResult.failure(ApiOutcome.TOOL_UNAVAILABLE);
        }
        if (status != 200) {
            return ApiResult.failure(ApiOutcome.HTTP_ERROR);
        }
        return parseResponse(body, tool);
    }

    static String requestBody(String endpoint, String model, String question, String guide, String tool) {
        JsonArray messages = new JsonArray();
        if (!LEVEL_TOOL.equals(tool)) {
            JsonObject instructions = new JsonObject();
            instructions.addProperty("role", "system");
            String prompt = Messages.tr(CHAT_STYLE.strip() + "\n除非玩家明确要求其他语言，请用中文回复。",
                    "Reply in English unless the player requests another language. This is Minecraft chat. "
                    + "Give the conclusion first, then at most three short plain-text lines. Avoid Markdown. "
                    + "Use supplied game data for item, version and recipe facts. Distinguish general advice "
                    + "from verified modpack details. Recipes may omit machine conditions, fluids or heat.");
            if (LOOKUP.equals(tool)) {
                prompt += Messages.tr("\n玩家想让你在游戏里做事时，从下面的命令列表选一条最合适的，用工具查询语法。无需让玩家先说命令名。"
                        + "玩家问知识或用法时直接回答。目标、对象或数量不清楚时简短询问。可用命令：\n",
                        "\nFor an action, use the tool to inspect one applicable command. Answer knowledge questions "
                        + "directly. Ask for clarification if the target or amount is ambiguous. Available commands:\n") + guide;
            } else if (PROPOSE.equals(tool)) {
                prompt += Messages.tr("\n用所选命令的真实语法和已知注册数据，拟出一条能完成玩家要求的具体命令，通过工具提交预览。"
                        + "使用玩家身份，指代自己用 @s。不得扩大目标、臆造坐标、物品或前置结果。缺少必要信息就询问。语法：\n",
                        "\nUse the tool to preview one command using this syntax and known registry data. Use @s for "
                        + "the player. Never widen the target or invent coordinates, items or prior results. "
                        + "Ask for missing details. Syntax:\n") + guide;
            }
            instructions.addProperty("content", prompt);
            messages.add(instructions);
        }
        JsonObject message = new JsonObject();
        message.addProperty("role", "user");
        message.addProperty("content", question);
        messages.add(message);
        JsonObject body = new JsonObject();
        body.addProperty("model", model.strip());
        body.add("messages", messages);
        if (ModelProvider.KIMI.endpoint.equals(endpoint) && model.strip().equals("kimi-k2.6")) {
            JsonObject thinking = new JsonObject();
            thinking.addProperty("type", "disabled");
            body.add("thinking", thinking);
        }
        ModelProvider provider = ModelProvider.of(endpoint);
        if (provider == ModelProvider.MINIMAX_CN || provider == ModelProvider.MINIMAX_GLOBAL) {
            body.addProperty("reasoning_split", true);
            if ("MiniMax-M3.1-Flash".equals(model.strip())) body.addProperty("reasoning_effort", "low");
        }
        if (provider == ModelProvider.CLAUDE) body.addProperty("max_tokens", 1024);
        if (tool != null) {
            JsonArray tools = new JsonArray();
            tools.add(LEVEL_TOOL.equals(tool) ? levelTool() : commandTool(tool));
            body.add("tools", tools);
        }
        return body.toString();
    }

    private static JsonObject commandTool(String name) {
        boolean lookup = LOOKUP.equals(name);
        String field = lookup ? "root" : "command";
        JsonObject function = new JsonObject();
        function.addProperty("name", name);
        function.addProperty("description", lookup
                ? Messages.tr("读取所选根命令的语法", "Inspect the syntax of one command.")
                : Messages.tr("预览一条完整游戏命令，玩家点击确认才会提交", "Preview one command for player confirmation."));
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject properties = new JsonObject();
        properties.add(field, JsonParser.parseString("{\"type\":\"string\"}"));
        schema.add("properties", properties);
        JsonArray required = new JsonArray();
        required.add(field);
        schema.add("required", required);
        schema.addProperty("additionalProperties", false);
        function.add("parameters", schema);
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");
        tool.add("function", function);
        return tool;
    }

    private static JsonObject levelTool() {
        JsonObject function = new JsonObject();
        function.addProperty("name", LEVEL_TOOL);
        function.addProperty("description", Messages.tr("预览当前玩家增加一种等级。experience 是原版经验等级，"
                + "hostility 是 L2 基础难度。只能使用玩家明确写出的种类和整数数量。",
                "Preview adding levels to the player. Use experience for XP or hostility for L2 base difficulty. "
                + "Only use an explicitly requested type and integer amount."));
        function.add("parameters", JsonParser.parseString("""
                {
                  "type": "object",
                  "properties": {
                    "kind": {"type": "string", "enum": ["experience", "hostility"]},
                    "amount": {"type": "integer", "minimum": 1, "maximum": %d}
                  },
                  "required": ["kind", "amount"],
                  "additionalProperties": false
                }
                """.formatted(LevelProposal.MAX_AMOUNT)));
        JsonObject tool = new JsonObject();
        tool.addProperty("type", "function");
        tool.add("function", function);
        return tool;
    }

    private static ApiResult parseResponse(String body, String tool) {
        try {
            JsonArray choices = JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("choices");
            JsonObject message = choices.get(0).getAsJsonObject().getAsJsonObject("message");
            JsonElement calls = message.get("tool_calls");
            if (tool != null && calls != null && !calls.isJsonNull()) {
                JsonArray toolCalls = calls.getAsJsonArray();
                if (!toolCalls.isEmpty()) {
                    if (choices.size() != 1 || toolCalls.size() != 1) {
                        return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
                    }
                    JsonObject call = toolCalls.get(0).getAsJsonObject();
                    if (LEVEL_TOOL.equals(tool)) return ApiResult.proposed(parseToolCall(call));
                    JsonObject fn = call.getAsJsonObject("function");
                    if (!"function".equals(string(call, "type")) || !tool.equals(string(fn, "name"))) {
                        return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
                    }
                    String field = LOOKUP.equals(tool) ? "root" : "command";
                    try (JsonReader reader = new JsonReader(new StringReader(string(fn, "arguments")))) {
                        reader.beginObject();
                        if (!reader.nextName().equals(field) || reader.peek() != JsonToken.STRING) {
                            return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
                        }
                        String value = reader.nextString();
                        reader.endObject();
                        if (reader.peek() != JsonToken.END_DOCUMENT || value.isBlank()) {
                            return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
                        }
                        return ApiResult.directive(value);
                    }
                }
            }

            JsonElement content = message.get("content");
            if (content != null && content.isJsonPrimitive() && content.getAsJsonPrimitive().isString()
                    && !content.getAsString().isBlank()) {
                return ApiResult.success(content.getAsString());
            }
        } catch (IOException | RuntimeException e) {
            return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
        }
        return ApiResult.failure(ApiOutcome.INVALID_RESPONSE);
    }

    private static LevelProposal parseToolCall(JsonObject call) throws IOException {
        JsonObject function = call.getAsJsonObject("function");
        if (!"function".equals(string(call, "type")) || string(call, "id").isBlank()
                || !LEVEL_TOOL.equals(string(function, "name"))) {
            throw new IllegalArgumentException("Unknown proposal tool");
        }

        try (JsonReader arguments = new JsonReader(new StringReader(string(function, "arguments")))) {
            String kind = null;
            Integer amount = null;
            arguments.beginObject();
            while (arguments.hasNext()) {
                String name = arguments.nextName();
                if (name.equals("kind") && kind == null && arguments.peek() == JsonToken.STRING) {
                    kind = arguments.nextString();
                } else if (name.equals("amount") && amount == null && arguments.peek() == JsonToken.NUMBER) {
                    String number = arguments.nextString();
                    if (!number.matches("[0-9]{1,4}")) {
                        throw new IllegalArgumentException("Expected integer");
                    }
                    amount = Integer.valueOf(number);
                } else {
                    throw new IllegalArgumentException("Unexpected proposal argument");
                }
            }
            arguments.endObject();
            if (kind == null || amount == null || arguments.peek() != JsonToken.END_DOCUMENT) {
                throw new IllegalArgumentException("Incomplete proposal");
            }

            LevelProposal.Kind target = switch (kind) {
                case "experience" -> LevelProposal.Kind.EXPERIENCE;
                case "hostility" -> LevelProposal.Kind.HOSTILITY;
                default -> throw new IllegalArgumentException("Unknown level type");
            };
            return new LevelProposal(target, amount);
        }
    }

    private static String string(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Expected string: " + name);
        }
        return element.getAsString();
    }
}
