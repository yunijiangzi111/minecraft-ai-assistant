package mcassistant.core;

import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** 用游戏提供的显示名或注册 ID 解析清除范围。 */
public final class EffectRequest {
    private static final Pattern CLEAR = Pattern.compile(
            "(?:只)?(?:清除|清空|移除|解除|取消)(?:掉)?(?:我身上的?|我自己的?|我的|自身的?)?(.+)");
    private static final Pattern ALL = Pattern.compile("(?:全部|所有)?(?:药水效果|状态效果|效果)");

    public record Effect(String id, String name) {}
    public record Result(String command, String notice) {}

    private EffectRequest() {}

    public static Result resolve(String imperative, Supplier<List<Effect>> currentEffects) {
        var en = Pattern.compile("(?i)(?:clear|remove) (?:only )?(?:my )?(.+?)(?: from me)?").matcher(imperative);
        if (en.matches()) {
            String target = en.group(1).toLowerCase(java.util.Locale.ROOT);
            if (target.matches("(?:all )?(?:my )?(?:potion |status )?effects")) {
                return new Result("effect clear @s", "");
            }
            String name = target.replaceFirst(" (?:potion |status )?effect$", "");
            String id = name.replace(' ', '_');
            var active = currentEffects.get();
            var found = active.stream().filter(effect -> name.equalsIgnoreCase(effect.name())
                    || effect.id().equals(id) || effect.id().equals("minecraft:" + id)).toList();
            if (found.size() == 1) return remove(found.getFirst());
            if (found.size() > 1) return ambiguous();
            if (target.matches("(?:the )?(?:last|previous) (?:potion |status )?effect")) {
                if (active.size() == 1) return remove(active.getFirst());
                return new Result("", Messages.tr("请指定要清除的效果。", "Specify the active effect to remove."));
            }
            if (target.endsWith(" effect")) return new Result("", Messages.tr("没有找到该状态效果。", "That effect is not active."));
            return null;
        }
        var match = CLEAR.matcher(imperative.replace(" ", ""));
        if (!match.matches()) return null;
        String target = match.group(1);
        if (ALL.matcher(target).matches()) return new Result("effect clear @s", "");
        var effects = currentEffects.get();
        if (target.matches("刚才(?:加的|施加的|的)(?:药水)?效果")) {
            if (effects.size() == 1) return remove(effects.getFirst());
            return new Result("", effects.isEmpty() ? Messages.tr("你身上当前没有生效的状态效果。", "You have no active effects.")
                    : Messages.tr("你身上当前有多个效果，请指定要清除的名称：", "Specify an effect: ") + String.join(Messages.tr("、", ", "), effects.stream().map(Effect::name).toList()));
        }
        var found = effects.stream().filter(effect -> target.equals(effect.id()) || target.equals(effect.name())
                || target.equals(effect.name() + "效果") || target.equals(effect.name() + "药水效果")).toList();
        if (found.size() == 1) return remove(found.getFirst());
        if (found.size() > 1) return ambiguous();
        return null;
    }

    private static Result ambiguous() {
        return new Result("", Messages.tr("有多个同名效果，请指定效果的注册 ID。", "Multiple effects match. Use the registry ID."));
    }

    private static Result remove(Effect effect) {
        return new Result("effect clear @s " + effect.id(), "");
    }
}
