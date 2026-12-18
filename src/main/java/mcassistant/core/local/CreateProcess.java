package mcassistant.core.local;

import static mcassistant.core.Messages.tr;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** A read-only view of a synced Create recipe, using its serialized form, never the mod JAR's defaults. */
public final class CreateProcess {
    private CreateProcess() {}

    public static String machine(String type) {
        return switch (type) {
            case "create:pressing" -> tr("动力冲压机", "Mechanical Press");
            case "create:mixing" -> tr("动力搅拌器 + 工作盆", "Mechanical Mixer + Basin");
            case "create:compacting" -> tr("动力冲压机 + 工作盆", "Mechanical Press + Basin");
            case "create:cutting" -> tr("动力锯", "Mechanical Saw");
            case "create:milling" -> tr("石磨", "Millstone");
            case "create:crushing" -> tr("粉碎轮", "Crushing Wheels");
            case "create:deploying" -> tr("机械手", "Deployer");
            case "create:item_application" -> tr("手持使用", "Manual application");
            case "create:emptying" -> tr("分液池", "Item Drain");
            case "create:filling" -> tr("注液器", "Spout");
            case "create:sandpaper_polishing" -> tr("砂纸打磨", "Sandpaper polishing");
            case "create:splashing" -> tr("鼓风机水洗", "Bulk washing");
            case "create:haunting" -> tr("鼓风机缠魂", "Bulk haunting");
            case "create:mechanical_crafting" -> tr("动力合成器", "Mechanical Crafter");
            case "create:sequenced_assembly" -> tr("序列组装", "Sequenced assembly");
            default -> "";
        };
    }

    /** Resolves item IDs, #item tags and ~fluid IDs into plain display names. */
    public static List<String> describe(JsonObject recipe, String target, int requested, Function<String, String> names) {
        return read(recipe, target, requested, names, null);
    }

    public record Demand(List<String> alternatives, int count) {}
    public record Supplies(String machine, String summary, boolean probabilistic, int batches, List<Demand> materials,
                           List<String> separate) {}

    public static Supplies supplies(JsonObject recipe, String target, int requested,
                                    Function<String, String> names, int confidence) {
        var cart = new Cart(confidence);
        var lines = read(recipe, target, requested, names, cart);
        return new Supplies(lines.get(0), lines.get(1), cart.probabilistic, cart.batches, cart.demands(), cart.separate(names));
    }

    // Keep registry keys, never parse localized labels. Merge repeated steps before checking stock.
    private static final class Cart {
        final int confidence;
        int batches;
        boolean probabilistic;
        final Map<List<String>, Integer> items = new LinkedHashMap<>();
        final Map<JsonElement, Integer> fluids = new LinkedHashMap<>();
        final Map<JsonElement, Integer> tools = new LinkedHashMap<>();

        Cart(int confidence) {
            require(confidence >= 90 && confidence <= 99);
            this.confidence = confidence;
        }

        void add(JsonElement value, int count) {
            if (value.isJsonObject() && value.getAsJsonObject().has("amount")) {
                fluids.merge(value, count, Math::addExact);
            } else {
                List<String> keys = new ArrayList<>();
                if (value.isJsonArray()) {
                    for (var entry : value.getAsJsonArray()) keys.add(key(entry.getAsJsonObject()));
                } else keys.add(key(value.getAsJsonObject()));
                items.merge(keys.stream().distinct().sorted().toList(), count, Math::addExact);
            }
            require(items.size() + fluids.size() + tools.size() <= 64);
        }

        List<Demand> demands() {
            return items.entrySet().stream().map(e -> new Demand(e.getKey(), e.getValue())).toList();
        }

        List<String> separate(Function<String, String> names) {
            List<String> lines = new ArrayList<>();
            fluids.forEach((value, count) -> lines.add(tr("另备流体  ", "Fluid needed  ") + input(value, names, count)));
            tools.forEach((value, count) -> lines.add(tr("保留工具  ", "Reusable tool  ") + input(value, names, count)));
            return List.copyOf(lines);
        }
    }

