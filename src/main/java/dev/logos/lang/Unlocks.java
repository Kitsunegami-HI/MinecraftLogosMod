package dev.logos.lang;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

/**
 * 符文解锁: the words of the language a player learns before they may write them. A key names one word, as
 * {@code rune:freeze}, {@code element:fire} or {@code motion:arc}. Only runes, elements and motions are locked so far;
 * the invocation, the context words and the other enums (shapes, weather, creatures…) stay open, and locking one later
 * is one more kind of key here. What a player has learned is kept with them ({@code runtime.RuneKnowledge}); this
 * class only says what a spell writes, so a page can be held to it.
 */
public final class Unlocks {
    private Unlocks() {}

    public static String rune(String name) {
        return "rune:" + name;
    }

    public static String element(Element e) {
        return "element:" + e.name().toLowerCase(Locale.ROOT);
    }

    public static String motion(Motion m) {
        return "motion:" + m.name().toLowerCase(Locale.ROOT);
    }

    /**
     * The key a spell naming the dimension {@code id} (a ◐ literal such as {@code minecraft:the_end}) uses. Never one to
     * learn ({@link #lockable} is false): only a server's list of disabled dimensions reads it ({@link #uses}).
     */
    public static String dimension(String id) {
        return "dimension:" + id;
    }

    /** Known from the start: 魔弹, 伤害, the physical element and the straight path. */
    public static final Set<String> STARTING = Set.of(rune("projectile"), rune("damage"), element(Element.PHYSICAL), motion(Motion.FORWARD));

    /** Never drawn by anything that unlocks at random: other mods' creatures deal life, and in Logos alone only a command gives it. */
    public static final Set<String> NOT_RANDOM = Set.of(element(Element.LIFE));

