package mcassistant.probe;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import mcassistant.core.ApiOutcome;
import mcassistant.core.ApiResult;
import mcassistant.core.AssistantSettings;
import mcassistant.core.ChatApiClient;
import mcassistant.core.ChatClient;
import mcassistant.core.Diagnostics;
import mcassistant.core.LevelProposal;
import mcassistant.core.QueryEngine;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

final class LevelProposalGroupTests {
    private static final String KEY = "sk-offline-proposal-key123";
    private static final String XP = "给我加1级经验等级";
    private static final String L2 = "给我加50级 L2 基础难度";
    private static final LevelProposal XP_PROPOSAL = new LevelProposal(LevelProposal.Kind.EXPERIENCE, 1);
    private static final LevelProposal L2_PROPOSAL = new LevelProposal(LevelProposal.Kind.HOSTILITY, 50);
    private static final String XP_ARGS = "{\"kind\":\"experience\",\"amount\":1}";
    private static final String L2_ARGS = "{\"kind\":\"hostility\",\"amount\":50}";

    private LevelProposalGroupTests() {}

    static void run(Checks checks) throws IOException {
        checks.equal(XP_PROPOSAL, LevelProposal.identify(XP).expected(), "经验等级意图");
        checks.equal(L2_PROPOSAL, LevelProposal.identify(L2).expected(), "L2 基础等级意图");
        checks.equal(L2_PROPOSAL, LevelProposal.identify("给我加50级玩家难度等级").expected(), "兼容面板显示名称");
        checks.equal(L2_PROPOSAL, LevelProposal.identify("给我加50级恶意等级").expected(), "识别整合包常用名称");
        checks.equal(L2_PROPOSAL, LevelProposal.identify("帮我提升L2基础难度50级").expected(), "另一种参数顺序");
        checks.equal(1000, LevelProposal.identify("给我加１０００级经验等级。").expected().amount(), "支持整千与全角输入");
        for (String text : List.of("给我加1000级等级", "给我加1000经验", "给我加经验等级",
                "给我加-1级经验等级", "给我加1001级经验等级", "给我加0级L2基础难度",
                "给我加1级经验等级再加2级L2基础难度", "给我加1级经验等级给队友")) {
            checks.isTrue(LevelProposal.identify(text).notice() != null, "有歧义或超范围时要求澄清 " + text);
        }
        checks.equal(null, LevelProposal.identify("加经验等级怎么做"), "教程问题保留普通问答");

        AtomicReference<String> request = new AtomicReference<>();
        AtomicReference<String> reply = new AtomicReference<>(response("propose_self_level", XP_ARGS, 1));
        AtomicInteger status = new AtomicInteger(200);
        AtomicInteger calls = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat", exchange -> {
            calls.incrementAndGet();
            request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] data = reply.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), data.length);
            try (var output = exchange.getResponseBody()) {
                output.write(data);
            }
        });
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/chat";
        ChatApiClient http = new ChatApiClient(HttpClient.newHttpClient(), Duration.ofSeconds(2), true);
        try {
            checks.equal(XP_PROPOSAL, http.proposeLevel(endpoint, "test-model", KEY, XP).proposal(), "解析真实形状的 tool_calls");
            JsonObject body = JsonParser.parseString(request.get()).getAsJsonObject();
            checks.equal(3, body.size(), "提案请求只额外带工具定义");
            JsonObject tool = body.getAsJsonArray("tools").get(0).getAsJsonObject().getAsJsonObject("function");
            checks.equal("propose_self_level", tool.get("name").getAsString(), "发送约定的工具名");
            checks.isTrue(!tool.getAsJsonObject("parameters").get("additionalProperties").getAsBoolean(), "工具参数禁止多余字段");
            checks.notContains(request.get(), KEY, "提案请求正文不带凭据");
            checks.equal(ApiOutcome.INVALID_RESPONSE, http.ask(endpoint, "test-model", KEY, "你好").outcome(),
                    "普通问答不能接收意外工具调用");
            checks.isTrue(!JsonParser.parseString(request.get()).getAsJsonObject().has("tools"), "普通问答不声明操作工具");

            for (String args : List.of("{}", "{\"kind\":\"experience\",\"amount\":\"1\"}",
                    "{\"kind\":\"experience\",\"amount\":1.0}", "{\"kind\":\"experience\",\"amount\":1001}",
                    "{\"kind\":\"hostility\",\"amount\":0}", "{\"kind\":\"hostility\",\"amount\":-1}",
                    "{\"kind\":\"other\",\"amount\":1}", "{\"kind\":\"hostility\",\"amount\":1,\"target\":\"other\"}",
                    "{\"kind\":\"hostility\",\"amount\":1,\"amount\":2}", XP_ARGS + "{}")) {
                reply.set(response("propose_self_level", args, 1));
                checks.equal(ApiOutcome.INVALID_RESPONSE, http.proposeLevel(endpoint, "test-model", KEY, XP).outcome(),
                        "无效工具参数不生成提案 " + args);
            }
            reply.set(response("unknown", XP_ARGS, 1));
            checks.equal(ApiOutcome.INVALID_RESPONSE, http.proposeLevel(endpoint, "test-model", KEY, XP).outcome(),
                    "未注册工具被拒绝");
            reply.set(response("propose_self_level", XP_ARGS, 2));
            checks.equal(ApiOutcome.INVALID_RESPONSE, http.proposeLevel(endpoint, "test-model", KEY, XP).outcome(),
                    "同一请求多次工具调用被拒绝");
            status.set(400);
            checks.equal(ApiOutcome.TOOL_UNAVAILABLE, http.proposeLevel(endpoint, "test-model", KEY, XP).outcome(),
                    "兼容接口拒绝工具时给专门提示");
            status.set(200);

            exerciseFlow(checks, http, endpoint, reply, calls);
            reply.set(response("inspect_game_command", "{\"root\":\"examplemod\"}", 1));
            checks.equal("examplemod", http.plan(endpoint, "test-model", KEY, "帮我调整", "examplemod", false).directive(),
                    "读取模组命令工具调用");
            checks.contains(request.get(), "inspect_game_command", "发送命令查询工具");
            reply.set(response("preview_game_command", "{\"command\":\"examplemod mode quiet\"}", 1));
            checks.equal("examplemod mode quiet", http.plan(endpoint, "test-model", KEY, "帮我调整",
                    "examplemod mode quiet", true).directive(), "预览模组命令");
            checks.equal(ApiOutcome.INVALID_RESPONSE, http.plan(endpoint, "test-model", KEY, "帮我调整",
                    "examplemod", false).outcome(), "查询阶段拒绝跳过语法选择");
            reply.set(response("preview_game_command", "{\"command\":\"a\",\"command\":\"b\"}", 1));
            checks.equal(ApiOutcome.INVALID_RESPONSE, http.plan(endpoint, "test-model", KEY, "帮我调整",
                    "examplemod", true).outcome(), "拒绝重复命令字段");
        } finally {
            server.stop(0);
        }
    }

    private static void exerciseFlow(Checks checks, ChatApiClient http, String endpoint,
                                     AtomicReference<String> reply, AtomicInteger calls) throws IOException {
        ArrayList<String> console = new ArrayList<>();
        ArrayList<String> broadcast = new ArrayList<>();
        ArrayList<String> commands = new ArrayList<>();
        AtomicReference<String> confirmationToken = new AtomicReference<>();
        ArrayList<String> buttonCommands = new ArrayList<>();
        ArrayDeque<Runnable> queued = new ArrayDeque<>();
        AtomicReference<Object> context = new AtomicReference<>(new Object());
        AtomicBoolean allowed = new AtomicBoolean(true);
        var diagnostic = Files.createTempFile("mcassistant-level-test-", ".log");
        ChatClient mock = new ChatClient() {
            @Override
            public ApiResult ask(String url, String model, String key, String question) {
                return http.ask(endpoint, model, key, question);
            }

            @Override
            public ApiResult proposeLevel(String url, String model, String key, String question) {
                return http.proposeLevel(endpoint, model, key, question);
            }
        };

        try {
            QueryEngine engine = new QueryEngine(console::add, broadcast::add,
                    () -> AssistantSettings.of("https://example.test/chat", "test-model"), () -> KEY, () -> "",
                    mock, new Diagnostics(diagnostic), queued::add, Runnable::run);
            engine.setCommandRunner(commands::add);
            engine.setProposalChecks(context::get, command -> allowed.get());
            engine.setConfirmationControls((token, command) -> {
                confirmationToken.set(token);
                buttonCommands.add(command);
            });
            int initialCalls = calls.get();
            engine.submit("给我加1000级等级");
            checks.equal(0, queued.size(), "含糊目标不请求模型");
            checks.contains(String.join("\n", console), "L2 基础难度", "澄清告知两种等级");
            engine.apply();
            checks.isTrue(commands.isEmpty(), "澄清未创建待确认项");

            for (String mixed : List.of("给我加1级经验等级再把时间改成白天", "把时间改成白天再给我加1级经验等级")) {
                engine.submit(mixed);
                engine.apply();
                checks.isTrue(commands.isEmpty() && queued.isEmpty(), "混合请求不会部分执行 " + mixed);
            }

            reply.set(response("propose_self_level", XP_ARGS, 1));
            engine.submit(XP);
            engine.apply();
            checks.isTrue(commands.isEmpty(), "在途请求不能直接确认");
            queued.remove().run();
            checks.equal(initialCalls + 1, calls.get(), "只调用模型一次");
            checks.contains(String.join("\n", console), "/experience add @s 1 levels", "确认前展示实际经验等级命令");
            checks.isTrue(commands.isEmpty(), "预览未自动执行");
            String previewedXp = confirmationToken.get();
            checks.isTrue(previewedXp != null, "本机预览发布对应按钮");
            checks.equal("experience add @s 1 levels", buttonCommands.getLast(), "悬停可显示待执行的准确命令");
            engine.clickConfirmation(previewedXp, true);
            engine.clickConfirmation(previewedXp, true);
            checks.equal(List.of("experience add @s 1 levels"), commands, "重复点击只发送一次");
            checks.contains(String.join("\n", console), "这条操作已失效", "使用过的按钮会提示失效");

            engine.setPublicAnswers(true);
            reply.set(response("propose_self_level", L2_ARGS, 1));
            engine.submit(L2);
            queued.remove().run();
            checks.contains(String.join("\n", broadcast), "hostility player @s difficulty base add 50", "开启公开时播报提案");
            checks.contains(String.join("\n", console), "difficulty base get", "L2 提示读取实际结果");
            String previewedL2 = confirmationToken.get();
            checks.isTrue(!previewedL2.equals(previewedXp), "每条提案有独立按钮标识");
            checks.notContains(String.join("\n", broadcast), previewedL2, "公开消息不包含本机按钮标识");
            engine.clickConfirmation(previewedXp, true);
            engine.clickConfirmation(previewedXp, false);
            checks.equal(1, commands.size(), "旧按钮不能执行或取消新提案");
            engine.clickConfirmation(previewedL2, true);
            checks.equal("hostility player @s difficulty base add 50", commands.getLast(), "L2 修改基础难度");
            checks.contains(String.join("\n", broadcast), "已提交", "公开状态称已提交");
            checks.notContains(String.join("\n", broadcast), "执行成功", "客户端不冒认服务器执行结果");
            commands.clear();

            engine.submit(L2);
            queued.remove().run();
            String cancelledL2 = confirmationToken.get();
            engine.clickConfirmation(cancelledL2, false);
            checks.contains(String.join("\n", broadcast), "已取消提案", "点击取消可发状态");
            engine.clickConfirmation(cancelledL2, true);
            checks.isTrue(commands.isEmpty(), "取消后按钮无法执行");

            engine.submit(L2);
            engine.cancel();
            queued.remove().run();
            engine.apply();
            checks.isTrue(commands.isEmpty(), "迟到的模型响应不能恢复已取消提案");

            engine.submit(L2);
            engine.submit("给我加1000级等级");
            queued.remove().run();
            engine.apply();
            checks.isTrue(commands.isEmpty(), "新请求使旧的在途提案失效");

            engine.submit(L2);
            queued.remove().run();
            allowed.set(false);
            engine.apply();
            checks.isTrue(commands.isEmpty(), "确认时权限变化不发送命令");
            engine.submit(L2);
            checks.equal(0, queued.size(), "服务器未提供命令时不调用模型");
            checks.contains(String.join("\n", console), "请检查权限", "提示本地权限或命令缺失");
            allowed.set(true);

            engine.submit(L2);
            queued.remove().run();
            context.set(new Object());
            engine.apply();
            checks.isTrue(commands.isEmpty(), "改变玩家或世界上下文使提案失效");
            engine.submit(L2);
            engine.reset();
            queued.remove().run();
            engine.apply();
            checks.isTrue(commands.isEmpty(), "断开会话使旧响应失效");

            reply.set(response("propose_self_level", XP_ARGS, 1));
            engine.submit(L2);
            queued.remove().run();
            engine.apply();
            checks.isTrue(commands.isEmpty(), "模型选择与用户意图冲突时无法执行");
            checks.contains(String.join("\n", console), "与请求不一致", "冲突原因告知玩家");
            reply.set(response("propose_self_level", "{\"kind\":\"hostility\",\"amount\":1000}", 1));
            engine.submit(L2);
            queued.remove().run();
            engine.apply();
            checks.isTrue(commands.isEmpty(), "模型自行改变数量时无法执行");

            reply.set("{\"choices\":[{\"message\":{\"content\":\"/experience add @s 99 levels\"}}]}");
            engine.submit(XP);
            queued.remove().run();
            engine.apply();
            checks.isTrue(commands.isEmpty(), "模型回复中的斜杠命令始终是普通文本");
            checks.contains(String.join("\n", console), "99 levels", "普通文本仍正常显示");

            engine.submit("把时间改成白天");
            String preset = confirmationToken.get();
            checks.equal("time set day", buttonCommands.getLast(), "时间和天气预设也提供按钮");
            checks.isTrue(commands.isEmpty(), "本地预设也要先点击");
            engine.clickConfirmation(preset, true);
            checks.equal(List.of("time set day"), commands, "点击提交本地预设");
            engine.submit("把天气改成晴天");
            String beforeReset = confirmationToken.get();
            engine.reset();
            engine.submit("把天气改成雷雨");
            String afterReset = confirmationToken.get();
            checks.isTrue(!beforeReset.equals(afterReset), "换连接后不会复用按钮标识");
            engine.clickConfirmation(beforeReset, true);
            checks.equal(1, commands.size(), "旧连接的按钮不能执行新提案");
            engine.clickConfirmation(afterReset, true);
            checks.equal("weather thunder", commands.getLast(), "新连接自己的按钮仍有效");
        } finally {
            Files.deleteIfExists(diagnostic);
        }
    }

    private static String response(String tool, String arguments, int count) {
        JsonArray calls = new JsonArray();
        for (int i = 0; i < count; i++) {
            JsonObject call = new JsonObject();
            call.addProperty("id", "call_" + i);
            call.addProperty("type", "function");
            JsonObject function = new JsonObject();
            function.addProperty("name", tool);
            function.addProperty("arguments", arguments);
            call.add("function", function);
            calls.add(call);
        }
        return "{\"choices\":[{\"message\":{\"content\":null,\"tool_calls\":" + calls + "}}]}";
    }
}
