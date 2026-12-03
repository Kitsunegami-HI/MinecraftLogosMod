package dev.logos.lang;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** Another mod's colours for an element ({@link Shade}), named by its runes ({@link Rune#shade}) and worked out with a spell's look. */
class ShadeTest {
    static final String GOLD = "test:gold", RED = "test:red", LOST = "test:lost";
    /** Counts as arcane, drawn gold (a holy school). */
    static final String HALLOW = "test-hallow";
    /** Counts as arcane, drawn red (a blood school). */
    static final String BLEED = "test-bleed";
    /** Names a shade no mod registered. */
    static final String STRAY = "test-stray";
    /** Every arcane hit of a spell that also writes one of these. */
    static final String ARCANE_HIT = "(damage (enemies :radius 4) minor arcane)";

    static {
        if (Shade.get(GOLD) == null) Shade.register(GOLD, Element.ARCANE, 0xFFF4D0, 0xFFC234, 0xB07A10);
        if (Shade.get(RED) == null) Shade.register(RED, Element.ARCANE, 0xFFD0D4, 0xE0243C, 0x7A0A1E);
        if (Runes.get(HALLOW) == null) shaded(HALLOW, GOLD);
        if (Runes.get(BLEED) == null) shaded(BLEED, RED);
        if (Runes.get(STRAY) == null) shaded(STRAY, LOST);
    }

    private static void shaded(String rune, String shade) {
        Runes.external(rune, Category.EFFECT, Type.ACTION).unlearned().element(n -> Element.ARCANE).shade(n -> shade).exec((n, c) -> null);
    }

    private static Spell compile(String body) {
        return Compiler.compile("(spell :mana 30 " + body + ")");
    }

    @Test
    void aSpellTakesTheShadeItsCallsName() {
        Spell s = compile("(" + HALLOW + ")");
        assertEquals(Element.ARCANE, s.element());
        assertEquals(GOLD, s.shade());
        assertNull(compile(ARCANE_HIT).shade(), "a spell naming no shade is drawn in its element's own colours");
    }

    @Test
    void theShadeMostOfItsCallsNameWins() {
        // Calls of the element naming no shade do not count against it.
        Spell mixed = compile("(" + HALLOW + ") " + ARCANE_HIT + " " + ARCANE_HIT);
        assertEquals(Element.ARCANE, mixed.element());
        assertEquals(GOLD, mixed.shade());
        assertEquals(GOLD, compile("(" + BLEED + ") (" + HALLOW + ") (" + HALLOW + ")").shade());
        assertEquals(RED, compile("(" + BLEED + ") (" + HALLOW + ") " + ARCANE_HIT).shade(), "a tie goes to the one met first");
        // Only the calls of the winning element name its shade.
        Spell fire = compile("(" + HALLOW + ") (damage (enemies :radius 4) minor fire) (ignite (enemies :radius 4) 3)");
        assertEquals(Element.FIRE, fire.element());
        assertNull(fire.shade());
        // Inside a form the calls still name the whole spell's shade; the form keeps its element.
        Spell form = compile("(projectile (on-hit (" + HALLOW + ")))");
        assertEquals(GOLD, form.shade());
        assertEquals(Element.ARCANE, form.body().getFirst().element);
    }

    @Test
    void anUnregisteredShadeIsKeptAndDrawnAsTheElement() {
        Spell s = compile("(" + STRAY + ")");
        assertEquals(Element.ARCANE, s.element());
        assertEquals(LOST, s.shade());
        assertNull(Shade.get(LOST));
        assertNull(Shade.of(Shade.key(LOST), Element.ARCANE), "clients draw a shade they do not know in the element's own colours");
    }

    @Test
    void shadesTravelByKey() {
        Shade gold = Shade.get(GOLD);
        assertEquals(0xFFC234, gold.main());
        assertSame(gold, Shade.of(Shade.key(GOLD), Element.ARCANE));
        assertNull(Shade.of(Shade.key(GOLD), Element.FIRE), "a shade of arcane is not one of fire");
        assertEquals(Shade.NONE, Shade.key(null));
        assertNull(Shade.of(Shade.NONE, Element.ARCANE));
        assertNotEquals(Shade.key(GOLD), Shade.key(RED));
    }

    @Test
    void registeringIsCheckedUpFront() {
        assertThrows(IllegalArgumentException.class, () -> Shade.register(GOLD, Element.ARCANE, 0, 0, 0), "an id is taken");
        assertThrows(IllegalArgumentException.class, () -> Shade.register("gold", Element.ARCANE, 0, 0, 0), "ids are namespaced");
        assertThrows(IllegalArgumentException.class, () -> Shade.register("Test:Gold", Element.ARCANE, 0, 0, 0));
    }
}
