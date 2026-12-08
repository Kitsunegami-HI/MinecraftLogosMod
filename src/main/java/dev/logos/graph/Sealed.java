package dev.logos.graph;

import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

import dev.logos.lang.Element;
import dev.logos.lang.Motion;
import dev.logos.lang.Rune;
import dev.logos.lang.Unlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * What the editor's viewer has not learned (符文解锁): such a node, its ports and its help are drawn in Minecraft's own
 * obfuscated text, and the library does not hand it out. The client points {@link #known} at its player's knowledge;
 * until then, and wherever nothing is drawn, every word is known. Writing is checked again by the server.
 */
public final class Sealed {
    /** Whether the viewer may write the {@link Unlocks} key given. */
    public static Predicate<String> known = key -> true;
    /**
     * Whether the server the viewer plays on disabled the {@link Unlocks} key given (a rune, element, motion or
     * {@code dimension:} key): no one may write or cast it. Drawn struck out, by its true name, ahead of being unlearned.
     */
    public static Predicate<String> disabled = key -> false;

    private Sealed() {}

    /** The key {@code node} writes, if it is a word to learn: a rune (remember writes let), or an element or motion card. */
    public static @Nullable String key(LogosNode node) {
        if (node instanceof RuneNode || node instanceof SpecialNodes.Remember) return Unlocks.rune(node.word());
        if (node instanceof EnumValues.Value v && v.kind == EnumValues.Kind.ELEMENT) {
            Element e = Element.parse(v.value());
            return e == null ? null : Unlocks.element(e);
        }
        if (node instanceof EnumValues.Value v && v.kind == EnumValues.Kind.MOTION) {
            Motion m = Motion.parse(v.value());
            return m == null ? null : Unlocks.motion(m);
        }
        return null;
    }

    /** Whether {@code node} is a word its viewer has not learned (and not one the server disabled, which shows as such). */
    public static boolean node(LogosNode node) {
        String key = key(node);
        return key != null && !known.test(key) && !disabled.test(key);
    }

    /** Whether {@code node} is a word, or names a dimension, that the viewer's server disabled. */
    public static boolean disabled(LogosNode node) {
        String key = key(node);
        if (key == null && node instanceof EnumValues.Value v && v.kind == EnumValues.Kind.DIMENSION) key = Unlocks.dimension(v.value());
        return key != null && disabled.test(key);
    }

    /** Whether the dimension {@code id} is one the viewer's server disabled. */
    public static boolean dimension(String id) {
        return disabled.test(Unlocks.dimension(id));
    }

    /** For the places that take plain strings (dropdown entries): struck out in red, carried in the text. */
    public static String strike(String text) {
        return "" + ChatFormatting.RED + ChatFormatting.STRIKETHROUGH + text;
    }

    /** Struck out in red: a word or dimension the server disabled. */
    public static MutableComponent strike(Component text) {
        return text.copy().withStyle(ChatFormatting.STRIKETHROUGH, ChatFormatting.RED);
    }

    public static boolean element(Element e) {
        return !known.test(Unlocks.element(e)) && !disabled.test(Unlocks.element(e));
    }

    public static boolean motion(Motion m) {
        return !known.test(Unlocks.motion(m)) && !disabled.test(Unlocks.motion(m));
    }

    /** Whether {@code word}, picked from another mod's list for {@code k}, is one its viewer has not learned. */
    public static boolean word(Rune.Kw k, String word) {
        String key = k.words() == null ? null : k.words().key(word);
        return key != null && !known.test(key) && !disabled.test(key);
    }

    /** Whether {@code word}, picked from another mod's list for {@code k}, is one the viewer's server disabled. */
    public static boolean disabledWord(Rune.Kw k, String word) {
        String key = k.words() == null ? null : k.words().key(word);
        return key != null && disabled.test(key);
    }

    public static MutableComponent garble(Component text) {
        return text.copy().withStyle(ChatFormatting.OBFUSCATED);
    }

    /** For the places that take plain strings (dropdown entries): the obfuscation code carried in the text. */
    public static String garble(String text) {
        return ChatFormatting.OBFUSCATED + text;
    }
}