    private static @Nullable List<String> all;
    private static @Nullable Set<String> lockable;
    /** Prefixes other mods lock their own keys under ({@link #lock}). */
    private static final List<String> LOCKED = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * Locks every key starting with {@code prefix} (such as {@code iss:}) for another mod: words it says a call writes
     * ({@link Rune.WordList#key}, {@link Rune#unlocks}) are learned before they are written, like a rune. They are not in
     * {@link #all}, so no book, random source or command's {@code all} teaches them: the mod teaches them itself
     * ({@code RuneKnowledge.learn}). Call it from the mod's constructor, on both sides.
     *
     * @param prefix lower case, ending in {@code :}, not one of Logos's own ({@code rune:}, {@code element:}, {@code motion:})
     */
    public static void lock(String prefix) {
        if (!prefix.matches("[a-z0-9_]+:") || List.of("rune:", "element:", "motion:").contains(prefix)) {
            throw new IllegalArgumentException("'" + prefix + "' is not a prefix another mod can lock");
        }
        if (!LOCKED.contains(prefix)) LOCKED.add(prefix);
    }

    /** Every key a player can learn: the runes family by family, then the elements, then the motions. */
    public static synchronized List<String> all() {
        if (all == null) {
            List<String> keys = new ArrayList<>();
            for (Category c : Category.values()) {
                if (c == Category.INVOCATION) continue;
                // A hosted form (another mod's round or arrow) is not learned, nor is a rune its mod lets anyone write.
                for (Rune r : Runes.all()) if (r.category == c && !r.hosted && !r.unlearned) keys.add(rune(r.name));
            }
            for (Element e : Element.values()) keys.add(element(e));
            for (Motion m : Motion.values()) keys.add(motion(m));
            all = Collections.unmodifiableList(keys);
            lockable = Collections.unmodifiableSet(new LinkedHashSet<>(keys));
        }
        return all;
    }

    /** Forgets the keys worked out so far: another mod has added a rune ({@link Runes#external}) since. */
    static synchronized void changed() {
        all = null;
        lockable = null;
    }

    /** Whether {@code key} is one a player must learn (a word that is not locked is always known). */
    public static boolean lockable(String key) {
        all();
        if (lockable.contains(key)) return true;
        for (String prefix : LOCKED) if (key.startsWith(prefix)) return true;
        return false;
    }

    /**
     * How many times {@code spell} writes each lockable word. What the compiler or the graph editor puts in on its own
     * is not counted: slots left to their defaults (an if's empty else, a dismiss's own familiar), the {@code (do …)}
     * a branch is wrapped in, and the {@code let} that keeps what a form or summon made for what follows it.
     */
    public static Map<String, Integer> written(Spell spell) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Node n : spell.body()) walk(n, false, counts);
        return counts;
    }

    /**
     * The words {@code spell} writes more often than {@code before} did (null: a blank page) that {@code known} does not
     * accept, in the order first written. A page found or given keeps what it says when rewritten; nothing is added.
     */
    public static List<String> beyond(Spell spell, @Nullable Spell before, Predicate<String> known) {
        Map<String, Integer> had = before == null ? Map.of() : written(before);
        List<String> out = new ArrayList<>();
        written(spell).forEach((key, n) -> {
            if (n > had.getOrDefault(key, 0) && !known.test(key)) out.add(key);
        });
        return out;
    }

    /**
     * Every key {@code body} uses when it runs, in the order first met: each rune called, each element, motion and
     * dimension named, each word picked from another mod's list and each word a rune says a call writes. Unlike
     * {@link #written} nothing is skipped: slots left to their defaults, the {@code (do …)} glue and the {@code let} the
     * compiler adds all run, so they count. What a server disables is checked against this ({@code runtime.DisabledRunes}).
     */
    public static Set<String> uses(List<Node> body) {
        Set<String> into = new LinkedHashSet<>();
        for (Node n : body) uses(n, into);
        return Collections.unmodifiableSet(into);
    }

    private static void uses(@Nullable Node n, Set<String> into) {
        if (n == null) return;
        switch (n.kind) {
            case LIT -> {
                if (n.value instanceof Element e) into.add(element(e));
                else if (n.value instanceof Motion m) into.add(motion(m));
                else if (n.type == Type.DIMENSION && n.value instanceof String id) into.add(dimension(id));
            }
            case CALL -> {
                Rune r = n.rune;
                into.add(rune(r.name));
                for (Node a : n.args) uses(a, into);
                for (var e : n.kw.entrySet()) {
                    uses(e.getValue(), into);
                    Rune.Kw k = r.keywords.get(e.getKey());
                    String key = k != null && k.words() != null && e.getValue() != null && e.getValue().value instanceof String w ? k.words().key(w) : null;
                    if (key != null) into.add(key);
                }
                if (r.unlocks != null) into.addAll(r.unlocks.apply(n));
                for (Node b : n.body) uses(b, into);
                for (List<Node> handler : n.events.values()) for (Node b : handler) uses(b, into);
            }
            default -> {
            }
        }
    }

    private static void walk(Node n, boolean glue, Map<String, Integer> into) {
        switch (n.kind) {
            case LIT -> {
                if (n.value instanceof Element e) into.merge(element(e), 1, Integer::sum);
                else if (n.value instanceof Motion m) into.merge(motion(m), 1, Integer::sum);
            }
            case CALL -> {
                Rune r = n.rune;
                boolean keeps = r.name.equals("let") && n.arg(1) != null && n.arg(1).kind == Node.Kind.CALL && n.arg(1).rune.yields != null;
                if (!glue && !keeps) into.merge(rune(r.name), 1, Integer::sum);
                for (int i = 0; i < n.args.size(); i++) {
                    if (n.defaultedArgs.contains(i)) continue;
                    Node a = n.args.get(i);
                    Rune.Param p = r.params.isEmpty() ? null : r.params.get(Math.min(i, r.params.size() - 1));
                    walk(a, p != null && p.type() == Type.ACTION && a.kind == Node.Kind.CALL && a.rune.name.equals("do"), into);
                }
                for (var e : n.kw.entrySet()) {
                    if (n.defaulted.contains(e.getKey())) continue;
                    walk(e.getValue(), false, into);
                    // A word picked from another mod's list may be one to learn.
                    Rune.Kw k = r.keywords.get(e.getKey());
                    String key = k != null && k.words() != null && e.getValue().value instanceof String w ? k.words().key(w) : null;
                    if (key != null) into.merge(key, 1, Integer::sum);
                }
                if (r.unlocks != null) for (String key : r.unlocks.apply(n)) into.merge(key, 1, Integer::sum);
                for (Node b : n.body) walk(b, false, into);
                for (List<Node> handler : n.events.values()) for (Node b : handler) walk(b, false, into);
            }
            default -> {
            }
        }
    }
}
