package dev.logos.lang;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

/** A keyword picked from another mod's list of words ({@link Rune#pick}), each word one to learn ({@link Unlocks#lock}). */
class RuneWordListTest {
    static final String RECITE = "test-recite";
    /** The other mod's words; a test adds one, as a mod's registry or config might. */
    static final List<String> SPELLS = new CopyOnWriteArrayList<>(List.of("ember", "frost-nova"));

    static {
        if (Runes.get(RECITE) == null) {
            Unlocks.lock("testlist:");
            Runes.external(RECITE, Category.EFFECT, Type.ACTION)
                    .pick("spell", new Rune.WordList() {
                        @Override
                        public List<String> words() {
                            return SPELLS;
                        }

                        @Override
                        public String key(String word) {
                            return "testlist:" + word;
                        }
                    }, null)
                    .kw("level", Type.NUM, "1")
                    // The level written asks for one more word: that spell at that level.
                    .unlocks(n -> {
                        Node level = n.kw.get("level");
                        return level != null && level.kind == Node.Kind.LIT && !n.defaulted.contains("level")
                                ? List.of("testlist:" + n.kw.get("spell").value + "@" + Math.round((Double) level.value)) : List.of();
                    })
                    .doc("测试用的、从另一个模组的词表里取词的符文。").exec((n, c) -> null);
        }
    }

    @Test
    void itTakesAWordItsListHolds() {
        Node call = Compiler.compile("(" + RECITE + " :spell ember)").body().getFirst();
        assertEquals("ember", call.kw.get("spell").value);
        LogosError unknown = assertThrows(LogosError.class, () -> Compiler.compile("(" + RECITE + " :spell gale)"));
        assertTrue(unknown.getMessage().contains("gale"), unknown.getMessage());
        LogosError missing = assertThrows(LogosError.class, () -> Compiler.compile("(" + RECITE + ")"));
        assertTrue(missing.getMessage().contains(":spell"), missing.getMessage());
        assertTrue(Runes.get(RECITE).signature().contains(":spell 词"), Runes.get(RECITE).signature());
    }

    @Test
    void itFollowsTheListAsItChanges() {
        if (!SPELLS.contains("thunder")) SPELLS.add("thunder");
        assertEquals("thunder", Compiler.compile("(" + RECITE + " :spell thunder)").body().getFirst().kw.get("spell").value);
    }

    @Test
    void eachWordAndWhatTheRuneAddsIsLearned() {
        Spell s = Compiler.compile("(" + RECITE + " :spell frost-nova :level 2)");
        Map<String, Integer> written = Unlocks.written(s);
        assertEquals(1, written.get("testlist:frost-nova"));
        assertEquals(1, written.get("testlist:frost-nova@2"));
        assertTrue(Unlocks.lockable("testlist:frost-nova") && Unlocks.lockable("testlist:anything@9"));
        assertFalse(Unlocks.all().contains("testlist:frost-nova"), "no book or command's all teaches another mod's words");
        List<String> beyond = Unlocks.beyond(s, null, k -> Unlocks.STARTING.contains(k) || k.equals(Unlocks.rune(RECITE)));
        assertEquals(List.of("testlist:frost-nova", "testlist:frost-nova@2"), beyond);
    }

    @Test
    void onlyAModsOwnPrefixesLock() {
        assertThrows(IllegalArgumentException.class, () -> Unlocks.lock("rune:"));
        assertThrows(IllegalArgumentException.class, () -> Unlocks.lock("Bad:"));
        assertThrows(IllegalArgumentException.class, () -> Unlocks.lock("nocolon"));
        assertFalse(Unlocks.lockable("shape:wall"));
    }
}
