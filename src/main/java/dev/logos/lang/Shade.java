package dev.logos.lang;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.Nullable;

/**
 * Another mod's colours for one of Logos's elements: a school of that mod's magic that counts as the element in every
 * rule but looks like itself (Iron's Spells' holy and blood count as arcane, drawn gold and red). A spell is drawn in a
 * shade when its runes name one ({@link Rune#shade}, worked out with its element by {@link Compiler#inferShade}): its
 * wand charge, the crosshair ring and the small circle at the caster's feet take the shade's colours in place of the
 * element's. Colours are opaque RGB in the roles of the charge's palette: {@code light} the hot centre, {@code main}
 * the colour itself, {@code deep} the darker one of soft glows. Arcane's charge is drawn in a shade so far; other
 * elements' charges keep their own colours. Clients draw a shade they do not know in the element's own colours.
 */
public record Shade(String id, Element base, int light, int main, int deep) {
    /** The {@link #key} of no shade. */
    public static final int NONE = 0;

    private static final Map<String, Shade> BY_ID = new ConcurrentHashMap<>();
    private static final Map<Integer, Shade> BY_KEY = new ConcurrentHashMap<>();

    /**
     * Registers a shade of {@code base} under {@code id}, namespaced by the mod ({@code modid:name}). Call it from the
     * mod's constructor, on both sides: the server names it on the spells it compiles, clients draw it.
     */
    public static synchronized Shade register(String id, Element base, int light, int main, int deep) {
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) throw new IllegalArgumentException("shade id '" + id + "' must be modid:name");
        if (BY_ID.containsKey(id)) throw new IllegalArgumentException("'" + id + "' is already a shade");
        Shade other = BY_KEY.get(key(id));
        if (other != null) throw new IllegalArgumentException("shade '" + id + "' travels under the same key as '" + other.id + "'; pick another name");
        Shade s = new Shade(id, base, light & 0xFFFFFF, main & 0xFFFFFF, deep & 0xFFFFFF);
        BY_ID.put(id, s);
        BY_KEY.put(key(id), s);
        return s;
    }

    /** The shade registered as {@code id}, or null. */
    public static @Nullable Shade get(@Nullable String id) {
        return id == null ? null : BY_ID.get(id);
    }

    /** The number a shade's {@code id} travels to clients as ({@link #NONE} for none); the same on every side, whatever was registered. */
    public static int key(@Nullable String id) {
        if (id == null) return NONE;
        int h = id.hashCode();
        return h == NONE ? 1 : h;
    }

    /** The shade of {@code base} that travelled as {@code key}, or null: none, one this side does not know, or one of another element. */
    public static @Nullable Shade of(int key, Element base) {
        Shade s = key == NONE ? null : BY_KEY.get(key);
        return s != null && s.base == base ? s : null;
    }
}
