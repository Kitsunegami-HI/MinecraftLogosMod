package dev.logos.compat.jei;

import java.util.Comparator;
import java.util.List;

import org.jspecify.annotations.Nullable;

import dev.logos.LogosMod;
import dev.logos.alchemy.AlchemyRecipe;
import dev.logos.client.ClientAlchemyRecipes;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.registration.ISubtypeRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.ItemLike;

/** JEI integration, loaded only when JEI is installed: lists what the alchemy table's process cards make. */
@JeiPlugin
public final class LogosJeiPlugin implements IModPlugin {
    /**
     * The order JEI lists alchemy recipes in (it keeps the order they are added): by process as the table
     * orders them, then by id, so one process's recipes sit together, such as the distillations of mercury.
     */
    private static final Comparator<RecipeHolder<AlchemyRecipe>> BY_PROCESS =
            Comparator.comparing((RecipeHolder<AlchemyRecipe> holder) -> holder.value().process()).thenComparing(RecipeHolder::id);
    private static @Nullable IJeiRuntime runtime;

    @Override
    public Identifier getPluginUid() {
        return Identifier.fromNamespaceAndPath(LogosMod.MODID, "jei");
    }

    /** Each emerald tablet is its own entry: they are one item told apart by which line they carry. */
    @Override
    public void registerItemSubtypes(ISubtypeRegistration registration) {
        registration.registerFromDataComponentTypes(LogosMod.EMERALD_TABLET_ITEM.get(), LogosMod.EMERALD_TABLET.get());
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new AlchemyRecipeCategory(registration.getJeiHelpers().getGuiHelper()));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        registration.addRecipes(AlchemyRecipeCategory.TYPE, ClientAlchemyRecipes.all().stream().sorted(BY_PROCESS).toList());
    }

    @Override
    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addCraftingStation(AlchemyRecipeCategory.TYPE, LogosMod.ALCHEMY_TABLE_ITEM.get());
        // Calcination burns whatever a furnace, blast furnace or smoker cooks, given a blast furnace beside the table.
        registration.addCraftingStation(mezz.jei.api.constants.RecipeTypes.SMELTING, LogosMod.ALCHEMY_TABLE_ITEM.get());
        registration.addCraftingStation(mezz.jei.api.constants.RecipeTypes.BLASTING, LogosMod.ALCHEMY_TABLE_ITEM.get());
        registration.addCraftingStation(mezz.jei.api.constants.RecipeTypes.SMOKING, LogosMod.ALCHEMY_TABLE_ITEM.get());
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        runtime = jeiRuntime;
    }

    @Override
    public void onRuntimeUnavailable() {
        runtime = null;
    }

    /** Opens JEI on the alchemy table's recipes (client scenarios). */
    public static void showAlchemyRecipes() {
        live().getRecipesGui().showTypes(List.of(AlchemyRecipeCategory.TYPE));
    }

    /** Opens JEI on the recipes that make {@code item} (client scenarios). */
    public static void showRecipesFor(ItemLike item) {
        live().getRecipesGui().show(focus(item, false));
    }

    /** Opens JEI on the recipes that use {@code item}, as its uses key does (client scenarios). */
    public static void showUsesFor(ItemLike item) {
        live().getRecipesGui().show(focus(item, true));
    }

    /** The alchemy recipes in the order JEI lists them (client scenarios). */
    public static List<RecipeHolder<AlchemyRecipe>> alchemyRecipes() {
        return live().getRecipeManager().createRecipeLookup(AlchemyRecipeCategory.TYPE).get().toList();
    }

    /** Ids of the alchemy recipes JEI lists making {@code item}, or with {@code uses} using it (client scenarios). */
    public static List<Identifier> alchemyRecipesWith(ItemLike item, boolean uses) {
        return live().getRecipeManager().createRecipeLookup(AlchemyRecipeCategory.TYPE).limitFocus(List.of(focus(item, uses)))
                .get().map(holder -> holder.id().identifier()).toList();
    }

    private static IFocus<ItemStack> focus(ItemLike item, boolean uses) {
        RecipeIngredientRole role = uses ? RecipeIngredientRole.INPUT : RecipeIngredientRole.OUTPUT;
        return live().getJeiHelpers().getFocusFactory().createFocus(role, VanillaTypes.ITEM_STACK, new ItemStack(item));
    }

    private static IJeiRuntime live() {
        if (runtime == null) throw new IllegalStateException("JEI has not started");
        return runtime;
    }
}
