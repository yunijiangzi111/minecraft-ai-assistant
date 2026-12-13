package mcassistant.probe;

import java.util.List;
import java.util.Optional;
import mcassistant.chatcmd.internal.core.*;
import mcassistant.core.*;
import mcassistant.core.local.*;
import mcassistant.core.search.SearchStatus;

final class LanguageTests {
    static void run(Checks c) {
        var parser = new CommandParser(AliasTable.defaultTable(), alias -> Optional.empty(), EnchantSyntax.ITEM_COMPONENT);
        String auth = ApiOutcome.AUTH.publicText();
        try {
            Messages.setLanguage("en_us");
            c.equal("Authentication failed", ApiOutcome.AUTH.publicText(), "switch after enum initialization");
            for (ApiOutcome value : ApiOutcome.values()) english(c, value.publicText());
            for (SearchStatus value : SearchStatus.values()) english(c, value.publicText());
            for (CommandType value : CommandType.values()) english(c, value.usage());
            for (String input : List.of("Recipe crafting table", "how do I craft a crafting table?",
                    "Show me the recipe for a crafting table", "crafting table recipe")) {
                var q = LocalQuestion.parse(input);
                c.equal(LocalQuestion.NAMED_RECIPE, q.kind(), input);
                c.equal("crafting table", q.target(), input);
            }
            c.equal("create:cogwheel", LocalQuestion.parse("recipe create:cogwheel").target(), "mod ID");
            c.equal(LocalQuestion.HELD_ITEM, LocalQuestion.parse("What am I holding?").kind(), "held");
            c.equal(LocalQuestion.HELD_RECIPE, LocalQuestion.parse("recipe held").kind(), "held recipe");
            c.equal(LocalQuestion.HELD_RECIPE, LocalQuestion.parse("How do I craft this?").kind(), "held question");
            c.equal(LocalQuestion.NONE, LocalQuestion.parse("How does a comparator work?").kind(), "normal question");
            c.equal("time set day", PresetCatalog.match("Please set the time to day!").command(), "day");
            c.equal("weather clear", PresetCatalog.match("clear the weather").command(), "weather");
            for (String q : List.of("How do I set time to night?", "do not set time to day", "set time to day and clear weather")) {
                c.isTrue(PresetCatalog.match(q) == null, q);
            }
            c.equal("say Hello World!", CommandRequest.explicit("run /say Hello World!"), "preserve arguments");
            c.equal("time set day", CommandRequest.explicit("执行 /time set day"), "Chinese accepted");
            c.equal("give diamond_sword 2", CommandRequest.imperative("Give me 2 diamond sword"), "give");
            c.equal("tp 1 2 3", CommandRequest.imperative("teleport me to 1 2 3"), "tp");
            c.isTrue(CommandRequest.toStronghold("Teleport me to the nearest stronghold"), "stronghold");
            c.equal("", CommandRequest.imperative("How do I teleport to a stronghold?"), "question");
            var effects = List.of(new EffectRequest.Effect("minecraft:night_vision", "Night Vision"),
                    new EffectRequest.Effect("minecraft:speed", "Speed"));
            c.equal("effect clear @s minecraft:night_vision", EffectRequest.resolve("clear night vision", () -> effects).command(), "one effect");
            c.equal("effect clear @s", EffectRequest.resolve("remove all my effects", () -> effects).command(), "clear all");
            c.equal("experience add @s 3 levels", LevelProposal.identify("add 3 XP levels").expected().command(), "XP");
            c.equal("hostility player @s difficulty base add 2", LevelProposal.identify("add 2 L2 difficulty levels").expected().command(), "L2");
            english(c, LevelProposal.identify("add 0 XP levels").notice());
            for (String input : List.of("#give diamond sword 2", "#always day", "#keep inventory off", "#time night", "#weather clear",
                    "#tp 1 2 3", "#effect speed 2 30", "#locate village", "#locate ancient city",
                    "#enchant sharpness5", "#gamerule keepInventory on", "#gamemode creative",
                    "#difficulty hard", "#xp 4", "#summon zombie", "#reset weather")) {
                var parsed = parser.parse(input);
                c.equal(ParseResult.Status.OK, parsed.status(), input);
                english(c, parsed.hint());
            }
            c.equal("give @s minecraft:diamond_sword 2", parser.parse("#give diamond swords 2").payload(), "plural items");
            for (String input : List.of("#clear items", "#clear mobs", "#reset all")) {
                var pending = parser.parse(input);
                c.equal(ParseResult.Status.CONFIRM, pending.status(), input);
                c.equal(List.of("#confirm", "#cancel"), pending.suggestions(), "English confirmation");
                english(c, pending.hint());
            }
            c.equal(ParseResult.Status.CONFIRM_ACCEPT, parser.parse("#confirm").status(), "confirm");
            c.equal(ParseResult.Status.CONFIRM_DECLINE, parser.parse("#cancel").status(), "cancel");
            c.equal(ParseResult.Status.UNKNOWN_VALUE, parser.parse("#clear mobz").status(), "no fuzzy deletion");
            english(c, parser.parse("#time").hint());
            english(c, parser.parse("#xyzabc").hint());
            c.contains(ChatText.replyLines(1, "Answer", false).getFirst(), "Reply", "English prefix");
            Messages.setLanguage("fr_fr");
            c.equal("Authentication failed", ApiOutcome.AUTH.publicText(), "fallback English");
            Messages.setLanguage("zh_tw");
            c.equal(auth, ApiOutcome.AUTH.publicText(), "switch back to Chinese");
            c.contains(parser.parse("#clear items").hint(), "确认", "Chinese notice for English input");
        } finally {
            Messages.setLanguage("zh_cn");
        }
    }

    private static void english(Checks c, String text) {
        c.isTrue(text.codePoints().noneMatch(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN), text);
    }
}
