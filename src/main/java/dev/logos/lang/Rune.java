package dev.logos.lang;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import dev.logos.runtime.Ctx;

/**
 * A rune is one word of the Logos language. It only declares its typed input slots, the events it
 * can emit and how it runs; every spell is a typed composition of runes.
 */
public final class Rune {
    @FunctionalInterface
    public interface Exec {
        Object run(Node node, Ctx ctx);
    }

    /** Positional slot. {@code defaultSrc == null} means required. */
    public record Param(String name, Type type, String defaultSrc, boolean broadcast, boolean rest) {}

    /**
     * Keyword slot. {@code defaultSrc == null} means absent unless written. Flags take no value. A choice takes
     * one of {@code choices}, written bare (:mode up); the first is its default. A pick ({@link #pick}) takes one of the
     * words its {@code words} list holds when the spell is compiled, written bare like a choice.
     */
    public record Kw(String name, Type type, String defaultSrc, boolean flag, List<String> choices, @Nullable WordList words) {
        public boolean choice() {
            return !choices.isEmpty() || words != null;
        }

        /** The words it may take: its fixed choices, or what its word list holds now. */
        public List<String> options() {
            return words != null ? words.words() : choices;
        }
    }

    /**
     * The words a pick keyword takes ({@link #pick}), kept by the mod that adds them: read each time a spell is compiled
     * or a node drawn, so they may follow a registry or a config. Each word may be one to learn before writing it.
     */
    public interface WordList {
        /** The words it holds now, in the order the editor lists them. */
        List<String> words();

        /** The {@link Unlocks} key a player learns before writing {@code word} ({@link Unlocks#lock}), or null if anyone may. */
        default @Nullable String key(String word) {
            return null;
        }

        /** The translation key the editor names {@code word} by, or null to show the word itself. */
        default @Nullable String nameKey(String word) {
            return null;
        }
    }

    /** An event this rune emits; its handler is written as {@code (on-xxx stmt...)}. */
    public record EventSpec(String name, boolean bindsTarget, String doc) {}

    /** A check of one written call beyond its slots' types, run when it is compiled; throws {@link LogosError} to refuse it. */
    @FunctionalInterface
    public interface Check {
        void check(Node node);
    }

    /**
     * What one call of a rune costs and is for, read without running it ({@link SpellProfile}): {@code mana} one call
     * spends; {@code intent} what it files the spell under (null: nothing), with {@code target} the creature a heal, ward
     * or empowering is written on (null: the caster); {@code range} how far away it acts, in blocks; {@code lasting} how
     * many seconds what it lends lasts (0: nothing lasting).
     */
    public record Estimate(double mana, @Nullable Intent intent, @Nullable Node target,
            double range, double lasting) {
        public static Estimate of(double mana, @Nullable Intent intent) {
            return new Estimate(mana, intent, null, 0, 0);
        }
    }

    /** How a rune's calls are read into a spell's profile; see {@link Estimate}. */
    @FunctionalInterface
    public interface Profile {
        Estimate estimate(Node node);
    }

    public final String name;
    /** The {@link Unlocks} key of this rune ({@code rune:<name>}), worked out once: what each call is checked against when a server disables words. */
    public final String unlockKey;
    public final Category category;
    public final Type returns;
    public final List<Param> params = new ArrayList<>();
    public final Map<String, Kw> keywords = new LinkedHashMap<>();
    public final Map<String, EventSpec> events = new LinkedHashMap<>();
    public boolean body;
    public boolean bodyBindsTarget;
    /** Its arguments are asked once for each candidate, and {@code it} names the one being asked there ({@code where}). */
    public boolean bindsCandidate;
    /**
     * What an action hands back besides acting: the body a form made (🜔) or the familiar summon called (○).
     * {@code (let $x (projectile …) …)} keeps it; on the node it is an extra output. Null for none.
     */
    public Type yields;
    public double stability;
    public String doc = "";
    public Exec exec;
    /**
     * A hosted form (寄托形体, {@link Runes#hosted}): another mod's thing carries it (a round, an arrow) and sets off
     * its events; it is not one of the words a player learns, and cast on its own it only ends the spell.
     */
    public boolean hosted;
    /** Another mod's rune ({@link Runes#external}): that mod adds its editor node, names and help. */
    public boolean external;
    /** Not one of the words a player learns ({@link #unlearned}): anyone may write it, and no book teaches it. */
    public boolean unlearned;
    /** Checks a written call beyond its slots' types ({@link #check(Check)}); null for none. */
    public @Nullable Check check;
    /** How a call reads into the spell's profile ({@link #profile(Profile)}); null: costs nothing and files nothing. */
    public @Nullable Profile profile;
    /** The element a call counts as when a spell's look is inferred ({@link #element(Function)}); null for none. */
    public @Nullable Function<Node, @Nullable Element> element;
    /** More words a call writes, to learn before writing it ({@link #unlocks(Function)}); null for none. */
    public @Nullable Function<Node, java.util.Collection<String>> unlocks;
    /** The shade of that element a call names ({@link #shade(Function)}); null for none. */
    public @Nullable Function<Node, @Nullable String> shade;

    public Rune(String name, Category category, Type returns) {
        this.name = name;
        this.unlockKey = Unlocks.rune(name);
        this.category = category;
        this.returns = returns;
    }

