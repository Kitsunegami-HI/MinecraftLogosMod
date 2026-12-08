package dev.logos.runtime;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import dev.logos.LogosConfig;
import dev.logos.LogosMod;
import dev.logos.item.RuneBookItem;
import dev.logos.lang.Rune;
import dev.logos.lang.Runes;
import dev.logos.lang.Spell;
import dev.logos.lang.Unlocks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * What a server forbids outright: the words of {@code disabledRunes} (runes, elements, motions, another mod's words)
 * and the dimensions of {@code disabledDimensions}, kept as {@link Unlocks} keys ({@code rune:time-skip},
 * {@code dimension:minecraft:the_end}). No one may learn, write or cast a spell that uses one, in any game mode and at
 * any permission level; pages that do are kept but go dead. "Uses" is {@link Spell#words}: every word that runs,
 * defaults and glue included, worked out when compiled and never depending on this list.
 *
 * <p>The server is the one authority. Its list is read from the config only while a server runs (refreshed when it
 * starts and when the file is reloaded) and rides to each player with their {@link RuneKnowledge}; a client never
 * reads its own file. Casts are refused before anything is paid. A spell already running stops at its next step or
 * payment once the list changes ({@link SpellInstance}), and the interpreter checks each rune it runs as well, for an
 * add-on that runs another spell's tree in a running one.
 */
@EventBusSubscriber(modid = LogosMod.MODID)
public final class DisabledRunes {
    /** The keys in effect, in the order written (logs and commands read the same each time), and how many times they changed. */
    private record Snap(Set<String> keys, int gen) {}

    private static final String DIMENSION = "dimension:";
    private static volatile Snap snap = new Snap(Set.of(), 0);
    /** The client's view: the list its player's {@link RuneKnowledge} last brought. The server never reads it. */
    private static Predicate<String> client = key -> false;

    private DisabledRunes() {}

    // ---- For other mods: read by side, keys normalised as the config is ----

    /** Whether {@code keyOrWord} (a key, or a bare rune word) is disabled on {@code level}'s side. */
    public static boolean isDisabled(Level level, String keyOrWord) {
        String key = normalize(keyOrWord);
        return key != null && disabled(level.isClientSide(), key);
    }

    /** The disabled keys {@code spell} uses, as {@code level}'s side knows them, in the order it uses them. */
    public static List<String> disabledIn(Level level, Spell spell) {
        return in(spell, level.isClientSide());
    }

    /** Whether a spell may reach into {@code dimension}: false if the server disabled it. */
    public static boolean reachable(ServerLevel dimension) {
        return !dimension(false, dimension.dimension());
    }

    // ---- Logos's own ----

    /** Points the client at what its player last heard from the server. */
    @ApiStatus.Internal
    public static void setClient(Predicate<String> view) {
        client = view;
    }

    /** The server's keys in effect, in the order written. */
    @ApiStatus.Internal
    public static Set<String> server() {
        return snap.keys();
    }

    /** Goes up each time the server's list changes; a running spell checks itself again when it does. */
    @ApiStatus.Internal
    public static int generation() {
        return snap.gen();
    }

    @ApiStatus.Internal
    public static boolean disabled(boolean clientSide, String key) {
        return clientSide ? client.test(key) : snap.keys().contains(key);
    }

    /** Whether {@code dimension} is disabled on that side. */
    @ApiStatus.Internal
    public static boolean dimension(boolean clientSide, ResourceKey<Level> dimension) {
        return disabled(clientSide, Unlocks.dimension(dimension.identifier().toString()));
    }

    /** The interpreter's check of each rune it runs; nothing to look up while the list is empty. */
    static boolean blocks(Rune rune) {
        Set<String> k = snap.keys();
        return !k.isEmpty() && k.contains(rune.unlockKey);
    }

    /** The disabled keys {@code spell} uses, in the order it uses them. */
    @ApiStatus.Internal
    public static List<String> in(Spell spell, boolean clientSide) {
        if (!clientSide && snap.keys().isEmpty()) return List.of();
        List<String> out = new ArrayList<>();
        for (String key : spell.words()) if (disabled(clientSide, key)) out.add(key);
        return out;
    }

    /**
     * One config entry as a key: NFKC first (a full-width colon from an input method becomes {@code :}), then trimmed
     * and lower-cased. A bare word is a rune. Null for an empty entry.
     */
    @ApiStatus.Internal
    public static @Nullable String normalize(String s) {
        String t = Normalizer.normalize(s, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
        if (t.isEmpty()) return null;
        return t.indexOf(':') < 0 ? Unlocks.rune(t) : t;
    }

    /** One {@code disabledDimensions} entry as a key: a bare path is in {@code minecraft}, a leading {@code @} is dropped. Null for an empty entry. */
    @ApiStatus.Internal
    public static @Nullable String normalizeDimension(String s) {
        String t = Normalizer.normalize(s, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
        if (t.startsWith("@")) t = t.substring(1).strip();
        if (t.startsWith(DIMENSION)) t = t.substring(DIMENSION.length());
        if (t.isEmpty()) return null;
        return Unlocks.dimension(t.indexOf(':') < 0 ? "minecraft:" + t : t);
    }

    /**
     * Reads the config into the list in effect; true if it changed (and the generation went up). Only on the server
     * thread while a server runs. Keys dropped are logged; a list that went empty is logged as an error and told to the
     * operators online, as a broken file empties it without a word from the loader.
     */
    @ApiStatus.Internal
    public static synchronized boolean refresh(@Nullable MinecraftServer server) {
        Set<String> keys = new LinkedHashSet<>();
        for (String s : LogosConfig.disabledRunes()) {
            String key = normalize(s);
            if (key != null) keys.add(key);
        }
        for (String s : LogosConfig.disabledDimensions()) {
            String key = normalizeDimension(s);
            if (key != null) keys.add(key);
        }
        Snap was = snap;
        if (keys.equals(was.keys())) return false;
        snap = new Snap(Collections.unmodifiableSet(keys), was.gen() + 1);
        List<String> dropped = new ArrayList<>(was.keys());
        dropped.removeAll(keys);
        if (!dropped.isEmpty() && keys.isEmpty()) {
            LogosMod.LOGGER.error("Every disabled rune and dimension was lifted (was {}): if the config file did not say so, it may have failed to load and been rebuilt", was.keys());
            if (server != null) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (p.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
                        p.sendSystemMessage(Component.translatable("logos.disabled.lifted", String.join(", ", was.keys())).withStyle(ChatFormatting.RED));
                    }
                }
            }
        } else if (!dropped.isEmpty()) {
            LogosMod.LOGGER.warn("No longer disabled: {}", dropped);
        }
        return true;
    }

    /** The server stopped: nothing is disabled until the next one starts. */
    @ApiStatus.Internal
    public static synchronized void clear() {
        if (!snap.keys().isEmpty()) snap = new Snap(Set.of(), snap.gen() + 1);
    }

    /** Logs the list in effect, whatever it holds, so a server's log always shows it. */
    @ApiStatus.Internal
    public static void logEffective() {
        LogosMod.LOGGER.info("Disabled runes and dimensions in effect: {}", snap.keys());
    }

    /** Words as players read them, joined by the language's own separator. */
    @ApiStatus.Internal
    public static MutableComponent names(List<String> keys) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < keys.size(); i++) {
            if (i > 0) out.append(Component.translatable("logos.guide.runes.list_sep"));
            out.append(name(keys.get(i)));
        }
        return out;
    }

    /** One word as players read it: a rune by its name, an element or motion with its sign, a dimension by its name, another mod's as written. */
    @ApiStatus.Internal
    public static MutableComponent name(String key) {
        if (key.startsWith(DIMENSION)) {
            String id = key.substring(DIMENSION.length());
            return Component.translatableWithFallback("logos.enum.dimension." + id.replace(':', '.'), id);
        }
        if (key.startsWith("rune:")) {
            String word = key.substring("rune:".length());
            return Component.translatableWithFallback("logos.rune." + word, word);
        }
        if (key.startsWith("element:") || key.startsWith("motion:")) return RuneBookItem.name(key);
        return Component.literal(key);
    }

    /** Before anything is paid: if {@code spell} uses a disabled word, tells {@code p} which and returns true. */
    @ApiStatus.Internal
    public static boolean refuse(ServerPlayer p, Spell spell) {
        List<String> off = in(spell, false);
        if (off.isEmpty()) return false;
        if (!(p instanceof FakePlayer)) PlayerMagic.alert(p, Component.translatable("logos.disabled.cast", spell.name(), names(off)).withStyle(ChatFormatting.RED));
        return true;
    }

    /** What the spell's end says when it uses {@code off}. */
    static Component ending(List<String> off) {
        return Component.translatable("logos.spell.end.disabled_rune", names(off));
    }

    /**
     * The backstop of every way into a running spell whose mana came from somewhere unknown ({@code castAs}, a hosted
     * form): a spell that is ended before it began, its mana settled as any spell's is (a vessel that cast it takes it
     * back, anyone else's goes free beside them). Never back into a player's pool: a refused hosted spell would
     * otherwise turn its host's ammunition into mana, as often as it liked.
     */
    static SpellInstance refused(LivingEntity caster, Spell spell, ServerLevel level, double mana, double recovery, List<String> off, boolean tell) {
        SpellInstance inst = new SpellInstance(spell, caster, level, mana, recovery);
        inst.markRefused();
        inst.stop(ending(off));
        if (tell && caster instanceof ServerPlayer p && !(p instanceof FakePlayer)) {
            PlayerMagic.alert(p, Component.translatable("logos.disabled.released", spell.name(), names(off)).withStyle(ChatFormatting.RED));
        }
        return inst;
    }

    /**
     * The config file was loaded again. Only with a server running, and on its thread: the new list takes effect,
     * running spells that use what it disables go out, incarnations and possessions it disables end, and every player
     * hears the list (and whether runeUnlocks binds them).
     */
    @ApiStatus.Internal
    public static void configChanged(ModConfigEvent event) {
        if (event.getConfig().getSpec() != LogosConfig.SPEC) return;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        server.execute(() -> apply(server));
    }

    /**
     * What a reload does, on the server thread: reads the list, and if it changed puts out what it disables at once
     * (running spells, incarnations, possessions); then every player hears it. Tests call it after setting the config.
     */
    @ApiStatus.Internal
    public static void apply(MinecraftServer server) {
        if (refresh(server)) {
            logEffective();
            validate();
            SpellCasters.recheckAll();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) endDisabledStates(p);
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            try {
                RuneKnowledge.sync(p);
            } catch (RuntimeException e) {
                LogosMod.LOGGER.warn("Could not send {} the rune knowledge after the config changed", p.getName().getString(), e);
            }
        }
    }

    @SubscribeEvent
    static void onServerAboutToStart(ServerAboutToStartEvent event) {
        refresh(event.getServer());
    }

    /** Once the worlds are there (dimensions can be checked), the list in effect and anything odd in it go to the log. */
    @SubscribeEvent
    static void onServerStarted(ServerStartedEvent event) {
        logEffective();
        validate();
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent event) {
        clear();
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) endDisabledStates(p);
    }

    /** An incarnation or possession that a disabled rune started ends: on reload, and when its player logs in. */
    @ApiStatus.Internal
    public static void endDisabledStates(ServerPlayer p) {
        if (snap.keys().isEmpty()) return;
        try {
            if (disabled(false, Unlocks.rune("incarnate")) && Incarnation.active(p)) Incarnation.end(p);
            if (disabled(false, Unlocks.rune("possess")) && Possession.possessing(p)) Possession.end(p, false);
        } catch (RuntimeException e) {
            LogosMod.LOGGER.warn("Could not end what a disabled rune started for {}", p.getName().getString(), e);
        }
    }

    /**
     * Checks the list in effect against what exists, logging a warning for each entry that disables nothing it can
     * see (a misspelling, a mod not installed, a level key); returns those lines. Unknown entries are kept all the same.
     */
    @ApiStatus.Internal
    public static List<String> validate() {
        List<String> out = new ArrayList<>();
        Set<String> known = new LinkedHashSet<>(Unlocks.all());
        // Words that are not learned (do, let, hosted forms) can still be disabled.
        for (Rune r : Runes.all()) known.add(r.unlockKey);
        Set<String> picked = new LinkedHashSet<>();
        for (Rune r : Runes.all()) {
            for (Rune.Kw k : r.keywords.values()) {
                if (k.words() == null) continue;
                for (String w : k.words().words()) {
                    String key = k.words().key(w);
                    if (key != null) picked.add(key);
                }
            }
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        for (String key : snap.keys()) {
            String line = null;
            if (key.contains("@")) {
                line = key + ": a level key cannot be disabled; disable the whole word instead";
            } else if (key.startsWith(DIMENSION)) {
                Identifier id = Identifier.tryParse(key.substring(DIMENSION.length()));
                if (id == null) line = key + ": not a dimension id";
                else if (server != null && server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) == null) line = key + ": this server has no such dimension";
            } else if (key.startsWith("rune:") || key.startsWith("element:") || key.startsWith("motion:")) {
                if (!known.contains(key)) line = key + ": no such word" + suggestion(key, known) + "; write a rune as rune:<word>";
            } else if (!Unlocks.lockable(key)) {
                line = key + ": no installed mod locks words under " + key.substring(0, key.indexOf(':') + 1);
            } else if (!picked.contains(key)) {
                line = key + ": no installed mod lists this word" + suggestion(key, picked);
            }
            if (line != null) {
                LogosMod.LOGGER.warn("disabledRunes / disabledDimensions: {}", line);
                out.add(line);
            }
        }
        return out;
    }

    private static String suggestion(String key, Set<String> among) {
        String best = null;
        int bestD = 3;
        for (String k : among) {
            int d = distance(key, k);
            if (d < bestD) {
                bestD = d;
                best = k;
            }
        }
        return best == null ? "" : " (did you mean " + best + "?)";
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
