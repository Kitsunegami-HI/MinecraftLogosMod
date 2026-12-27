package dev.logos.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import dev.logos.lang.Element;
import dev.logos.lang.Shade;
import dev.logos.runtime.Vfx;
import net.minecraft.world.phys.Vec3;

class SpellLightTest {
    @Test
    void aFanMatchesTheInterpreterIncludingCircleSeamAndPartialPayment() {
        double spread = Math.toRadians(120);
        assertEquals(0, SpellFan.offset(0, 1, spread));
        assertEquals(-spread/2, SpellFan.offset(0, 5, spread), 1e-7);
        // If only two of five were paid, the second still points to -30 degrees.
        assertEquals(-spread/4, SpellFan.offset(1, 5, spread), 1e-7);
        assertEquals(spread/2, SpellFan.offset(4, 5, spread), 1e-7);
        for (int i = 0; i < 16; i++) {
            assertEquals(i*Math.PI/8, SpellFan.offset(i, 16, 2*Math.PI), 1e-7);
            assertEquals(0., SpellFan.offset(i, 16, 0), 1e-7);
        }
    }

    @Test
    void aSplitInheritsTheInnerFormsElementThroughADelay() {
        for (Element e : Element.values()) {
            String effect = e == Element.LIFE ? "(heal target 1)" :
                    "(damage target 1 " + e.name().toLowerCase(java.util.Locale.ROOT) + ")";
            var fan = dev.logos.lang.Compiler.compile("(split 5 (delay 0.25 (projectile (on-hit " + effect + "))))");
            assertEquals(e, fan.body().getFirst().element);
        }
    }

    @Test
    void shadeBelongsToItsOwnElement() {
        Shade shade = new Shade("test:brass", Element.ARCANE, 0xffeecc, 0xe29425, 0x452010);
        var brass = SpellInk.Dye.of(Element.ARCANE, shade);
        assertEquals(shade.light(), brass.hot());
        assertEquals(shade.main(), brass.main());
        assertEquals(shade.deep(), brass.shade());
        assertEquals(SpellInk.Dye.of(Element.FIRE), SpellInk.Dye.of(Element.FIRE, shade));
        assertEquals(SpellInk.Dye.of(Element.LIFE), SpellInk.Dye.of(Element.LIFE, null));
    }

    @Test
    void linksFadeFirstAndAllWakesExpireWithinTheRayCap() {
        for (Element element : Element.values()) {
            int link = duration(element, Vfx.RayEnd.LINK, false);
            int ray = duration(element, Vfx.RayEnd.BLOCK, false);
            int wake = duration(element, Vfx.RayEnd.OPEN, true);
            assertTrue(link > 0 && link < ray);
            assertTrue(ray >= 100 && ray < 140);
            assertTrue(wake >= 100 && wake < 140);
            assertEquals(ray, duration(element, Vfx.RayEnd.CREATURE, false));
            assertEquals(ray, duration(element, Vfx.RayEnd.OPEN, false));
        }
    }

    private static int duration(Element element, Vfx.RayEnd how, boolean wake) {
        var stream = new SpellStream(element, wake);
        stream.start(null, Vec3.ZERO, new Vec3(0, 1, 0), how);
        int ticks = 1;
        while (ticks <= 200 && stream.tick(null)) ticks++;
        return ticks;
    }
}
