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
 * The frost vein (VEIN_VFX.md) through the whole {@link VeinTour}, and then more of the passing look: the slash
 * shattering on the wall, the rime it leaves once its head has stopped, the rime melting, the slash climbing a wall, a
 * ring of slashes from above, and a slash by night.
 */
@LDLRegisterClient(name = "logos_frost_vein", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FrostVeinScenario extends VeinTour {
    @Override
    protected Element element() { return Element.FROST; }

    private static void cast(ServerPlayer player, String shape) {
        PlayerMagic magic = PlayerMagic.of(player);
        magic.baseMaxMana = magic.mana = 100000;
        String source = "(vein " + shape + " (on-hit (damage target 2 frost)))";
        if (Casting.cast(player, Casting.compile(source), null, null) == null)
            throw new IllegalStateException("real test spell was refused: " + source);
    }

    private static boolean gone() {
        return VeinVisuals.all().isEmpty();
    }

    private static boolean stopped() {
        return !VeinVisuals.all().isEmpty() && VeinVisuals.all().stream().allMatch(LiveVein::ended);
    }

    private static boolean ago(int ticks) {
        return VeinVisuals.all().stream().anyMatch(v -> v.sinceEnd() >= ticks);
    }

    private static ScenarioBuilder atStart(ScenarioBuilder s) {
        return s.teleportPlayer(.5, 101, .5, 0, 25).ticks(2);
    }

    @Override
    protected void extra(ScenarioBuilder s) {
        // The slash shattering on the wall.
        atStart(s).server("a passing vein to shatter", sc -> cast(sc.player(), ":range 20"))
                .teleportPlayer(6, 104, 8, 50, 18)
                .waitUntil("it shattered", ctx -> stopped()).ticks(2);
        shot(s, "frost_vein_pass_shatter");
        s.waitUntil("the shatter went", ctx -> gone());

        // The rime a passing slash leaves, and the rime melting.
        atStart(s).server("a passing vein to leave rime", sc -> cast(sc.player(), ":range 10"))
                .teleportPlayer(8, 104, 2, 62, 18)
                .waitUntil("its head stopped", ctx -> stopped()).ticks(8);
        shot(s, "frost_vein_pass_rime");
        s.waitUntil("its rime melts", ctx -> ago(40));
        shot(s, "frost_vein_pass_melt");
        s.waitUntil("the rime melted", ctx -> gone());

        // Climbing the wall, passing.
        atStart(s).server("a passing climb", sc -> cast(sc.player(), ":climb :range 22"))
                .teleportPlayer(7, 105, 9, 55, 15)
                .waitUntil("it climbs the wall's face", ctx -> VeinVisuals.all().stream().anyMatch(v -> !v.ended()
                        && v.face() == Direction.NORTH && v.pos().y > 103));
        shot(s, "frost_vein_pass_climb");
        s.waitUntil("the climb went", ctx -> gone());

        // A passing ring, from above.
        atStart(s).server("a passing ring", sc -> cast(sc.player(), ":motion ring :range 5"))
                .teleportPlayer(.5, 110, -7, 0, 52).ticks(5);
        shot(s, "frost_vein_pass_ring");
        s.waitUntil("the ring went", ctx -> gone());

        // By night.
        s.runCommand("time set midnight");
        atStart(s).server("a passing vein by night", sc -> cast(sc.player(), ":range 12"))
                .teleportPlayer(8, 104, 2, 62, 18)
                .waitUntil("its head is half way", ctx -> VeinVisuals.all().stream().anyMatch(v -> v.pos().z > 5));
        shot(s, "frost_vein_pass_night");
        s.waitUntil("it went by night", ctx -> gone()).runCommand("time set noon");
    }
}
