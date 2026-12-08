package dev.logos.client.uitest;

import java.util.List;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.LogosConfig;
import dev.logos.client.ClientHooks;
import dev.logos.graph.EnumValues;
import dev.logos.graph.Sealed;
import dev.logos.item.SpellPages;
import dev.logos.runtime.DisabledRunes;
import dev.logos.runtime.RuneKnowledge;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * What the server disabled, as the editor shows it: struck out by its true name on the canvas, in the rune library and
 * the catalogue (a disabled dimension stays listed), and the status line saying why the page cannot be written.
 * Run: {@code gradlew runClient -PldTest=logos_disabled_runes -PldTestHeadless}.
 */
@LDLRegisterClient(name = "logos_disabled_runes", group = "logos", registry = UIScenario.REGISTRY, environment = RegistrationEnvironment.DEV_ONLY)
public class DisabledRunesScenario implements UIScenario {
    private static final String SPELL = "(spell :name \"Forbidden\" :mana 400 (time-skip 5) (blink (in-dimension @the_end)))";

    @Override
    public void configure(ScenarioOptions o) {
        o.tags("logos").guiScale(2);
    }

    private static UIElement element(TestContext ctx, String id) {
        return ctx.ui().select("#" + id, UIElement.class).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static void category(TestContext ctx, EnumValues.Kind kind) {
        ((Selector<EnumValues.Kind>) ctx.ui().select("#enum_category", Selector.class).findFirst().orElseThrow()).setSelected(kind, true);
        ctx.ui().select("#enum_search", TextField.class).findFirst().orElseThrow().setValue("", true);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.server("disable time-skip, void and the end", sc -> {
                    LogosConfig.DISABLED_RUNES.set(List.of("time-skip", "element:void"));
                    LogosConfig.DISABLED_DIMENSIONS.set(List.of("the_end"));
                    DisabledRunes.apply(sc.player().level().getServer());
                })
                .waitUntil("the client heard the list", ctx -> {
                    var p = Minecraft.getInstance().player;
                    return p != null && RuneKnowledge.of(p).disabled().contains("dimension:minecraft:the_end");
                })
                .step("the client reads it", ctx -> {
                    ctx.check("time-skip disabled", Sealed.disabled.test("rune:time-skip"));
                    ctx.check("the end disabled", Sealed.dimension("minecraft:the_end"));
                    ctx.check("damage allowed", !Sealed.disabled.test("rune:damage"));
                })
                .step("open the editor", ctx -> ClientHooks.openTableEditor(BlockPos.ZERO, SpellPages.fitting(SPELL)))
                .awaitModularUI().ticks(12)
                .screenshot("disabled_canvas")
                .click("#tab_library").ticks(4)
                .step("search the library", ctx -> ctx.ui().select("#spell_library_search", TextField.class).findFirst().orElseThrow()
                        .setValue("time", true))
                .ticks(4).screenshot("disabled_library")
                .click("#tab_enums").ticks(6)
                .step("dimensions", ctx -> category(ctx, EnumValues.Kind.DIMENSION)).ticks(4)
                .step("the end is listed but not handed out", ctx -> {
                    ctx.check("the end's card is listed", ctx.ui().select("#enum_minecraft_the_end", UIElement.class).findFirst().isPresent());
                })
                .screenshot("disabled_dimensions")
                .step("elements", ctx -> category(ctx, EnumValues.Kind.ELEMENT)).ticks(4).screenshot("disabled_elements")
                .closeScreen()
                .server("lift the list", sc -> {
                    LogosConfig.DISABLED_RUNES.set(List.of());
                    LogosConfig.DISABLED_DIMENSIONS.set(List.of());
                    DisabledRunes.clear();
                    DisabledRunes.apply(sc.player().level().getServer());
                })
                .waitUntil("the client heard it lifted", ctx -> {
                    var p = Minecraft.getInstance().player;
                    return p != null && RuneKnowledge.of(p).disabled().isEmpty();
                });
    }
}
