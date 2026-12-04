package dev.logos.client.uitest;

import java.util.Comparator;
import java.util.List;

import com.google.common.collect.Comparators;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ItemLike;
import net.neoforged.fml.ModList;

/**
 * The alchemy table's recipes in JEI, process by process, and the recipes that make an echo page; the
 * redstone distillation is listed for mercury, sulfur and redstone alike. Needs JEI in the run, so it is
 * kept out of the logos group: {@code gradlew runClient -Pjei -PldTest=logos_jei_alchemy}.
 */
@LDLRegisterClient(name = "logos_jei_alchemy", group = "logos_jei", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class JeiAlchemyScenario implements UIScenario {
    /** Distils redstone into mercury and sulfur; a player could not find it among the alchemy recipes. */
    private static final ResourceLocation MERCURY_FROM_REDSTONE = ResourceLocation.fromNamespaceAndPath(dev.logos.LogosMod.MODID, "alchemy/mercury_from_redstone");

    @Override
    public void configure(ScenarioOptions o) {
        o.tags("logos", "jei", "alchemy").guiScale(2);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE)
                .step("JEI is installed", ctx -> {
                    if (!ModList.get().isLoaded("jei")) throw new AssertionError("run with -Pjei");
                })
                .ticks(40)
                .step("show the alchemy recipes", ctx -> dev.logos.compat.jei.LogosJeiPlugin.showAlchemyRecipes())
                .ticks(10)
                .screenshot("jei_alchemy")
                .step("show how an echo page is made", ctx -> dev.logos.compat.jei.LogosJeiPlugin.showRecipesFor(dev.logos.item.PageTier.ECHO.inscribed()))
                .ticks(10)
                .screenshot("jei_echo_page")
                .step("show how solar blossoms are sublimed", ctx -> dev.logos.compat.jei.LogosJeiPlugin.showRecipesFor(dev.logos.LogosMod.SOLAR_BLOSSOM.get()))
                .ticks(10)
                .screenshot("jei_solar_blossom")
                .step("show how firmament liquor is made", ctx -> dev.logos.compat.jei.LogosJeiPlugin.showRecipesFor(dev.logos.LogosMod.FIRMAMENT_LIQUID.get()))
                .ticks(10)
                .screenshot("jei_firmament_liquid")
                .step("JEI lists the alchemy recipes process by process", ctx -> {
                    List<dev.logos.alchemy.Process> processes = dev.logos.compat.jei.LogosJeiPlugin.alchemyRecipes().stream().map(holder -> holder.value().process()).toList();
                    if (!Comparators.isInOrder(processes, Comparator.naturalOrder())) throw new AssertionError("JEI lists the alchemy processes out of order: " + processes);
                })
                .step("JEI lists the redstone distillation for mercury, sulfur and redstone", ctx -> {
                    assertListed(dev.logos.LogosMod.MERCURY_BOTTLE.get(), false);
                    assertListed(dev.logos.LogosMod.SULFUR_POWDER.get(), false);
                    assertListed(Items.REDSTONE, true);
                    // It uses redstone up and never makes it: proves the lookups above filter by the item at all.
                    if (dev.logos.compat.jei.LogosJeiPlugin.alchemyRecipesWith(Items.REDSTONE, false).contains(MERCURY_FROM_REDSTONE)) throw new AssertionError(MERCURY_FROM_REDSTONE + " is listed as making redstone");
                })
                .step("show how mercury is distilled", ctx -> dev.logos.compat.jei.LogosJeiPlugin.showRecipesFor(dev.logos.LogosMod.MERCURY_BOTTLE.get()))
                .ticks(10)
                .screenshot("jei_mercury_bottle")
                .step("show what redstone is used for", ctx -> dev.logos.compat.jei.LogosJeiPlugin.showUsesFor(Items.REDSTONE))
                .ticks(10)
                .screenshot("jei_redstone_uses");
    }

    private static void assertListed(ItemLike item, boolean uses) {
        List<ResourceLocation> listed = dev.logos.compat.jei.LogosJeiPlugin.alchemyRecipesWith(item, uses);
        if (!listed.contains(MERCURY_FROM_REDSTONE)) {
            throw new AssertionError(MERCURY_FROM_REDSTONE + " is not among the alchemy recipes " + (uses ? "using " : "making ") + item.asItem() + ": " + listed);
        }
    }
}
