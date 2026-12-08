package dev.logos;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.electronwill.nightconfig.core.CommentedConfig;

/**
 * The disabled runes and dimensions are checked only for being strings: NeoForge corrects a list by dropping what its
 * check refuses, and writes the file back. Checked any harder, an entry for a mod not installed would be dropped for
 * good, and the rule with it. A value that is no list at all becomes the default, an empty one.
 */
class LogosConfigCorrectTest {
    @Test
    void disabledListsKeepUnknownEntries() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set(List.of("unlocks", "disabledRunes"), new ArrayList<>(List.of("nomod:x", "time-skip", 3)));
        config.set(List.of("limits", "disabledDimensions"), new ArrayList<>(List.of("othermod:far_realm", "the_end")));
        LogosConfig.SPEC.correct(config);
        assertEquals(List.of("nomod:x", "time-skip"), config.get(List.of("unlocks", "disabledRunes")));
        assertEquals(List.of("othermod:far_realm", "the_end"), config.get(List.of("limits", "disabledDimensions")));
    }

    @Test
    void aStringInsteadOfAListBecomesEmpty() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set(List.of("unlocks", "disabledRunes"), "time-skip");
        LogosConfig.SPEC.correct(config);
        assertEquals(List.of(), config.get(List.of("unlocks", "disabledRunes")));
    }
}
