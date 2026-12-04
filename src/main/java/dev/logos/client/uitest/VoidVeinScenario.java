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
 * The void vein (VEIN_VFX.md) through the whole {@link VeinTour}, and then more of its passing look (the eye of the
 * void and the rift it tears): coming toward the camera low over the ground, just after it ran out as the rift zips
 * shut, climbing the wall, and by night.
 */
@LDLRegisterClient(name = "logos_void_vein", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class VoidVeinScenario extends VeinTour {
    @Override
    protected Element element() { return Element.VOID; }

    @Override
    protected void extra(ScenarioBuilder s) {
        // Coming toward the camera, low over the ground.
        cast(s, ":range 12").teleportPlayer(2.6, 101.4, 12.2, 155, 12)
                .waitUntil("its head is past half way", ctx -> any(v -> v.pos().z > 6.5));
        shot(s, "void_vein_pass_toward");
        s.waitUntil("its rift sealed", ctx -> VeinVisuals.all().isEmpty());

        // Just after it ran out: the rift zipping shut, oldest first.
        cast(s, ":range 12").teleportPlayer(8, 104, 2, 62, 18)
                .waitUntil("it ran out a moment ago", ctx -> any(v -> v.sinceEnd() >= 11));
        shot(s, "void_vein_pass_seal");
        s.waitUntil("its scar faded", ctx -> VeinVisuals.all().isEmpty());

        // Climbing the wall: the eye and the rift keep to its face.
        cast(s, ":climb :range 22").teleportPlayer(7, 105, 9, 55, 15)
                .waitUntil("it climbs the wall's face", ctx -> any(v -> !v.ended() && v.face() == Direction.NORTH && v.pos().y > 103));
        shot(s, "void_vein_pass_climb");
        s.waitUntil("the climb sealed", ctx -> VeinVisuals.all().isEmpty());

        // By night.
        s.runCommand("time set midnight");
        cast(s, ":range 12").teleportPlayer(8, 104, 2, 62, 18)
                .waitUntil("its head is half way by night", ctx -> any(v -> v.pos().z > 5));
        shot(s, "void_vein_pass_night");
        s.waitUntil("it sealed by night", ctx -> VeinVisuals.all().isEmpty()).runCommand("time set noon");
    }

    /** From the start of the line, looking down it: a passing void vein of {@code args}. */
    private static ScenarioBuilder cast(ScenarioBuilder s, String args) {
        return s.teleportPlayer(.5, 101, .5, 0, 25).ticks(2).server("a passing vein " + args, sc -> {
            ServerPlayer player = sc.player();
            PlayerMagic magic = PlayerMagic.of(player);
            magic.baseMaxMana = magic.mana = 100000;
            String source = "(vein " + args + " (on-hit (damage target 2 void)))";
            if (Casting.cast(player, Casting.compile(source), null, null) == null)
                throw new IllegalStateException("real test spell was refused: " + source);
        });
    }

    private static boolean any(Predicate<LiveVein> test) {
        return VeinVisuals.all().stream().anyMatch(test);
    }
}
