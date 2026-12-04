package dev.logos.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.client.LiveVein;
import dev.logos.client.VeinVisuals;
import dev.logos.lang.Element;
import dev.logos.runtime.Casting;
import dev.logos.runtime.PlayerMagic;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;

/**
 * The life vein (VEIN_VFX.md) through the whole {@link VeinTour}, its veins healing. The tour shows the passing look
 * only twice, so it adds its own passing steps: what the wave leaves blooming behind it, a ring of waves from above, a
 * wave climbing the wall, and one by night.
 */
@LDLRegisterClient(name = "logos_life_vein", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class LifeVeinScenario extends VeinTour {
    @Override
    protected Element element() { return Element.LIFE; }

    /** Life does no damage (outside addons): its veins heal, which is what makes them life's. */
    @Override
    protected String onHit() { return "(heal target 2)"; }

    private static void cast(ServerPlayer player, String shape) {
        PlayerMagic magic = PlayerMagic.of(player);
        magic.baseMaxMana = magic.mana = 100000;
        String source = "(vein " + shape + " (on-hit (heal target 2)))";
        if (Casting.cast(player, Casting.compile(source), null, null) == null)
            throw new IllegalStateException("real test spell was refused: " + source);
    }

    private static boolean gone() {
        return VeinVisuals.all().isEmpty();
    }

    private static boolean stopped() {
        return !VeinVisuals.all().isEmpty() && VeinVisuals.all().stream().allMatch(LiveVein::ended);
    }

    /** The caster at the start of the line, looking down it (south, toward the wall at z 14). */
    private static ScenarioBuilder atStart(ScenarioBuilder s) {
        return s.teleportPlayer(.5, 101, .5, 0, 25).ticks(2);
    }

    @Override
    protected void extra(ScenarioBuilder s) {
        // What the wave leaves behind once it has run out, from the side and low over the ground.
        atStart(s).server("a passing vein that runs out", sc -> cast(sc.player(), ":range 10"))
                .teleportPlayer(8, 104, 2, 62, 18)
                .waitUntil("it ran out", ctx -> stopped()).ticks(6);
        shot(s, "life_vein_pass_bloom");
        s.teleportPlayer(2.6, 101.4, 12.2, 155, 12).ticks(2);
        shot(s, "life_vein_pass_close");
        s.waitUntil("its bloom settled", ctx -> gone());

        // A ring of waves, from above.
        atStart(s).server("a passing ring", sc -> cast(sc.player(), ":motion ring :range 6"))
                .teleportPlayer(.5, 110, -7, 0, 52)
                .waitUntil("it spread", ctx -> VeinVisuals.all().stream().anyMatch(v -> Math.hypot(v.pos().x - .5, v.pos().z - .5) > 3.2));
        shot(s, "life_vein_pass_ring");
        s.waitUntil("the ring settled", ctx -> gone());

        // Climbing the wall.
        atStart(s).server("a passing climb", sc -> cast(sc.player(), ":climb :range 22"))
                .teleportPlayer(7, 105, 9, 55, 15)
                .waitUntil("it climbs the wall's face", ctx -> VeinVisuals.all().stream().anyMatch(v -> !v.ended()
                        && v.face() == Direction.NORTH && v.pos().y > 103.6));
        shot(s, "life_vein_pass_climb");
        s.waitUntil("the climb settled", ctx -> gone());

        // By night.
        s.runCommand("time set midnight");
        atStart(s).server("a passing vein by night", sc -> cast(sc.player(), ":range 12"))
                .teleportPlayer(8, 104, 2, 62, 18)
                .waitUntil("its head is half way", ctx -> VeinVisuals.all().stream().anyMatch(v -> v.pos().z > 6.5));
        shot(s, "life_vein_pass_night");
        s.waitUntil("it settled by night", ctx -> gone()).runCommand("time set noon");
    }
}