    public Rune p(String name, Type type) {
        params.add(new Param(name, type, null, false, false));
        return this;
    }

    /** Entity slot that also accepts an entity set, applying the rune to each member. */
    public Rune each(String name) {
        params.add(new Param(name, Type.ENTITY, null, true, false));
        return this;
    }

    /** Like {@link #each}, but may be left out: then {@code def} (source) fills it. */
    public Rune eachOr(String name, String def) {
        params.add(new Param(name, Type.ENTITY, def, true, false));
        return this;
    }

    /** Position slot that also accepts a block set, applying the rune to each block. */
    public Rune eachBlock(String name) {
        params.add(new Param(name, Type.POS, null, true, false));
        return this;
    }

    public Rune opt(String name, Type type, String def) {
        params.add(new Param(name, type, def, false, false));
        return this;
    }

    public Rune rest(String name, Type type) {
        params.add(new Param(name, type, null, false, true));
        return this;
    }

    public Rune kw(String name, Type type, String def) {
        keywords.put(name, new Kw(name, type, def, false, List.of(), null));
        return this;
    }

    public Rune flag(String name) {
        keywords.put(name, new Kw(name, Type.BOOL, null, true, List.of(), null));
        return this;
    }

    /** A keyword picked from a fixed list of words, shown as a dropdown on the node; the first word is the default. */
    public Rune choice(String name, String... words) {
        keywords.put(name, new Kw(name, Type.TEXT, words[0], false, List.of(words), null));
        return this;
    }

    /**
     * A keyword picked from {@code words}, a list another mod keeps (its spells, say), shown as a dropdown on the node:
     * written bare, refused when compiled if the list does not hold it then. {@code def} is the word left unwritten; null
     * makes it one to write. A word may be one to learn ({@link WordList#key}); the default is not counted as written.
     */
    public Rune pick(String name, WordList words, @Nullable String def) {
        keywords.put(name, new Kw(name, Type.TEXT, def, false, List.of(), words));
        return this;
    }

    public Rune on(String event, boolean bindsTarget, String doc) {
        events.put(event, new EventSpec(event, bindsTarget, doc));
        return this;
    }

    public Rune yields(Type type) {
        this.yields = type;
        return this;
    }

    public Rune body(boolean bindsTarget) {
        this.body = true;
        this.bodyBindsTarget = bindsTarget;
        return this;
    }

    public Rune candidate() {
        this.bindsCandidate = true;
        return this;
    }

    public Rune stab(double s) {
        this.stability = s;
        return this;
    }

    public Rune doc(String doc) {
        this.doc = doc;
        return this;
    }

    public Rune exec(Exec exec) {
        this.exec = exec;
        return this;
    }

    /** Lets anyone write this rune, as a hosted form is: no player learns it and no book teaches it. */
    public Rune unlearned() {
        this.unlearned = true;
        Unlocks.changed();
        return this;
    }

    /** Refuses written calls that their slots' types let through, when the spell is compiled (throw {@link LogosError}). */
    public Rune check(Check check) {
        this.check = check;
        return this;
    }

    /** Prices a call and files it under an intent for the spell's profile (the editor's overview, a lifeform's choices). */
    public Rune profile(Profile profile) {
        this.profile = profile;
        return this;
    }

    /** Counts a call as {@code element} (or none, null) when the look of the spell or form around it is inferred. */
    public Rune element(Function<Node, @Nullable Element> element) {
        this.element = element;
        return this;
    }

    /**
     * Counts each key {@code keys} gives for a call as a word it writes, to learn before writing it ({@link Unlocks#lock}):
     * what a call asks beyond its rune and words, such as the level of another mod's spell.
     */
    public Rune unlocks(Function<Node, java.util.Collection<String>> keys) {
        this.unlocks = keys;
        return this;
    }

    /**
     * Names the {@link Shade} (its id, or null for none) a call is drawn in, as a shade of the element {@link #element}
     * counts it as: a whole spell's cast takes the shade most of its calls of its element name ({@link Compiler#inferShade}).
     */
    public Rune shade(Function<Node, @Nullable String> shade) {
        this.shade = shade;
        return this;
    }

    public boolean hasRequiredParams() {
        return params.stream().anyMatch(p -> p.defaultSrc() == null);
    }

    /** Human-readable signature, e.g. {@code (damage ○target □amount [✦element]) → ▶行动}. */
    public String signature() {
        StringBuilder sb = new StringBuilder("(").append(name);
        for (Param p : params) {
            sb.append(' ');
            String t = (p.broadcast() ? (p.type() == Type.POS ? "◇/▦" : "○/◎") : p.type().glyph) + p.name() + (p.rest() ? "…" : "");
            sb.append(p.defaultSrc() == null ? t : "[" + t + "]");
        }
        for (Kw k : keywords.values()) {
            sb.append(" [:").append(k.name()).append(k.flag() ? "" : k.words() != null ? " 词" : k.choice() ? " " + String.join("|", k.choices()) : " " + k.type().glyph).append(']');
        }
        for (EventSpec e : events.values()) sb.append(" (").append(e.name()).append(" …)");
        if (body) sb.append(" 行动…");
        return sb.append(") → ").append(returns.label()).toString();
    }
}
