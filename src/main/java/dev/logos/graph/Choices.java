package dev.logos.graph;

import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.configurator.ui.SelectorConfigurator;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.ITypeConfigurable;

import dev.logos.lang.Rune;
import net.minecraft.network.chat.Component;

/**
 * The dropdown for a rune's choice keyword ({@code :mode up}): one of its fixed words, named per rune, or of the words
 * another mod's list holds ({@link Rune#pick}), named as that mod says and drawn garbled while unlearned.
 */
public final class Choices {
    private Choices() {}

    /** {@code logos.choice.<rune>.<keyword>.<word>}, falling back to the word itself. */
    public static String label(String rune, String keyword, String word) {
        return Component.translatableWithFallback("logos.choice." + rune + "." + keyword + "." + word, word).getString();
    }

    /** How {@code word} of {@code k} is listed: a picked word by its mod's name for it, garbled while unlearned. */
    public static String label(String rune, Rune.Kw k, String word) {
        if (k.words() == null) return label(rune, k.name(), word);
        String key = k.words().nameKey(word);
        String name = key == null ? word : Component.translatableWithFallback(key, word).getString();
        return Sealed.disabledWord(k, word) ? Sealed.strike(name) : Sealed.word(k, word) ? Sealed.garble(name) : name;
    }

    public static ITypeConfigurable selector(String rune, Rune.Kw k) {
        return (value, type) -> IConfigurable.create(group -> {
            java.util.List<String> words = k.options();
            String fallback = k.defaultSrc() != null ? k.defaultSrc() : words.isEmpty() ? "" : words.getFirst();
            String initial = value.getValue() instanceof String s && words.contains(s) ? s : fallback;
            group.addConfigurator(new SelectorConfigurator<>("", () -> value.getValue() instanceof String s ? s : initial,
                    value::setValue, initial, value.forceUpdate(), words, w -> label(rune, k, w)));
        });
    }
}
