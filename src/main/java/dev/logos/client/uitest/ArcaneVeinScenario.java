package dev.logos.client.uitest;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.client.VeinVisuals;
import dev.logos.lang.Element;
import dev.logos.runtime.Casting;
import dev.logos.runtime.PlayerMagic;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;

/**
 * The arcane vein (VEIN_VFX.md) through the whole {@link VeinTour}, and then more of its passing look, which the tour
 * shows only twice: the band of runes it leaves just after the head ran out, seen from above; a passing vein as the
 * caster sees it, from behind; one climbing the wall; a passing ring from above; and a passing vein by night. Between
 * them, a lingering vein just after it stopped on the wall, which the tour leaves out.
 */
@LDLRegisterClient(name = "logos_arcane_vein", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ArcaneVeinScenario extends VeinTour {
    @Override
    protected Element element() { return Element.ARCANE; }

    private static void cast(ServerPlayer player, String source) {
        PlayerMagic magic = PlayerMagic.of(player);
        magic.baseMaxMana = magic.mana = 100000;
        if (Casting.cast(player, Casting.compile(source), null, null) == null)
            throw new IllegalStateException("real test spell was refused: " + source);
    }

    private String vein(String shape) {
        return "(vein " + shape + " (on-hit " + onHit() + "))";
    }

    private static boolean gone() {
        return VeinVisuals.all().isEmpty();
    }

    @Override
    protected void extra(ScenarioBuilder s) {
        // What it leaves just after its head ran out, from above and behind.
        s.teleportPlayer(.5, 101, .5, 0, 25).ticks(2)
                .server("a passing vein to look back on", sc -> cast(sc.player(), vein(":range 9")))
                .teleportPlayer(3, 104.5, -1.5, 21, 27)
                .waitUntil("its head ran out", ctx -> VeinVisuals.all().stream().anyMatch(v -> v.sinceEnd() >= 2));
        shot(s, "arcane_vein_pass_trail");
        s.waitUntil("the trail faded", ctx -> gone());

        // As the caster sees it, from behind.
        s.teleportPlayer(.5, 101, .5, 0, 25).ticks(2)
                .server("a passing vein seen from behind", sc -> cast(sc.player(), vein(":range 12")))
                .teleportPlayer(.5, 101, -2.5, 0, 14)
                .waitUntil("its head is past half way", ctx -> VeinVisuals.all().stream().anyMatch(v -> v.pos().z > 7));
        shot(s, "arcane_vein_pass_behind");
        s.waitUntil("it faded behind", ctx -> gone());

        // Climbing the wall.
        s.teleportPlayer(.5, 101, .5, 0, 25).ticks(2)
                .server("a passing climb", sc -> cast(sc.player(), vein(":climb :range 22")))
                .teleportPlayer(7, 105, 9, 55, 15)
                .waitUntil("it climbs the wall's face", ctx -> VeinVisuals.all().stream().anyMatch(v -> !v.ended()
                        && v.face() == Direction.NORTH && v.pos().y > 103));
        shot(s, "arcane_vein_pass_climb");
        s.waitUntil("the passing climb faded", ctx -> gone());

        // A passing ring, from above.
        s.teleportPlayer(.5, 101, .5, 0, 25).ticks(2)
                .server("a passing ring", sc -> cast(sc.player(), vein(":motion ring :range 6")))
                .teleportPlayer(.5, 110, -7, 0, 52)
                .waitUntil("it spread", ctx -> VeinVisuals.all().stream().anyMatch(v -> {
                    double dx = v.pos().x - .5, dz = v.pos().z - .5;
                    return dx * dx + dz * dz > 9;
                }));
        shot(s, "arcane_vein_pass_ring");
        s.waitUntil("the passing ring faded", ctx -> gone());

        // Lingering into the wall, just after it stopped on it.
        s.teleportPlayer(.5, 101, .5, 0, 25).ticks(2)
                .server("a lingering vein into the wall", sc -> cast(sc.player(), vein(":linger 2 :range 20")))
                .teleportPlayer(6, 104, 8, 50, 18)
                .waitUntil("it stopped on the wall", ctx -> VeinVisuals.all().stream().anyMatch(v -> v.struck() && v.sinceEnd() >= 3));
        shot(s, "arcane_vein_linger_wall");
        s.waitUntil("it faded at the wall", ctx -> gone());

        // Passing by night.
        s.runCommand("time set midnight").teleportPlayer(.5, 101, .5, 0, 25).ticks(2)
                .server("a passing vein by night", sc -> cast(sc.player(), vein(":range 12")))
                .teleportPlayer(8, 104, 2, 62, 18)
                .waitUntil("its head is half way", ctx -> VeinVisuals.all().stream().anyMatch(v -> v.pos().z > 5));
        shot(s, "arcane_vein_pass_night");
        s.waitUntil("it faded by night", ctx -> gone()).runCommand("time set noon");
    }
}
