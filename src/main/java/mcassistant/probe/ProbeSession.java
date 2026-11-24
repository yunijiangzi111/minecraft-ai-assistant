package mcassistant.probe;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import mcassistant.core.QueryEngine;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/** 注册客户端 /ds 命令，按搜索开关将提问交给对应流程。 */
public final class ProbeSession {
    private final AssistantRuntime runtime;

    public ProbeSession(AssistantRuntime runtime) {
        this.runtime = runtime;
    }

    public void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("ds")
                .executes(context -> {
                    local("用法：");
                    local("/ds <问题>  回车直接提交，聊天框上的「公开问答」决定显示范围");
                    local("/ds apply  执行预览过的本地预设（只执行一次）");
                    local("打开「联网搜索」后，下一条 /ds 提问会使用一次搜索，提交后自动关闭");
                    local("/ds search <关键词>  开启「联网搜索」后也可用此命令搜索");
                    local("/ds cancel  取消待执行预设并关闭联网搜索");
                    local("/ds status  查看本次连接的请求次数");
                    local("按 F8 打开本机设置（端点、模型 ID、模型 Key、搜索 Key）");
                    return 1;
                })
                .then(Commands.literal("status").executes(context -> {
                    local(runtime.engine().status());
                    local(runtime.searchFlow().status());
                    return 1;
                }))
                .then(Commands.literal("send").executes(context -> {
                    local("[DS] 直接输入 /ds <问题> 后回车即可提交");
                    return 1;
                }))
                .then(Commands.literal("apply").executes(context -> {
                    runtime.engine().apply();
                    return 1;
                }))
                .then(Commands.literal("confirm").executes(context -> {
                    local("[DS 搜索] 打开聊天框上方的「联网搜索」，然后用 /ds 提交关键词");
                    return 1;
                }))
                .then(Commands.literal("cancel").executes(context -> {
                    runtime.engine().cancelPreset();
                    runtime.searchFlow().invalidate();
                    local("[DS] 已取消待执行预设并关闭联网搜索");
                    return 1;
                }))
                .then(Commands.literal("search")
                        .then(Commands.argument("query", StringArgumentType.greedyString())
                                .executes(context -> {
                                    runtime.searchFlow().submit(StringArgumentType.getString(context, "query"),
                                            runtime.engine().publicAnswers());
                                    return 1;
                                })))
                .then(Commands.argument("question", StringArgumentType.greedyString())
                        .executes(context -> {
                            String question = StringArgumentType.getString(context, "question");
                            if (runtime.searchFlow().enabled()) {
                                runtime.searchFlow().submit(question, runtime.engine().publicAnswers());
                            } else {
                                runtime.engine().submit(question);
                            }
                            return 1;
                        })));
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
