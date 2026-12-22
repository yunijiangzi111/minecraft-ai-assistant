package mcassistant.probe;

import static mcassistant.core.Messages.tr;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import mcassistant.core.QueryEngine;
import mcassistant.core.local.RecipeQuery;
import mcassistant.core.local.LocalQuestion;
import mcassistant.core.local.PrivateRequest;
import mcassistant.ui.UiText;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** 注册客户端 /ai 命令，按搜索开关将提问交给对应流程。 */
public final class ProbeSession {
    private final AssistantRuntime runtime;

    public ProbeSession(AssistantRuntime runtime) {
        this.runtime = runtime;
    }

    public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        register(dispatcher, "ai");
        register(dispatcher, "ds");
    }

    private void register(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .executes(context -> {
                    if (UiText.english()) {
                        local(runtime.modelStatus(name));
                        local("F8: choose a provider and enter your API key.");
                        local("/ai uses your selection. /ds stays on DeepSeek. Try /ai terminal.");
                        local("/ai local recipe crafting table — private lookup, no API or search.");
                        recipeHelp();
                        local("/ai held or /ai recipe held — inspect your main hand.");
                        local("/ai recipe crafting table — use an item name or ID.");
                        local("/ai set time to day or /ai run /time set day — confirm before execution.");
                        local("/ai clear night vision or /ai teleport me to the nearest stronghold");
                        local("/ai add 1 XP level — requests a model proposal.");
                        local("/ai status — show active model and request counts.");
                        local("/ai cancel — cancel requests, pending action and search.");
                        local("Search sends the next regular question to DeepSeek Search.");
                        return 1;
                    }
                    local(runtime.modelStatus(name));
                    local("/ai 使用所选服务，/ds 固定 DeepSeek。/ai 终端 打开本机工具。");
                    local("/ai <问题>  回车直接提交，聊天框上的「公开问答」决定显示范围");
                    local("/ai 执行 /time set day  预览原版命令，点击确认后提交");
                    local("/ai local 配方 工作台  仅在本机查询，不联网、不公开");
                    recipeHelp();
                    local("/ai 配方 <物品名或 ID>  优先查询已同步配方");
                    local("/ai 把我传送到要塞  房主点击确认后定位并传送");
                    local("/ai 让火不要再蔓延  描述目标，助手查询可用命令，点击确认后提交");
                    local("/ai 给我加1级经验等级  提案显示后可点击确认执行");
                    local("打开「联网搜索」后，下次普通提问会搜索一次。搜索与总结可能分别计费。");
                    local("/ai search <关键词>  开启「联网搜索」后也可用此命令搜索");
                    local("/ai cancel  取消请求、待确认操作和联网搜索");
                    local("/ai status  查看本次连接的请求次数");
                    local("按 F8 打开本机设置（端点、模型 ID、模型 Key、搜索 Key）");
                    return 1;
                })
                .then(Commands.literal("status").executes(context -> {
                    local(runtime.modelStatus(name));
                    local(runtime.engine().status());
                    local(runtime.searchFlow().status());
                    return 1;
                }))
                .then(Commands.literal("send").executes(context -> {
                    local(tr("[AI] 直接输入 /ai <问题> 后回车即可提交", "[AI] Submit with /ai <question>."));
                    return 1;
                }))
                .then(Commands.literal("apply")
                        .then(Commands.argument("token", StringArgumentType.word()).executes(context -> {
                            runtime.engine().clickConfirmation(StringArgumentType.getString(context, "token"), true);
                            return 1;
                        }))
                        .executes(context -> {
                            runtime.engine().apply();
                            return 1;
                        }))
                .then(Commands.literal("confirm").executes(context -> {
                    local(tr("[AI 搜索] 打开聊天框上方的「联网搜索」，然后用 /ai 提交关键词", "[AI Search] Enable Search above chat, then enter /ai <query>."));
                    return 1;
                }))
                .then(Commands.literal("cancel")
                        .then(Commands.argument("token", StringArgumentType.word()).executes(context -> {
                            runtime.engine().clickConfirmation(StringArgumentType.getString(context, "token"), false);
                            return 1;
                        }))
                        .executes(context -> {
                            runtime.engine().cancel();
                            runtime.desk().invalidate();
                            runtime.searchFlow().invalidateModel();
                            local(UiText.tr("[AI] 已取消请求、待确认操作和联网搜索。已发送的请求仍可能计费。",
                                    "[AI] Requests, pending action and search cancelled. Sent requests may still be billed."));
                            return 1;
                        }))
                .then(Commands.literal("local")
                        .executes(context -> localQuery(""))
                        .then(Commands.argument("lookup", StringArgumentType.greedyString())
                                .executes(context -> localQuery(StringArgumentType.getString(context, "lookup")))))
                .then(Commands.literal("search")
                        .then(Commands.argument("query", StringArgumentType.greedyString())
                                .executes(context -> {
                                    String query = StringArgumentType.getString(context, "query");
                                    if (isPrivate(query)) return localQuery(query);
                                    runtime.engine().cancelPreset();
                                    runtime.searchFlow().submit(StringArgumentType.getString(context, "query"),
                                            runtime.engine().publicAnswers(), runtime.route(name));
                                    return 1;
                                })))
                .then(Commands.argument("question", StringArgumentType.greedyString())
                        .executes(context -> {
                            String question = StringArgumentType.getString(context, "question");
                            if (isPrivate(question)) return localQuery(question);
                            if (LocalQuestion.parse(question).kind() != LocalQuestion.NONE) {
                                runtime.searchFlow().invalidate();
                            }
                            if (runtime.searchFlow().enabled()) {
                                runtime.engine().cancelPreset();
                                runtime.searchFlow().submit(question, runtime.engine().publicAnswers(), runtime.route(name));
                            } else {
                                runtime.engine().submit(question, runtime.route(name));
                            }
                            return 1;
                        })));
    }

    private static boolean isPrivate(String text) {
        return PrivateRequest.matches(text) || RecipeQuery.parse(text) != null
                || text.matches("(?iU)(配方|recipes?)(?:(?:\\s+|[:：]).*)?");
    }

    private int localQuery(String query) {
        // Disarm one-shot search even when the user supplied an incomplete local query.
        runtime.searchFlow().invalidate();
        if (PrivateRequest.matches(query)) {
            runtime.engine().cancelPreset();
            runtime.desk().privateRequest(query);
        } else if (query.strip().matches("(?i)(?:配方|recipes?|查用途|用途|uses)")) {
            runtime.engine().cancelPreset();
            runtime.desk().browseAfterChat(query.strip().matches("(?i)(?:查用途|用途|uses)"));
        } else if (query.isBlank()) {
            recipeHelp();
            local(tr("[AI 本地] /ai local 手上是什么  ·  /ai local 配方 工作台",
                    "[AI Local] /ai local held  ·  /ai local recipe crafting table"));
        } else {
            runtime.engine().submitLocal(query);
        }
        return 1;
    }

    private static void recipeHelp() {
        local(tr("/ai 终端  ·  /ai 方案  ·  /ai 饰品背包  ·  /ai 建筑搭配",
                "/ai terminal  ·  /ai plans  ·  /ai backpack  ·  /ai palette"));
        local(tr("/ai 比方案 17 create:brass_ingot  ·  比较工作台和机械动力的缺料",
                "/ai compareplans 17 create:brass_ingot  ·  compare crafting and Create shortages"));
        local(tr("/ai 能做多少 火把  ·  /ai 能加工多少 create:precision_mechanism  ·  按背包反查",
                "/ai capacity torch  ·  /ai machinecapacity create:precision_mechanism  ·  from inventory"));
        local(tr("/ai 缺料 65 火把  ·  /ai 工序 17 create:brass_ingot  ·  仅本机",
                "/ai missing 65 torch  ·  /ai process 17 create:brass_ingot  ·  private"));
        local(tr("/ai 备料 10 create:precision_mechanism  ·  核对背包，概率产物按 95% 估算",
                "/ai supplies 10 create:precision_mechanism  ·  inventory check, 95% target"));
        if (RecipeViewer.available()) local(tr("/ai local jei 主手  ·  /ai local jeiuses 铁锭",
                "/ai local jei held  ·  /ai local jeiuses iron ingot"));
        local(tr("/ai local 材料 64 火把  ·  /ai local 图解 钻石镐",
                "/ai local plan 64 torch  ·  /ai local view diamond pickaxe"));
        local(tr("/ai local 用途 铁锭 @*  ·  点「配方」查物品，命令末尾加 #2 翻页",
                "/ai local uses iron ingot @*  ·  Click Recipes to browse. Add #2 for page 2."));
    }

    private static void local(String line) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.gui == null) {
            return;
        }
        minecraft.gui.getChat().addMessage(Component.literal(line));
    }

    /** 供测试断言用的纯逻辑入口。 */
    public static String questionError(String question) {
        return QueryEngine.questionError(question);
    }
}
