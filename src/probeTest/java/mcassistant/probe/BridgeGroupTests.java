package mcassistant.probe;

import mcassistant.chatcmd.internal.core.AliasTable;
import mcassistant.chatcmd.internal.core.CommandParser;
import mcassistant.chatcmd.internal.core.EnchantSyntax;
import mcassistant.chatcmd.internal.core.ItemIdResolver;
import mcassistant.chatcmd.internal.core.ParseResult;

import java.util.Optional;

/** 合包内置的 ChatCmd 解析层：普通聊天不拦截、## 逃生、常用别名与错误提示。 */
public final class BridgeGroupTests {
    private static final ItemIdResolver ITEMS = new ItemIdResolver() {
        @Override
        public Optional<String> resolve(String alias) {
            return "apple".equals(alias) ? Optional.of("minecraft:apple") : Optional.empty();
        }
    };

    private BridgeGroupTests() {
    }

    public static void run(Checks checks) {
        CommandParser parser = new CommandParser(AliasTable.defaultTable(), ITEMS, EnchantSyntax.ITEM_COMPONENT);

        checks.equal(ParseResult.Status.NOT_MY_INPUT, parser.parse("普通聊天").status(),
                "普通聊天不应被拦截");
        checks.equal(ParseResult.Status.NOT_MY_INPUT, parser.parse("大家好，今天天气不错").status(),
                "带标点的普通聊天不应被拦截");

        ParseResult escape = parser.parse("##你好");
        checks.equal(ParseResult.Status.ESCAPE_CHAT, escape.status(), "## 应是逃生通道");
        checks.equal("#你好", escape.payload(), "逃生生应剥掉一个 #");

        ParseResult time = parser.parse("#时间 白天");
        checks.equal(ParseResult.Status.OK, time.status(), "时间别名应能解析");
        checks.equal("time set day", time.command().orElse(""), "应生成 time set day");

        ParseResult give = parser.parse("#give apple");
        checks.equal(ParseResult.Status.OK, give.status(), "give 应能解析");
        checks.contains(give.command().orElse(""), "give @s minecraft:apple", "应补默认目标与物品 ID");

        checks.equal(ParseResult.Status.BAD_ARGS, parser.parse("#时间").status(), "缺参数应提示用法");
        checks.equal(ParseResult.Status.UNKNOWN_VALUE, parser.parse("#时间 白天 天气 晴天").status(),
                "多余参数应提示取值无效");
        checks.isTrue(parser.parse("#xyzabc").status() != ParseResult.Status.OK, "无法识别的命令不应执行");
        checks.isTrue(parser.parse("#xyzabc").hint().length() > 0, "无法识别时应给出用法提示");
    }
}