    private static List<String> read(JsonObject recipe, String target, int requested,
                                     Function<String, String> names, Cart cart) {
        String type = recipe.get("type").getAsString();
        String machine = machine(type);
        require(!machine.isEmpty() && requested > 0 && requested <= RecipeQuery.MAX_AMOUNT);
        boolean sequence = type.equals("create:sequenced_assembly");
        var results = recipe.getAsJsonArray("results");
        JsonObject first = results.get(0).getAsJsonObject();
        require(first.get("id").getAsString().equals(target) && !first.has("amount") && !first.has("components"));
        int count = positive(first, "count", 1);
        int batches = (requested - 1) / count + 1;
        List<String> lines = new ArrayList<>();
        BigDecimal weight = chance(first);
        BigDecimal total = BigDecimal.ONE;
        if (sequence) {
            total = BigDecimal.ZERO;
            for (var output : results) total = total.add(chance(output.getAsJsonObject()));
        }
        require(weight.signum() > 0 && weight.compareTo(total) <= 0);
        String heat = heat(recipe);
        lines.add(machine + heat);
        boolean certain = weight.compareTo(total) == 0;
        String estimate = "";
        if (cart != null && !certain) {
            cart.probabilistic = true;
            // Assembly selects a whole result stack. ProcessingOutput rolls once for each item.
            double chance = weight.divide(total, MathContext.DECIMAL128).doubleValue();
            var plan = BatchChance.estimate(sequence ? batches : requested, sequence ? 1 : count, chance, cart.confidence);
            batches = plan.batches();
            estimate = plan.probability() >= 1 ? ">99.99%" : percent(BigDecimal.valueOf(plan.probability()), BigDecimal.ONE);
        }
        if (cart != null) cart.batches = batches;
        if (certain) {
            lines.add(tr("每次产出 ", "Per batch ") + count + " × " + batches
                    + tr(" 次 = ", " batches = ") + (long) count * batches);
        } else if (cart != null) {
            lines.add(batches + tr(" 次  ·  预计达标 ", " runs  ·  ~") + estimate + tr("  ·  非保底", "  ·  no guarantee"));
        } else {
            lines.add(!sequence && count > 1
                    ? tr("每次独立判定 ", "Independent rolls per batch: ") + count + tr(" 件，每件 ", ", each ") + percent(weight, total)
                    : tr("每次成功率 ", "Per attempt ") + percent(weight, total)
                    + tr("，成功时产出 ", ", success yields ") + count);
            lines.add(tr("以下按 ", "Inputs for ") + batches + tr(" 次尝试备料，不保证达标", " attempts. Output not guaranteed."));
        }
        if (sequence) {
            int loops = positive(recipe, "loops", 1);
            var steps = recipe.getAsJsonArray("sequence");
            require(!steps.isEmpty() && steps.size() <= 12);
            lines.add(tr("起始材料  ", "Start with  ") + input(recipe.get("ingredient"), names, batches)
                    + tr("  ·  每件依次循环 ", "  ·  Repeat per item ×") + loops + tr(" 轮", ""));
            if (cart != null) cart.add(recipe.get("ingredient"), batches);
            int times = Math.multiplyExact(loops, batches);
            int index = 0;
            for (var raw : steps) {
                JsonObject step = raw.getAsJsonObject();
                String id = step.get("type").getAsString();
                require(switch (id) {
                    case "create:deploying", "create:pressing", "create:cutting", "create:filling" -> true;
                    default -> false;
                });
                String extra = inputs(step, 1, times, names, cart);
                lines.add(++index + ". " + machine(id) + (extra.isEmpty() ? "" : tr("  ·  总计 ", "  ·  total ") + extra));
            }
        } else {
            lines.add(tr("总投入  ", "Total inputs  ") + inputs(recipe, 0, batches, names, cart));
            if (results.size() > 1) {
                List<String> extras = new ArrayList<>();
                for (int i = 1; i < results.size(); i++) {
                    var output = results.get(i).getAsJsonObject();
                    var p = chance(output);
                    require(p.compareTo(BigDecimal.ONE) <= 0);
                    boolean fluid = output.has("amount");
                    String label = names.apply((fluid ? "~" : "") + output.get("id").getAsString());
                    String size = fluid ? " " + positive(output, "amount", 1) + " mB" : " ×" + positive(output, "count", 1);
                    extras.add(label + size + " (" + percent(p, BigDecimal.ONE) + ")");
                }
                lines.add(tr("每次另有  ", "Also per batch  ") + String.join(" + ", extras));
            }
        }
        return List.copyOf(lines);
    }

