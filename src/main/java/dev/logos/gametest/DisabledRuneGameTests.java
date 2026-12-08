package dev.logos.gametest;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import dev.logos.LogosConfig;
import dev.logos.LogosMod;
import dev.logos.block.InscriptionTableBlockEntity;
import dev.logos.block.SpellEmitterBlock;
import dev.logos.block.SpellEmitterBlockEntity;
import dev.logos.graph.SpecialNodes;
import dev.logos.item.PageTier;
import dev.logos.item.RuneBookItem;
import dev.logos.item.SpellBag;
import dev.logos.item.SpellPages;
import dev.logos.item.StaffItem;
import dev.logos.lang.Category;
import dev.logos.lang.Rune;
import dev.logos.lang.Runes;
import dev.logos.lang.Spell;
import dev.logos.lang.Type;
import dev.logos.lang.Unlocks;
import dev.logos.net.InscribePayload;
import dev.logos.runtime.Anchors;
import dev.logos.runtime.Attunement;
import dev.logos.runtime.Casting;
import dev.logos.runtime.Charging;
import dev.logos.runtime.DisabledRunes;
import dev.logos.runtime.FreeManaEntity;
import dev.logos.runtime.HostedSpells;
import dev.logos.runtime.Incarnation;
import dev.logos.runtime.Interp;
import dev.logos.runtime.ManaLifeform;
import dev.logos.runtime.PlayerMagic;
import dev.logos.runtime.RuneKnowledge;
import dev.logos.runtime.SpellInstance;
import dev.logos.runtime.StaffCharging;
import dev.logos.sage.SageRunes;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Disabled runes and dimensions ({@link DisabledRunes}): no one learns, writes or casts what the server lists, and what
 * runs stops. The list is global, so each of these tests has the server to itself ({@link #ALONE}); they list test
 * words of their own ({@code gametest-forbidden}, the picked word {@code gametest:b}) and lift the list when done,
 * passed or failed. Setting the config fires no event, so each test refreshes the list itself.
 */
final class DisabledRuneGameTests {
    /** Counts its runs; disabled, it must never run. */
    static final String FORBIDDEN = "gametest-forbidden";
    /** Picks a word under the locked prefix {@code gametest:}. */
    static final String WORDY = "gametest-wordy";
    /** Runs another spell's tree inside the one running it, as an add-on might. */
    static final String NEST = "gametest-nest";
    static final AtomicInteger RAN = new AtomicInteger();

    /** All of them: the list they change is the whole server's. */
    static final Set<String> ALONE = Set.of("disabled_runes_config_normalizes", "disabled_runes_compile_unaffected", "disabled_runes_write_refused",
            "disabled_runes_learning", "disabled_runes_player_cast_refused", "disabled_runes_backstop_refunds", "disabled_runes_running_spell_stops",
            "disabled_runes_emitter_idles", "disabled_runes_lifeform_skips", "disabled_runes_nested_ast", "disabled_runes_launch_no_burn",
            "disabled_dimensions_unreachable", "disabled_runes_sync_codec", "disabled_runes_ends_incarnation");

    static {
        if (Runes.get(FORBIDDEN) == null) {
            Runes.external(FORBIDDEN, Category.EFFECT, Type.ACTION).unlearned().doc("世界内测试用：被禁用后绝不能执行。")
                    .exec((n, c) -> {
                        RAN.incrementAndGet();
                        return null;
                    });
        }
        if (Runes.get(WORDY) == null) {
            Unlocks.lock("gametest:");
            Runes.external(WORDY, Category.EFFECT, Type.ACTION).unlearned().pick("word", new Rune.WordList() {
                @Override
                public List<String> words() {
                    return List.of("a", "b");
                }

                @Override
                public String key(String word) {
                    return "gametest:" + word;
                }
            }, "a").doc("世界内测试用：取一个要领悟的词。").exec((n, c) -> null);
        }
        if (Runes.get(NEST) == null) {
            Runes.external(NEST, Category.EFFECT, Type.ACTION).unlearned().doc("世界内测试用：在当前术式里执行另一张术式的语法树。")
                    .exec((n, c) -> {
                        Interp.run(Casting.compile("(spell :mana 5 (" + FORBIDDEN + "))").body(), c);
                        return null;
                    });
        }
    }

    private DisabledRuneGameTests() {}

    // ---- helpers ----

    /** Lists {@code runes} and {@code dimensions} as the server's, until the test ends either way. */
    private static void disable(GameTestHelper h, List<String> runes, List<String> dimensions) {
        LogosConfig.DISABLED_RUNES.set(runes);
        LogosConfig.DISABLED_DIMENSIONS.set(dimensions);
        DisabledRunes.refresh(h.getLevel().getServer());
        h.testInfo.addListener(new GameTestListener() {
            @Override public void testStructureLoaded(GameTestInfo info) {}
            @Override public void testPassed(GameTestInfo info, GameTestRunner runner) { lift(); }
            @Override public void testFailed(GameTestInfo info, GameTestRunner runner) { lift(); }
            @Override public void testAddedForRerun(GameTestInfo original, GameTestInfo copy, GameTestRunner runner) {}
        });
    }

    private static void disable(GameTestHelper h, String... runes) {
        disable(h, List.of(runes), List.of());
    }

    /** Runs another test class's static block, where it registers the runes it tests with. */
    private static void ensureLoaded(Class<?> tests) {
        try {
            java.lang.invoke.MethodHandles.lookup().ensureInitialized(tests);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Lifts the list without the warnings a real lifting logs. */
    private static void lift() {
        LogosConfig.DISABLED_RUNES.set(List.of());
        LogosConfig.DISABLED_DIMENSIONS.set(List.of());
        DisabledRunes.clear();
    }

    /** A survival player with {@code mana} of a much larger pool, standing on stone. */
    @SuppressWarnings("removal")
    private static ServerPlayer player(GameTestHelper h, double mana) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(x, 1, z, Blocks.STONE);
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        Vec3 pos = h.absoluteVec(new Vec3(4.5, 2, 4.5));
        p.snapTo(pos.x, pos.y, pos.z, 0, 0);
        p.setGameMode(GameType.SURVIVAL);
        PlayerMagic m = PlayerMagic.of(p);
        m.baseMaxMana = 1e6;
        m.mana = mana;
        m.trace = false;
        return p;
    }

    private static String forbidden(String name, int mana) {
        return "(spell :name \"" + name + "\" :mana " + mana + " (" + FORBIDDEN + "))";
    }

    /** Free mana a spell set loose around {@code at}: it is scattered up to 12 blocks from its caster. */
    private static double freeManaAround(GameTestHelper h, Vec3 at) {
        return h.getLevel().getEntitiesOfClass(FreeManaEntity.class, new AABB(at, at).inflate(16)).stream().mapToDouble(FreeManaEntity::amount).sum();
    }

    private static void near(GameTestHelper h, double actual, double expected, String what) {
        h.assertTrue(Math.abs(actual - expected) < 1e-6, what + ": expected " + expected + ", got " + actual);
    }

    // ---- the list ----

    /** Entries are normalised (NFKC, trimmed, lower case, a bare word a rune); unknown ones stay and are reported; the generation moves only on a change. */
    static void configNormalizes(GameTestHelper h) {
        int before = DisabledRunes.generation();
        disable(h, List.of("  Gametest-Forbidden ", "rune：" + WORDY, "gametest:b", "nomod:x", "gametest:b@3", ""), List.of("The_End", "@minecraft:the_nether"));
        h.assertTrue(DisabledRunes.server().equals(new java.util.LinkedHashSet<>(List.of("rune:" + FORBIDDEN, "rune:" + WORDY, "gametest:b", "nomod:x",
                "gametest:b@3", "dimension:minecraft:the_end", "dimension:minecraft:the_nether"))), "normalised as " + DisabledRunes.server());
        h.assertTrue(DisabledRunes.generation() == before + 1, "a change should move the generation once");
        h.assertTrue(!DisabledRunes.refresh(h.getLevel().getServer()) && DisabledRunes.generation() == before + 1, "the same list should change nothing");
        List<String> odd = DisabledRunes.validate();
        h.assertTrue(odd.size() == 2 && odd.get(0).startsWith("nomod:x") && odd.get(1).startsWith("gametest:b@3"),
                "only the unknown prefix and the level key should be reported: " + odd);
        h.assertTrue(DisabledRunes.isDisabled(h.getLevel(), FORBIDDEN) && DisabledRunes.isDisabled(h.getLevel(), "rune:" + WORDY)
                && !DisabledRunes.isDisabled(h.getLevel(), "damage"), "isDisabled should read bare words and keys alike");
        h.succeed();
    }

    /**
     * What a spell uses does not depend on the list: every word that runs, defaults and glue included, but not an
     * if's absent else; a dismiss uses its default familiar; a named dimension is a word too.
     */
    static void compileUnaffected(GameTestHelper h) {
        disable(h, List.of(FORBIDDEN), List.of("the_end"));
        Spell s = Casting.compile("(spell :mana 5 (if true (" + FORBIDDEN + ")))");
        h.assertTrue(s.words().contains("rune:if") && s.words().contains("rune:" + FORBIDDEN) && !s.words().contains("rune:do"),
                "if spell words: " + s.words());
        h.assertTrue(Casting.compile("(spell :mana 5 (dismiss))").words().contains("rune:familiar"), "dismiss's default familiar is used");
        Spell end = Casting.compile("(spell :mana 50 (blink (in-dimension @the_end)))");
        h.assertTrue(end.words().contains("dimension:minecraft:the_end") && end.words().contains("rune:in-dimension"), "dimension words: " + end.words());
        h.assertTrue(DisabledRunes.in(s, false).equals(List.of("rune:" + FORBIDDEN)) && DisabledRunes.in(end, false).equals(List.of("dimension:minecraft:the_end")),
                "the disabled words of each");
        h.succeed();
    }

    /** No one writes it, learned or creative; a page that had it is rewritten only without it. */
    static void writeRefused(GameTestHelper h) {
        BlockPos table = new BlockPos(1, 2, 1);
        String old = forbidden("旧", 5);
        InscriptionTableBlockEntity t = EditPayloadGameTests.table(h, table, SpellPages.inscribed(PageTier.CRYSTAL, old, null));
        disable(h, FORBIDDEN);
        for (GameType mode : List.of(GameType.SURVIVAL, GameType.CREATIVE)) {
            ServerPlayer p = EditPayloadGameTests.playerAt(h, 3.5, 1.5);
            p.setGameMode(mode);
            EditAccessGameTests.rightClick(p, h.absolutePos(table));
            InscribePayload.handle(new InscribePayload(h.absolutePos(table), forbidden("新", 8), EditPayloadGameTests.drawing("新"), ""), EditPayloadGameTests.from(p));
            h.assertTrue(SpellPages.spell(t.page()).name().equals("旧"), mode + " wrote a disabled rune");
            InscribePayload.handle(new InscribePayload(h.absolutePos(table), old, EditPayloadGameTests.drawing("旧"), ""), EditPayloadGameTests.from(p));
            h.assertTrue(SpellPages.spell(t.page()).name().equals("旧"), mode + " rewrote the page as it was");
        }
        ServerPlayer p = EditPayloadGameTests.playerAt(h, 3.5, 1.5);
        EditAccessGameTests.rightClick(p, h.absolutePos(table));
        InscribePayload.handle(new InscribePayload(h.absolutePos(table), "(spell :name \"净\" :mana 5 (damage caster 0))", EditPayloadGameTests.drawing("净"), ""),
                EditPayloadGameTests.from(p));
        h.assertTrue(SpellPages.spell(t.page()).name().equals("净"), "the page should take a spell without it: " + SpellPages.spell(t.page()).name());
        disable(h, "gametest:b");
        h.assertTrue(!RuneKnowledge.mayWrite(p, Casting.compile("(spell :mana 5 (" + WORDY + " :word b))"), null)
                && RuneKnowledge.mayWrite(p, Casting.compile("(spell :mana 5 (" + WORDY + " :word a))"), null), "only the picked word b is disabled");
        h.succeed();
    }

    /** Never learned, from a book or a command; what was learned is kept and works again once lifted; the sage leaves it out. */
    static void learning(GameTestHelper h) {
        ServerPlayer p = player(h, 0);
        ensureLoaded(ExternalRuneGameTests.class);
        String chant = Unlocks.rune(ExternalRuneGameTests.CHANT);
        h.assertTrue(Runes.get(ExternalRuneGameTests.CHANT) != null && Unlocks.all().contains(chant), "the test's learnable rune is missing");
        h.assertTrue(RuneKnowledge.learn(p, "gametest:a") && RuneKnowledge.learn(p, chant), "a or chant was not learned");
        disable(h, chant, "gametest:a", "gametest:b");
        h.assertTrue(!RuneKnowledge.learn(p, "gametest:b") && !RuneKnowledge.learned(p, "gametest:b"), "a disabled word was learned");
        h.assertTrue(RuneKnowledge.learned(p, "gametest:a") && RuneKnowledge.learned(p, chant), "what was learned should be kept");
        h.assertTrue(RuneBookItem.Kind.CHANGE.pool().contains(chant) && !RuneBookItem.Kind.CHANGE.pool(false).contains(chant),
                "a book should not draw a disabled word");
        h.assertTrue(!SageRunes.available(p).contains(chant), "the sage offered a disabled word");
        lift();
        h.assertTrue(RuneKnowledge.learn(p, "gametest:b") && SageRunes.available(p).contains(chant), "lifted, it is learned and offered again");
        h.succeed();
    }

    // ---- casting ----

    /** Refused before anything is paid: by command, by wand, by staff; it never runs, nothing starts charging. */
    static void playerCastRefused(GameTestHelper h) {
        ServerPlayer p = player(h, 500);
        RAN.set(0);
        disable(h, FORBIDDEN);
        h.assertTrue(Casting.cast(p, Casting.compile(forbidden("禁", 20)), null, null) == null, "a command cast went through");
        ItemStack wand = new ItemStack(LogosMod.WOOD_WANDS.getFirst().get());
        wand.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(SpellPages.inscribed(PageTier.CRYSTAL, forbidden("禁", 20), null))));
        p.setItemInHand(InteractionHand.MAIN_HAND, wand);
        h.assertTrue(!Charging.begin(p, wand, InteractionHand.MAIN_HAND) && Charging.of(p) == null, "the wand started charging");
        SpellBag.Entry entry = SpellBag.selected(p, wand);
        h.assertTrue(entry != null && Casting.cast(p, entry, wand, null, null) == null, "a page cast went through");
        ItemStack staff = new ItemStack(LogosMod.WOOD_STAFFS.getFirst().get());
        staff.set(DataComponents.CONTAINER, wand.get(DataComponents.CONTAINER));
        StaffItem.store(staff, 100);
        p.setItemInHand(InteractionHand.MAIN_HAND, staff);
        h.assertTrue(!StaffCharging.cast(p, staff, SpellBag.selected(p, staff)), "the staff cast");
        near(h, StaffItem.stored(staff), 100, "the staff's store");
        near(h, PlayerMagic.of(p).mana, 500, "the pool");
        h.assertTrue(RAN.get() == 0, "the disabled rune ran");
        h.succeed();
    }

    /**
     * Reached anyway (another mod's castAs, a hosted form): a vessel that cast it takes its mana back, anyone else's goes
     * free beside them and never into their pool; nothing runs, and a carried spell's events never go off.
     */
    static void backstopRefunds(GameTestHelper h) {
        ServerPlayer p = player(h, 100);
        RAN.set(0);
        FamiliarGameTests.forceAround(h, 1);
        PlayerMagic.of(p).mana = 1000;
        SpellInstance summon = Casting.cast(p, Casting.compile("(spell :mana 300 (summon mana_lifeform :at (pos-of caster)))"), null, null);
        h.assertTrue(summon != null && !summon.dead, "no lifeform: " + (summon == null ? "refused" : summon.endReason()));
        ManaLifeform lf = (ManaLifeform) dev.logos.runtime.Familiars.latest(p, null);
        PlayerMagic.of(p).mana = 100;
        disable(h, FORBIDDEN);
        Spell spell = Casting.compile(forbidden("禁", 50));
        lf.setMana(100);
        SpellInstance byVessel = Casting.castAs(lf, spell, 50, 0.1, null, null);
        near(h, lf.mana(), 150, "the vessel takes back its 50");
        h.assertTrue("logos.spell.end.disabled_rune".equals(byVessel.endKey()) && byVessel.refused(), "ended as " + byVessel.endKey());
        double free = freeManaAround(h, p.position());
        SpellInstance byPlayer = Casting.castAs(p, spell, 50, 0.1, null, null);
        near(h, freeManaAround(h, p.position()) - free, 50, "the player's 50 goes free beside them");
        near(h, PlayerMagic.of(p).mana, 100, "and not into their pool");
        h.assertTrue("logos.spell.end.disabled_rune".equals(byPlayer.endKey()), "ended as " + byPlayer.endKey());
        ensureLoaded(HostedSpellGameTests.class);
        Spell hosted = Casting.compile("(spell :mana 30 (" + HostedSpellGameTests.WORD + " (on-hit (" + FORBIDDEN + "))))");
        var carried = HostedSpells.carry(hosted, p, 30, 0.1);
        h.assertTrue(!carried.fire("on-hit", h.getLevel(), p.position(), new Vec3(0, 0, 1), p) && carried.instance().dead, "a carried spell went off");
        carried.end();
        near(h, PlayerMagic.of(p).mana, 100, "the carried spell's mana stays out of the pool");
        h.assertTrue(RAN.get() == 0, "the disabled rune ran");
        h.succeed();
    }

    /**
     * Running when its word is disabled, it stops. With only the list changed, a waiting spell stops at its next step
     * and a time skip, which only pays its upkeep, at its next payment; a reload's recheck stops the rest at once.
     */
    static void runningSpellStops(GameTestHelper h) {
        ServerPlayer p = player(h, 1000);
        RAN.set(0);
        SpellInstance soon = Casting.cast(p, Casting.compile("(spell :mana 20 (delay 1 (" + FORBIDDEN + ")))"), null, null);
        SpellInstance later = Casting.cast(p, Casting.compile("(spell :mana 20 (delay 15 (" + FORBIDDEN + ")))"), null, null);
        SpellInstance skip = Casting.cast(p, Casting.compile("(spell :mana 100 (time-skip 10))"), null, null);
        h.assertTrue(soon != null && later != null && skip != null && !soon.dead && !later.dead && !skip.dead,
                "a cast was refused before anything was disabled");
        disable(h, List.of(FORBIDDEN, "time-skip"), List.of());
        h.assertTrue(!soon.dead && !later.dead && !skip.dead, "nothing should stop before its next step or payment");
        h.startSequence()
                .thenWaitUntil(() -> {
                    h.assertTrue(soon.dead && "logos.spell.end.disabled_rune".equals(soon.endKey()), "the delayed spell: " + soon.endKey());
                    h.assertTrue(skip.dead && "logos.spell.end.disabled_rune".equals(skip.endKey()), "the time skip: " + skip.endKey());
                })
                .thenExecute(() -> {
                    h.assertTrue(!later.dead, "the later spell has not stepped yet");
                    // A reload that changes the list (one more word) checks every running spell there and then.
                    LogosConfig.DISABLED_RUNES.set(List.of(FORBIDDEN, "time-skip", "gametest:b"));
                    DisabledRunes.apply(h.getLevel().getServer());
                    h.assertTrue(later.dead && "logos.spell.end.disabled_rune".equals(later.endKey()), "a reload should stop it at once: " + later.endKey());
                    h.assertTrue(RAN.get() == 0, "the disabled rune ran");
                })
                .thenSucceed();
    }

    /** An emitter whose page uses it idles: no charge, no cast, its store kept; lifted, it casts. */
    static void emitterIdles(GameTestHelper h) {
        RAN.set(0);
        BlockPos pos = new BlockPos(1, 2, 1);
        h.setBlock(pos, LogosMod.SPELL_EMITTER.get().defaultBlockState().setValue(SpellEmitterBlock.FACING, Direction.EAST));
        SpellEmitterBlockEntity e = (SpellEmitterBlockEntity) h.getBlockEntity(pos, SpellEmitterBlockEntity.class);
        e.setPage(SpellPages.inscribed(PageTier.CRYSTAL, forbidden("禁", 10), null), null);
        e.edit(e.page(), SpecialNodes.EmitterMode.FULL, 1, h.makeMockPlayer(GameType.CREATIVE));
        disable(h, FORBIDDEN);
        e.receiveMana(200);
        h.startSequence()
                .thenIdle(40)
                .thenExecute(() -> {
                    h.assertTrue(e.spell() == null && e.injected() < 1e-6, "it charged a disabled spell: " + e.injected());
                    near(h, e.mana(), 200, "its store");
                    h.assertTrue(RAN.get() == 0 && SpellPages.isInscribed(e.page()), "it cast, or its page changed");
                    lift();
                })
                .thenWaitUntil(() -> h.assertTrue(RAN.get() > 0, "lifted, it should cast"))
                .thenSucceed();
    }

    /** A lifeform reads a disabled page as no page: it does not cast it. */
    static void lifeformSkips(GameTestHelper h) {
        ServerPlayer p = player(h, 1000);
        FamiliarGameTests.forceAround(h, 1);
        SpellInstance summon = Casting.cast(p, Casting.compile("(spell :mana 300 (summon mana_lifeform :at (pos-of caster)))"), null, null);
        h.assertTrue(summon != null && !summon.dead, "no lifeform");
        ManaLifeform lf = (ManaLifeform) dev.logos.runtime.Familiars.latest(p, null);
        lf.core.setItem(0, SpellPages.write(new ItemStack(LogosMod.SPELL_PAGE.get()), forbidden("禁", 10), null));
        h.assertTrue(lf.spellIn(0) != null, "the page should be read before anything is disabled");
        RAN.set(0);
        disable(h, FORBIDDEN);
        double before = lf.mana();
        h.assertTrue(lf.spellIn(0) == null && !lf.castSlot(0, null), "it cast a disabled page");
        near(h, lf.mana(), before, "its pool");
        h.assertTrue(RAN.get() == 0, "the disabled rune ran");
        h.succeed();
    }

    /** Another spell's tree run inside a running one is checked rune by rune: the disabled one ends it. */
    static void nestedAst(GameTestHelper h) {
        ServerPlayer p = player(h, 1000);
        RAN.set(0);
        disable(h, FORBIDDEN);
        SpellInstance inst = Casting.cast(p, Casting.compile("(spell :mana 10 (" + NEST + "))"), null, null);
        h.assertTrue(inst != null && inst.dead && "logos.spell.end.disabled_rune".equals(inst.endKey()), "ended as " + (inst == null ? null : inst.endKey()));
        h.assertTrue(RAN.get() == 0, "the disabled rune ran inside another spell");
        h.succeed();
    }

    /** Refused at the moment of release (disabled while it charged): the page is not burnt, the pool or the staff gets it back. */
    static void launchNoBurn(GameTestHelper h) {
        ServerPlayer p = player(h, 100);
        RAN.set(0);
        ItemStack wand = new ItemStack(LogosMod.WOOD_WANDS.getFirst().get());
        wand.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(SpellPages.inscribed(PageTier.BASIC, forbidden("焚", 200), null))));
        p.setItemInHand(InteractionHand.MAIN_HAND, wand);
        SpellBag.Entry entry = SpellBag.selected(p, wand);
        disable(h, FORBIDDEN);
        Casting.Injection burns = new Casting.Injection(100, true, 2);
        SpellInstance inst = Casting.launch(p, entry, burns, null, null, true);
        h.assertTrue(inst.dead && inst.refused(), "it was started");
        h.assertTrue(SpellPages.isInscribed(SpellBag.selected(p, wand).page()), "the page was burnt");
        near(h, PlayerMagic.of(p).mana, 200, "the injection goes back to the pool");
        ItemStack staff = new ItemStack(LogosMod.WOOD_STAFFS.getFirst().get());
        StaffItem.store(staff, 20);
        Casting.launch(p, entry, new Casting.Injection(50, false, 1), null, null, true, m -> StaffItem.store(staff, StaffItem.stored(staff) + m));
        near(h, StaffItem.stored(staff), 70, "a staff's injection goes back into the staff");
        h.assertTrue(RAN.get() == 0, "the disabled rune ran");
        h.succeed();
    }

    // ---- dimensions ----

    /**
     * A disabled dimension is never reached, visited or not: in-dimension may not name it (the spell is refused), and
     * blink carries no one there by an anchor; the visit is still recorded, and it works again once lifted.
     */
    static void dimensionsUnreachable(GameTestHelper h) {
        ServerPlayer p = player(h, 1000);
        ServerLevel end = h.getLevel().getServer().getLevel(Level.END);
        h.assertTrue(end != null, "no end on the test server");
        Attunement.visit(p, Level.END);
        p.getInventory().add(new ItemStack(LogosMod.ANCHOR_NAIL.get()));
        h.assertTrue(Anchors.set(p, "gate", end, new Vec3(0.5, 80, 0.5)) == null, "no anchor in the end");
        disable(h, List.of(), List.of("the_end"));
        h.assertTrue(!Attunement.reaches(p, end) && Attunement.of(p).visited(Level.END), "a visited disabled dimension should not be reached, and the visit kept");
        h.assertTrue(Casting.cast(p, Casting.compile("(spell :mana 50 (blink (in-dimension @the_end)))"), null, null) == null
                && PlayerMagic.of(p).mana == 1000, "naming the end should be refused before paying");
        SpellInstance blink = Casting.cast(p, Casting.compile("(spell :mana 50 (blink ^gate))"), null, null);
        h.assertTrue(blink != null && blink.dead && "logos.spell.end.disabled_dimension".equals(blink.endKey()), "blink by anchor ended as " + (blink == null ? null : blink.endKey()));
        h.assertTrue(p.level() == h.getLevel(), "the caster went to the end");
        lift();
        h.assertTrue(Attunement.reaches(p, end), "lifted, the visit should count again");
        h.succeed();
    }

    /** What the server disabled rides to the player with their knowledge. */
    static void syncCodec(GameTestHelper h) {
        ServerPlayer p = player(h, 0);
        disable(h, List.of(FORBIDDEN, "gametest:b"), List.of("the_end"));
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), h.getLevel().registryAccess());
        RuneKnowledge.STREAM_CODEC.encode(buf, RuneKnowledge.of(p));
        RuneKnowledge read = RuneKnowledge.STREAM_CODEC.decode(buf);
        h.assertTrue(read.disabled().equals(List.copyOf(DisabledRunes.server())), "sent " + read.disabled() + ", the server has " + DisabledRunes.server());
        h.succeed();
    }

    /** Disabling incarnate ends an incarnation already going: on reload, and when its player logs in. */
    static void endsIncarnation(GameTestHelper h) {
        ServerPlayer p = player(h, 1000);
        p.setGameMode(GameType.CREATIVE); // no kills needed to take a form
        h.assertTrue(Incarnation.start(p, EntityType.ZOMBIE, 60) && Incarnation.active(p), "the incarnation did not start");
        disable(h, "incarnate");
        DisabledRunes.endDisabledStates(p);
        h.assertTrue(!Incarnation.active(p), "the incarnation went on");
        h.succeed();
    }
}
