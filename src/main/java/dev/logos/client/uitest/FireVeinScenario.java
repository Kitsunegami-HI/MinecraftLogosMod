package dev.logos.client.uitest;

import java.util.function.Predicate;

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
 * The fire vein (VEIN_VFX.md) through the whole {@link VeinTour}, and then more of its passing look (the flaming
 * blade): as the caster sees it, just after it ran out, bursting on the wall, climbing the wall, as a ring, by night.
 */
@LDLRegisterClient(name = "logos_fire_vein", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class FireVeinScenario extends VeinTour {
    @Override
    protected Element element() { return Element.FIRE; }

    @Override
    protected void extra(ScenarioBuilder s) {
        // As the caster sees it, from behind.
        cast(s, ":range 12").teleportPlayer(.5, 101, -2.5, 0, 14)
                .waitUntil("its head is past half way", ctx -> any(v -> v.pos().z > 7));
        shot(s, "fire_vein_pass_behind");
        // Just after it ran out: the scorch cooling.
        s.teleportPlayer(8, 104, 2, 62, 18).waitUntil("it ran out a moment ago", ctx -> any(v -> v.sinceEnd() >= 8));
        shot(s, "fire_vein_pass_after");
        s.waitUntil("its scorch cooled", ctx -> VeinVisuals.all().isEmpty());

        // Bursting on the wall.
        cast(s, ":range 20").teleportPlayer(6, 104, 8, 50, 18)
                .waitUntil("it burst on the wall", ctx -> any(v -> v.struck() && v.sinceEnd() >= 2));
        shot(s, "fire_vein_pass_struck");
        s.waitUntil("its burst played out", ctx -> VeinVisuals.all().isEmpty());

        // Climbing the wall.
        cast(s, ":climb :range 22").teleportPlayer(7, 105, 9, 55, 15)
                .waitUntil("it climbs the wall's face", ctx -> any(v -> !v.ended() && v.face() == Direction.NORTH && v.pos().y > 103));
        shot(s, "fire_vein_pass_climb");
        s.waitUntil("the climb cooled", ctx -> VeinVisuals.all().isEmpty());

        // A ring, from above.
        cast(s, ":motion ring :range 5").teleportPlayer(.5, 108, -5, 0, 50)
                .waitUntil("it spread half way", ctx -> any(v -> Math.hypot(v.pos().x - .5, v.pos().z - .5) > 2.5));
        shot(s, "fire_vein_pass_ring");
        s.waitUntil("the ring cooled", ctx -> VeinVisuals.all().isEmpty());

        // By night.
        s.runCommand("time set midnight");
        cast(s, ":range 12").teleportPlayer(8, 104, 2, 62, 18)
                .waitUntil("its head is half way by night", ctx -> any(v -> v.pos().z > 5));
        shot(s, "fire_vein_pass_night");
        s.waitUntil("it cooled by night", ctx -> VeinVisuals.all().isEmpty()).runCommand("time set noon");
    }

    /** From the start of the line, looking down it: a passing fire vein of {@code args}. */
    private static ScenarioBuilder cast(ScenarioBuilder s, String args) {
        return s.teleportPlayer(.5, 101, .5, 0, 25).ticks(2).server("a passing vein " + args, sc -> {
            ServerPlayer player = sc.player();
            PlayerMagic magic = PlayerMagic.of(player);
            magic.baseMaxMana = magic.mana = 100000;
            String source = "(vein " + args + " (on-hit (damage target 2 fire)))";
            if (Casting.cast(player, Casting.compile(source), null, null) == null)
                throw new IllegalStateException("real test spell was refused: " + source);
        });
    }

    private static boolean any(Predicate<LiveVein> test) {
        return VeinVisuals.all().stream().anyMatch(test);
    }
}