    private static String heat(JsonObject recipe) {
        String heat = recipe.has("heat_requirement") ? recipe.get("heat_requirement").getAsString() : "none";
        return switch (heat) {
            case "none" -> "";
            case "heated" -> tr("  ·  需加热", "  ·  Heated");
            case "superheated" -> tr("  ·  需超级加热", "  ·  Superheated");
            default -> throw new IllegalArgumentException("Unknown heat");
        };
    }

    private static String inputs(JsonObject recipe, int start, int times, Function<String, String> names, Cart cart) {
        JsonArray ingredients = recipe.getAsJsonArray("ingredients");
        require(!ingredients.isEmpty() && ingredients.size() <= 32);
        boolean keep = recipe.has("keep_held_item") && recipe.get("keep_held_item").getAsBoolean();
        if (keep) require(ingredients.size() == 2);
        Map<JsonElement, Integer> counts = new LinkedHashMap<>();
        for (int i = start; i < ingredients.size(); i++) {
            if (keep && i == 1) continue;
            counts.merge(ingredients.get(i), times, Math::addExact);
        }
        List<String> labels = new ArrayList<>();
        counts.forEach((value, count) -> {
            labels.add(input(value, names, count));
            if (cart != null) cart.add(value, count);
        });
        if (keep) {
            labels.add(tr("保留手持物 ", "Keep held item ") + input(ingredients.get(1), names, 1));
            if (cart != null) cart.tools.put(ingredients.get(1), 1);
        }
        return String.join(" + ", labels);
    }

    private static String input(JsonElement value, Function<String, String> names, int count) {
        if (value.isJsonArray()) {
            var choices = value.getAsJsonArray();
            require(!choices.isEmpty() && choices.size() <= 128);
            List<String> options = new ArrayList<>();
            for (var choice : choices) options.add(item(choice.getAsJsonObject(), names));
            return "(" + String.join(" / ", options) + ") ×" + count;
        }
        JsonObject obj = value.getAsJsonObject();
        if (obj.has("amount")) {
            long amount = (long) positive(obj, "amount", 1) * count;
            String label;
            if (obj.has("fluid") && !obj.has("components")) {
                label = names.apply("~" + obj.get("fluid").getAsString());
            } else if (obj.has("children") && obj.get("type").getAsString().equals("neoforge:compound")) {
                List<String> choices = new ArrayList<>();
                for (var child : obj.getAsJsonArray("children")) {
                    var fluid = child.getAsJsonObject();
                    require(fluid.size() == 1 && fluid.has("fluid"));
                    choices.add(names.apply("~" + fluid.get("fluid").getAsString()));
                }
                require(!choices.isEmpty());
                label = String.join(" / ", choices);
            } else throw new IllegalArgumentException("Special fluid");
            return label + " " + amount + " mB";
        }
        return item(obj, names) + " ×" + count;
    }

    private static String item(JsonObject obj, Function<String, String> names) {
        return names.apply(key(obj));
    }

    private static String key(JsonObject obj) {
        require(obj.size() == 1 && (obj.has("item") || obj.has("tag")));
        return obj.has("tag") ? "#" + obj.get("tag").getAsString() : obj.get("item").getAsString();
    }

    private static int positive(JsonObject obj, String field, int fallback) {
        int n = obj.has(field) ? obj.get(field).getAsBigDecimal().intValueExact() : fallback;
        require(n > 0);
        return n;
    }

    private static BigDecimal chance(JsonObject obj) {
        BigDecimal n = obj.has("chance") ? obj.get("chance").getAsBigDecimal() : BigDecimal.ONE;
        require(n.signum() >= 0 && n.scale() >= -50 && n.scale() <= 50);
        return n;
    }

    private static String percent(BigDecimal n, BigDecimal total) {
        var value = n.movePointRight(2).divide(total, 2, RoundingMode.HALF_UP);
        if (n.signum() > 0 && value.signum() == 0) return "<0.01%";
        if (n.compareTo(total) < 0 && value.intValue() == 100) return ">99.99%";
        return value.stripTrailingZeros().toPlainString() + "%";
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Unsupported Create recipe");
    }
}
