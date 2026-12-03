package dev.logos.client.uitest;

import java.util.List;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.client.ChargeVisuals;
import dev.logos.client.ClientCharges;
import dev.logos.client.LiveCharge;
import dev.logos.client.LogosFx;
import dev.logos.lang.Element;
import dev.logos.lang.Shade;
import dev.logos.net.FxPayload;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Arcane in another mod's shades ({@link Shade}): three husks side by side charge the same arcane spell, the left one
 * in arcane's own colours, the middle one in a gold shade and the right one in a red one. Every tier from the front,
 * gathering late, held and let go, the colossal one again by night; then the small circles an uncharged cast leaves at
 * the feet, in the same three.
 */
@LDLRegisterClient(name = "logos_arcane_charge_shades", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ArcaneChargeShadesScenario extends ChargeTour {
    static final String GOLD = "uitest:gold", RED = "uitest:red";
    private static final String[] TIER = {"ordinary", "elaborate", "grand", "colossal"};
    /** Left to right as the camera sees them: plain, gold, red. */
    private static final Husk[] HUSKS = new Husk[3];

    static {
        if (Shade.get(GOLD) == null) Shade.register(GOLD, Element.ARCANE, 0xFFF4D0, 0xFFC234, 0xB07A10);
        if (Shade.get(RED) == null) Shade.register(RED, Element.ARCANE, 0xFFD0D4, 0xE0243C, 0x7A0A1E);
    }

    @Override
    protected Element element() { return Element.ARCANE; }

    @Override
    public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE).runCommand("time set noon").runCommand("weather clear").runCommand("difficulty normal")
                .clearArea(new BlockPos(0, 110, 0), 18)
                .fill(new BlockPos(-16, 100, -4), new BlockPos(16, 100, 18), Blocks.SMOOTH_STONE.defaultBlockState())
                .teleportPlayer(.5, 101, .5, 0, 8)
                .server("three husks to cast", sc -> {
                    // Facing the camera (north) from ten blocks off; the camera looks south, so +x is on its left.
                    for (int i = 0; i < 3; i++) {
                        Husk husk = EntityType.HUSK.create(sc.player().level(), EntitySpawnReason.COMMAND);
                        husk.snapTo(6.5 - 6 * i, 101, 10.5, 180, 0);
                        husk.setNoAi(true);
                        husk.setYBodyRot(180);
                        husk.setYHeadRot(180);
                        husk.setInvulnerable(true);
                        husk.setPersistenceRequired();
                        sc.player().level().addFreshEntity(husk);
                        HUSKS[i] = husk;
                    }
                })
                .step("look at them, no HUD", ctx -> {
                    Minecraft.getInstance().options.hideGui = true;
                    camera(CameraType.FIRST_PERSON);
                    var p = Minecraft.getInstance().player;
                    p.setYRot(0);
                    p.setXRot(8);
                })
                .ticks(10);
        for (int tier = 0; tier < 4; tier++) trio(s, tier, "day");
        s.runCommand("time set midnight").ticks(5);
        trio(s, 3, "night");
        s.runCommand("time set noon").ticks(5);

        // An uncharged cast's circle at the feet, nearer the camera: plain, gold and red, left to right.
        s.step("three cast circles", ctx -> {
            int[] keys = {Shade.NONE, Shade.key(GOLD), Shade.key(RED)};
            for (int i = 0; i < 3; i++) {
                LogosFx.handle(new FxPayload((byte) FxPayload.Kind.CAST.ordinal(), (byte) Element.ARCANE.ordinal(), (byte) 0,
                        3.5f - 3 * i, 101.1f, 5.5f, 0, 0, 0, 1, 0, keys[i], 0, -1));
            }
        }).ticks(4).screenshot("arcane_shades_cast_circles");
        s.server("send the husks away", sc -> {
            for (Husk husk : HUSKS) if (husk != null) husk.discard();
        });
        s.teardown("restore", ctx -> {
            ClientCharges.freeze(false);
            ChargePreview.abandon();
            Minecraft.getInstance().options.hideGui = false;
            camera(CameraType.FIRST_PERSON);
        });
    }

    /** The three husks charge {@code tier} at once, held and let go, with a screenshot at each stage. */
    private static void trio(ScenarioBuilder s, int tier, String view) {
        String name = "arcane_shades_" + TIER[tier] + "_" + view;
        int charge = CHARGE[tier];
        s.step("charge " + name, ctx -> ChargePreview.release(List.of(new ChargePreview.Caster(HUSKS[0].getId(), Shade.NONE),
                new ChargePreview.Caster(HUSKS[1].getId(), Shade.key(GOLD)), new ChargePreview.Caster(HUSKS[2].getId(), Shade.key(RED))),
                Element.ARCANE, tier, charge, HOLD));
        at(s, charge / 2).check("each husk charges in its own shade", ctx -> shade(0) == null
                && shade(1) == Shade.get(GOLD) && shade(2) == Shade.get(RED));
        shot(at(s, charge * 9 / 10), name + "_late");
        shot(at(s, charge + HOLD / 2), name + "_held");
        // Let go at charge + HOLD + 1.
        shot(at(s, charge + HOLD + 3), name + "_release");
        at(s, charge + HOLD + 50).check("the " + name + " charges are over", ctx -> !ChargePreview.busy());
    }

    private static Shade shade(int husk) {
        LiveCharge c = ChargeVisuals.of(HUSKS[husk].getId());
        if (c == null) throw new IllegalStateException("husk " + husk + " is not charging");
        return c.shade();
    }
}
