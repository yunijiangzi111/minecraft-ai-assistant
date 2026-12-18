package mcassistant.compat;

import mcassistant.probe.RecipeViewer;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;

/** Discovered by JEI, never loaded from the mod entry point. */
@JeiPlugin
public final class JeiBridge implements IModPlugin {
    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("mcassistant_probe", "recipe_viewer");
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        RecipeViewer.register((stack, uses) -> {
            var role = uses ? RecipeIngredientRole.INPUT : RecipeIngredientRole.OUTPUT;
            var focus = runtime.getJeiHelpers().getFocusFactory().createFocus(role, VanillaTypes.ITEM_STACK, stack);
            runtime.getRecipesGui().show(focus);
        });
    }

    @Override
    public void onRuntimeUnavailable() {
        RecipeViewer.register(null);
    }
}
