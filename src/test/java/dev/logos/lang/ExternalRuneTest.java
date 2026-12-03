package dev.logos.lang;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Another mod's runes ({@link Runes#external}): written, checked, priced and drawn like Logos's own. */
class ExternalRuneTest {
    /** A learned effect with a power slot, priced at twice its power, refusing powers above 9. */
    static final String CHANT = "test-chant";
    /** A value anyone may write. */
    static final String TALLY = "test-tally";

    static {
        if (Runes.get(CHANT) == null) {
            Runes.external(CHANT, Category.EFFECT, Type.ACTION)
                    .eachOr("target", "caster").opt("power", Type.NUM, "3").doc("测试用的外部符文。")
                    .check(n -> {
                        Node power = n.arg(1);
                        if (power.kind == Node.Kind.LIT && (Double) power.value > 9) throw new LogosError("太强了", n.line, n.col);
                    })
                    .profile(n -> new Rune.Estimate(2 * (n.arg(1).kind == Node.Kind.LIT ? (Double) n.arg(1).value : 3), Intent.WARD, n.arg(0), 4, 10))
                    .element(n -> Element.FROST)
                    .exec((n, c) -> null);
        }
        if (Runes.get(TALLY) == null) Runes.external(TALLY, Category.VALUE, Type.NUM).unlearned().exec((n, c) -> 1.0);
    }

    @Test
    void itIsWrittenLikeAnyRune() {
        Rune r = Runes.get(CHANT);
        assertTrue(r.external);
        assertEquals(Category.EFFECT, r.category);
        Spell s = Compiler.compile("(spell :mana 30 (" + CHANT + " caster 4))");
        assertEquals(CHANT, s.body().getFirst().rune.name);
        // Its slots are typed like any other's.
        assertThrows(LogosError.class, () -> Compiler.compile("(" + CHANT + " caster aim)"));
    }

    @Test
    void itChecksItsOwnCalls() {
        LogosError e = assertThrows(LogosError.class, () -> Compiler.compile("(" + CHANT + " caster 12)"));
        assertEquals("太强了", e.getMessage());
        // A computed power is only known when cast.
        Compiler.compile("(" + CHANT + " caster (- 20 4))");
    }

    @Test
    void itReadsIntoTheProfileAndTheLook() {
        Spell s = Compiler.compile("(spell :mana 30 (" + CHANT + " caster 5))");
        assertEquals(10, s.profile().estimate(), 1e-9);
        assertEquals(Intent.WARD, s.profile().primary());
        assertEquals(java.util.Set.of(Reach.SELF), s.profile().primaryReach());
        assertEquals(4, s.profile().range(), 1e-9);
        assertEquals(10, s.profile().lasting(), 1e-9);
        assertEquals(Element.FROST, s.element());
        // Inside a form it counts towards the form's look as well.
        Spell form = Compiler.compile("(projectile (on-hit (" + CHANT + " target 2)))");
        assertEquals(Element.FROST, form.body().getFirst().element);
    }

    @Test
    void itIsLearnedUnlessItsModLetsAnyoneWriteIt() {
        assertTrue(Unlocks.lockable(Unlocks.rune(CHANT)));
        assertTrue(Unlocks.all().contains(Unlocks.rune(CHANT)));
        Spell chant = Compiler.compile("(" + CHANT + " caster)");
        assertEquals(List.of(Unlocks.rune(CHANT)), Unlocks.beyond(chant, null, Unlocks.STARTING::contains));

        assertFalse(Unlocks.lockable(Unlocks.rune(TALLY)));
        assertFalse(Unlocks.all().contains(Unlocks.rune(TALLY)));
        Spell tally = Compiler.compile("(damage caster (" + TALLY + "))");
        assertTrue(Unlocks.beyond(tally, null, k -> Unlocks.STARTING.contains(k) || !Unlocks.lockable(k)).isEmpty());
    }

    @Test
    void registeringIsCheckedUpFront() {
        assertThrows(IllegalArgumentException.class, () -> Runes.external("damage", Category.EFFECT, Type.ACTION), "a rune's name is taken");
        assertThrows(IllegalArgumentException.class, () -> Runes.external("Bad Name", Category.EFFECT, Type.ACTION));
        assertThrows(IllegalArgumentException.class, () -> Runes.external("test-form", Category.FORM, Type.ACTION), "forms are hosted");
        assertThrows(IllegalArgumentException.class, () -> Runes.external("test-start", Category.INVOCATION, Type.ACTION));
        assertNull(Runes.get("test-form"));
        assertNull(Runes.get("test-start"));
    }
}
