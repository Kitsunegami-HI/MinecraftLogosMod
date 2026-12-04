package dev.logos.gametest;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import dev.logos.LogosMod;
import dev.logos.item.PageContainer;
import dev.logos.item.SpellPages;
import dev.logos.item.StaffItem;
import dev.logos.lang.Category;
import dev.logos.lang.Element;
import dev.logos.lang.Runes;
import dev.logos.lang.Shade;
import dev.logos.lang.Status;
import dev.logos.lang.Type;
import dev.logos.net.ChargePayload;
import dev.logos.runtime.Charging;
import dev.logos.runtime.FreeManaEntity;
import dev.logos.runtime.ManaReserve;
import dev.logos.runtime.PlayerMagic;
import dev.logos.runtime.StaffCharging;
import dev.logos.runtime.StatusData;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * In-world tests for wand charging: mana flows in while right-click is held, and casts only once full.
 * A staff fills ahead of time instead, and casts at once from what it holds.
 */
final class ChargingGameTests {
    /** 100 asked of a crystal page (holds 150); marking the caster costs 1 of it. */
    private static final String MARK = "(spell :name \"蓄\" :mana 100 (mark caster #charged))";
    /** Another mod's shade of arcane, and a rune of that mod that counts as arcane drawn in it. */
    static final String GOLD = "gametest:gold", HALLOW = "gametest-hallow";

    static {
        if (Shade.get(GOLD) == null) Shade.register(GOLD, Element.ARCANE, 0xFFF4D0, 0xFFC234, 0xB07A10);
        if (Runes.get(HALLOW) == null) {
            Runes.external(HALLOW, Category.EFFECT, Type.ACTION).unlearned().element(n -> Element.ARCANE).shade(n -> GOLD)
                    .doc("世界内测试用的、带色调的外部符文。").exec((n, c) -> null);
        }
    }

    private ChargingGameTests() {}

    /** A player with 1000 of 1000 mana and an oak wand (flow 40, surge 20) holding {@code src} on a crystal page. */
    private static ServerPlayer caster(GameTestHelper h, String src) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(x, 1, z, Blocks.STONE);
        @SuppressWarnings("removal")
        ServerPlayer p = MockPlayers.inLevel(h);
        Vec3 pos = h.absoluteVec(new Vec3(4.5, 2, 4.5));
        p.moveTo(pos.x, pos.y, pos.z, 0, 0);
        PlayerMagic m = PlayerMagic.of(p);
        m.baseMaxMana = m.mana = 1000;
        m.trace = false;
        ItemStack wand = new ItemStack(LogosMod.WOOD_WANDS.getFirst().get());
        wand.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                SpellPages.inscribed(dev.logos.item.PageTier.CRYSTAL, src, null))));
        p.setItemInHand(InteractionHand.MAIN_HAND, wand);
        return p;
    }

    private static ItemStack wand(ServerPlayer p) {
        return p.getMainHandItem();
    }

    /** Presses right-click; true if charging started. */
    private static boolean press(GameTestHelper h, ServerPlayer p) {
        return wand(p).getItem().use(h.getLevel(), p, InteractionHand.MAIN_HAND).getResult() == InteractionResult.CONSUME && p.isUsingItem();
    }

    private static void hold(GameTestHelper h, ServerPlayer p, int ticks) {
        for (int i = 0; i < ticks; i++) wand(p).getItem().onUseTick(h.getLevel(), p, wand(p), p.getUseItemRemainingTicks());
    }

    private static double freeManaNear(GameTestHelper h, ServerPlayer p) {
        return h.getLevel().getEntitiesOfClass(FreeManaEntity.class, new AABB(p.position(), p.position()).inflate(8))
                .stream().mapToDouble(FreeManaEntity::amount).sum();
    }

    private static void near(GameTestHelper h, double actual, double expected, String what) {
        h.assertTrue(Math.abs(actual - expected) < 1e-6, what + ": expected " + expected + ", got " + actual);
    }

    /**
     * 100 mana on an oak wand with a full 1000 pool (surge 20 × 2): √(40² + 2·40·100) − 40 over 40 = 1.45 s, 29 ticks.
     * The pool drains as it charges, letting go before full casts nothing, and once full it casts on release.
     */
    static void chargesThenCasts(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        int ticks = Charging.ticks(100, 40, 40);
        h.assertTrue(ticks == 29, "100 mana should take 29 ticks, not " + ticks);
        h.assertTrue(press(h, p), "charging did not start");
        hold(h, p, ticks - 1);
        var c = Charging.of(p);
        h.assertTrue(c != null && !c.full() && c.ticks == ticks, "the charge should be one tick short of full");
        near(h, PlayerMagic.of(p).mana, 1000 - c.injected, "the pool pays what was injected");
        hold(h, p, 1);
        h.assertTrue(c.full(), "the charge should be full");
        near(h, PlayerMagic.of(p).mana, 900, "a full charge paid all 100");
        hold(h, p, 40);
        near(h, PlayerMagic.of(p).mana, 900, "holding a full charge costs nothing more");
        h.assertTrue(StatusData.stacks(p, new Status("#charged")) == 0, "nothing is cast before release");
        p.releaseUsingItem();
        h.assertTrue(StatusData.stacks(p, new Status("#charged")) == 1, "releasing a full charge casts");
        h.assertTrue(Charging.of(p) == null, "a cast charge is spent");
        h.succeed();
    }

    /** Letting go early casts nothing and sets every injected point free beside the player. */
    static void earlyReleaseRefunds(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        h.assertTrue(press(h, p), "charging did not start");
        hold(h, p, 10);
        double injected = Charging.of(p).injected;
        h.assertTrue(injected > 0 && injected < 100, "ten ticks should inject part of it, got " + injected);
        p.releaseUsingItem();
        h.assertTrue(StatusData.stacks(p, new Status("#charged")) == 0, "an unfinished charge must not cast");
        h.assertTrue(Charging.of(p) == null, "the charge should be gone");
        near(h, freeManaNear(h, p), injected, "free mana set loose");
        near(h, PlayerMagic.of(p).mana, 1000 - injected, "the pool is not refunded directly");
        h.succeed();
    }

    /** Without the mana to fill it, a charge does not start. */
    static void refusesWhatItCannotFill(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        PlayerMagic.of(p).mana = 99;
        h.assertFalse(press(h, p), "a charge started with 99 of 100 mana");
        near(h, PlayerMagic.of(p).mana, 99, "a refused charge takes nothing");
        h.succeed();
    }

    /**
     * A wand in the off hand (beside a sword) charges as fast as in the main hand, its own flow and surge counting
     * though they are main-hand attributes, and casts on release.
     */
    static void castsFromOffHand(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        ItemStack w = wand(p);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
        p.setItemInHand(InteractionHand.OFF_HAND, w);
        h.assertTrue(w.getItem().use(h.getLevel(), p, InteractionHand.OFF_HAND).getResult() == InteractionResult.CONSUME && p.isUsingItem()
                && p.getUsedItemHand() == InteractionHand.OFF_HAND, "an off-hand wand did not start charging");
        var c = Charging.of(p);
        h.assertTrue(c != null && c.ticks == 29, "an off-hand charge of 100 should take 29 ticks like a main-hand one");
        for (int i = 0; i < c.ticks; i++) w.getItem().onUseTick(h.getLevel(), p, w, p.getUseItemRemainingTicks());
        h.assertTrue(c.full(), "the off-hand charge should be full");
        p.releaseUsingItem();
        h.assertTrue(StatusData.stacks(p, new Status("#charged")) == 1, "releasing a full off-hand charge casts");
        h.succeed();
    }

    /** Choosing another spell on the wheel mid-charge stops the charge and frees its mana. */
    static void switchingSpellCancels(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        ItemStack w = wand(p);
        w.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                SpellPages.inscribed(dev.logos.item.PageTier.CRYSTAL, MARK, null),
                SpellPages.inscribed(dev.logos.item.PageTier.CRYSTAL, "(spell :name \"另\" :mana 10 (mark caster #other))", null))));
        h.assertTrue(press(h, p), "charging did not start");
        hold(h, p, 10);
        double injected = Charging.of(p).injected;
        w.set(LogosMod.SELECTED.get(), 1);
        hold(h, p, 1);
        h.assertTrue(Charging.of(p) == null && !p.isUsingItem(), "switching spell should stop the charge");
        near(h, freeManaNear(h, p), injected, "free mana set loose");
        h.succeed();
    }

    /** Pages still cap the injection: a basic page charges only its 50, however much the spell asks. */
    static void pageCapsCharge(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        wand(p).set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(SpellPages.inscribed(MARK, null))));
        h.assertTrue(press(h, p), "charging did not start");
        hold(h, p, 200);
        var c = Charging.of(p);
        near(h, c.in.mana(), 50, "the basic page's capacity");
        near(h, PlayerMagic.of(p).mana, 950, "only the page's 50 was drawn");
        h.succeed();
    }

    /** A charge looks like its spell by the rules forms are drawn by (ignite is fire, heal is life, nothing is arcane); tiers go by injection. */
    static void chargeLooks(GameTestHelper h) {
        h.assertTrue(look("(spell :mana 50 (ignite (enemies :radius 4) 3) (damage (enemies :radius 4) minor fire) (damage (enemies :radius 4) minor frost))")
                == dev.logos.lang.Element.FIRE, "an ignite and a fire hit outweigh a frost hit");
        h.assertTrue(look("(spell :mana 50 :players true (heal (players :radius 8) 6))") == dev.logos.lang.Element.LIFE, "a heal should look like life");
        h.assertTrue(look(MARK) == dev.logos.lang.Element.ARCANE, "a mark should look arcane");
        h.assertTrue(Charging.tier(99) == 0 && Charging.tier(100) == 1 && Charging.tier(799) == 1 && Charging.tier(800) == 2
                && Charging.tier(3199) == 2 && Charging.tier(3200) == 3, "tiers break at 100, 800 and 3200");
        h.succeed();
    }

    /** A spell whose rune names a shade of its element charges in it, and clients are told which (the key survives the wire). */
    static void chargeShade(GameTestHelper h) {
        ServerPlayer p = caster(h, "(spell :name \"圣\" :mana 100 (" + HALLOW + ") (mark caster #charged))");
        h.assertTrue(press(h, p), "charging did not start");
        var c = Charging.of(p);
        h.assertTrue(c.element == Element.ARCANE && GOLD.equals(c.shade), "the charge should be arcane in gold, got " + c.element + " " + c.shade);
        for (ChargePayload sent : List.of(new ChargePayload(p.getId(), c.element.ordinal(), c.tier, c.progress(), c.full(), false, Shade.key(c.shade)),
                ChargePayload.released(p.getId(), c.element.ordinal(), c.tier, Shade.key(c.shade)))) {
            ByteBuf buf = Unpooled.buffer();
            ChargePayload.CODEC.encode(buf, sent);
            ChargePayload got = ChargePayload.CODEC.decode(buf);
            h.assertTrue(got.equals(sent) && Shade.of(got.shade(), Element.ARCANE) == Shade.get(GOLD), "the shade should reach clients: " + got);
        }
        hold(h, p, 29);
        p.releaseUsingItem();
        h.assertTrue(StatusData.stacks(p, new Status("#charged")) == 1 && Charging.of(p) == null, "a shaded charge casts as any other");
        h.assertTrue(look(MARK) == Element.ARCANE && dev.logos.runtime.Casting.compile(MARK).shade() == null, "a spell naming no shade has none");
        h.succeed();
    }

    /** {@link #caster}, holding an oak staff (flow 28, surge 14, holds 150) in place of the wand, empty. */
    private static ServerPlayer staffCaster(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        ItemStack staff = new ItemStack(LogosMod.WOOD_STAFFS.getFirst().get());
        staff.set(DataComponents.CONTAINER, wand(p).get(DataComponents.CONTAINER));
        p.setItemInHand(InteractionHand.MAIN_HAND, staff);
        return p;
    }

    private static void fill(ServerPlayer p, int ticks) {
        for (int i = 0; i < ticks; i++) StaffCharging.tick(p);
    }

    /**
     * An empty staff casts nothing. Filled (at the charge rate: 28 + 28·t a second, 42 in the first second) up
     * to its 150 from the pool, it casts at once on right-click, paid from what it holds, until that runs short.
     */
    static void staffFillsThenCasts(GameTestHelper h) {
        ServerPlayer p = staffCaster(h);
        ItemStack staff = wand(p);
        h.assertTrue(staff.getItem().use(h.getLevel(), p, InteractionHand.MAIN_HAND).getResult() == InteractionResult.FAIL, "an empty staff cast");
        StaffCharging.start(p);
        fill(p, 20);
        near(h, StaffCharging.held(p, staff), 42, "a second of filling");
        near(h, PlayerMagic.of(p).mana, 958, "the pool pays what went in");
        fill(p, 200);
        near(h, StaffItem.stored(staff), 150, "a full staff");
        near(h, PlayerMagic.of(p).mana, 850, "filling stops at the staff's capacity");
        StaffCharging.stop(p);
        h.assertTrue(PlayerMagic.of(p).fill == null, "letting go ends the fill");
        near(h, StaffItem.stored(staff), 150, "letting go keeps what went in");
        h.assertTrue(staff.getItem().use(h.getLevel(), p, InteractionHand.MAIN_HAND).getResult() == InteractionResult.CONSUME, "a filled staff did not cast");
        h.assertTrue(StatusData.stacks(p, new Status("#charged")) == 1, "right-click casts at once");
        near(h, StaffItem.stored(staff), 50, "the cast is paid from the staff");
        near(h, PlayerMagic.of(p).mana, 850, "not from the pool");
        p.stopUsingItem();
        h.assertTrue(staff.getItem().use(h.getLevel(), p, InteractionHand.MAIN_HAND).getResult() == InteractionResult.FAIL, "a staff holding 50 cast 100");
        near(h, StaffItem.stored(staff), 50, "a refused cast takes nothing");
        h.succeed();
    }

    /** A staff taken out of the main hand stops filling. */
    static void staffFillNeedsMainHand(GameTestHelper h) {
        ServerPlayer p = staffCaster(h);
        ItemStack staff = wand(p);
        StaffCharging.start(p);
        fill(p, 5);
        double stored = StaffCharging.held(p, staff);
        h.assertTrue(stored > 0, "five ticks should fill some");
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        p.setItemInHand(InteractionHand.OFF_HAND, staff);
        fill(p, 20);
        h.assertTrue(PlayerMagic.of(p).fill == null, "the fill should have stopped");
        near(h, StaffItem.stored(staff), stored, "an off-hand staff takes no more");
        h.assertTrue(staff.getItem().use(h.getLevel(), p, InteractionHand.OFF_HAND).getResult() == InteractionResult.FAIL, "an off-hand staff cast");
        near(h, StaffItem.stored(staff), stored, "a refused off-hand cast spends nothing");
        h.succeed();
    }

    /** Hangs a chant charm in the slot after {@code wand}'s page. */
    private static void chant(ItemStack wand) {
        wand.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                PageContainer.get(wand, 0), new ItemStack(LogosMod.CHANT_CHARM.get()))));
    }

    /** With a chant charm, a wand lets each full charge go by itself and starts the next, until the pool cannot pay one. */
    static void chantRepeatsWandCharge(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        chant(wand(p));
        h.assertTrue(press(h, p), "charging did not start");
        hold(h, p, 29);
        near(h, PlayerMagic.of(p).mana, 900, "the first charge went off once full");
        var next = Charging.of(p);
        h.assertTrue(next != null && next.injected == 0 && p.isUsingItem(), "the next charge should have started");
        hold(h, p, 29);
        near(h, PlayerMagic.of(p).mana, 800, "the second charge went off too");
        PlayerMagic.of(p).mana = 150;
        hold(h, p, 29);
        h.assertTrue(Charging.of(p) == null && !p.isUsingItem(), "with 50 left the next charge cannot start, so the wand is let go");
        near(h, PlayerMagic.of(p).mana, 50, "the third charge was paid and cast");
        h.succeed();
    }

    /** With a chant charm, a held staff casts again every shortest charge time while it holds enough, then is let go. */
    static void chantRepeatsStaffCast(GameTestHelper h) {
        ServerPlayer p = staffCaster(h);
        ItemStack staff = wand(p);
        staff.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                SpellPages.inscribed(dev.logos.item.PageTier.CRYSTAL, "(spell :name \"连\" :mana 20 (mark caster #charged))", null))));
        chant(staff);
        StaffItem.store(staff, 150);
        int every = Math.max(1, dev.logos.LogosConfig.chargeMinTicks());
        h.assertTrue(staff.getItem().use(h.getLevel(), p, InteractionHand.MAIN_HAND).getResult() == InteractionResult.CONSUME, "the first cast failed");
        for (int k = 1; k < every; k++) StaffCharging.repeat(p, staff, k);
        near(h, StaffItem.stored(staff), 130, "nothing more before the shortest charge time");
        for (int k = every; k <= 7 * every; k++) StaffCharging.repeat(p, staff, k);
        near(h, StaffItem.stored(staff), 10, "seven casts of 20 out of 150");
        h.assertTrue(!p.isUsingItem(), "a staff too low for the next cast is let go");
        near(h, PlayerMagic.of(p).mana, 1000, "the pool pays nothing");
        h.succeed();
    }

    /**
     * A {@link ManaReserve} for these tests only: it lends to the players given something ({@link #give}), and only for
     * the very stack in their main hand, so no other test's player ever draws on it. Added the first time a test gives.
     */
    private static final class Lender implements ManaReserve {
        private static final Map<ServerPlayer, double[]> LEFT = Collections.synchronizedMap(new WeakHashMap<>());

        static {
            Charging.addReserve(new Lender());
        }

        /** Lets {@code p} draw up to {@code mana} from it. */
        static void give(ServerPlayer p, double mana) {
            LEFT.put(p, new double[] {mana});
        }

        static double left(ServerPlayer p) {
            return LEFT.get(p)[0];
        }

        @Override
        public double available(ServerPlayer player, ItemStack caster) {
            double[] left = LEFT.get(player);
            return left == null || caster != player.getMainHandItem() ? 0 : left[0];
        }

        @Override
        public double draw(ServerPlayer player, ItemStack caster, double amount) {
            double took = Math.min(amount, available(player, caster));
            if (took > 0) LEFT.get(player)[0] -= took;
            return took;
        }
    }

    /**
     * 60 in the pool and a reserve behind it charge a spell of 100: the pool pays first (nothing is lent in the 20
     * ticks that bring in 59.97), the reserve only the 40 it lacks, and the charge casts on release.
     */
    static void reserveLendsTheShortfall(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        PlayerMagic.of(p).mana = 60;
        Lender.give(p, 1000);
        h.assertTrue(press(h, p), "a charge the pool and the reserve can pay together did not start");
        hold(h, p, 20);
        near(h, Lender.left(p), 1000, "nothing is lent while the pool can pay");
        hold(h, p, 9);
        var c = Charging.of(p);
        h.assertTrue(c != null && c.full(), "the charge should be full");
        near(h, PlayerMagic.of(p).mana, 0, "the pool gave all it had");
        near(h, 1000 - Lender.left(p), 40, "the reserve lent what the pool lacked");
        p.releaseUsingItem();
        h.assertTrue(StatusData.stacks(p, new Status("#charged")) == 1, "releasing a charge the reserve helped pay casts");
        h.succeed();
    }

    /** A reserve counts only as far as it goes: 60 in the pool and 39 to lend do not start a charge of 100, and take nothing; 40 do. */
    static void reserveShortRefuses(GameTestHelper h) {
        ServerPlayer p = caster(h, MARK);
        PlayerMagic.of(p).mana = 60;
        Lender.give(p, 39);
        h.assertFalse(press(h, p), "a charge of 100 started with 60 in the pool and 39 to lend");
        near(h, PlayerMagic.of(p).mana, 60, "a refused charge takes nothing from the pool");
        near(h, Lender.left(p), 39, "nor from the reserve");
        Lender.give(p, 40);
        h.assertTrue(press(h, p), "a charge of 100 did not start with 60 in the pool and 40 to lend");
        h.succeed();
    }

    /** A staff's fill borrows the same way: from 50 in the pool, an oak staff fills to its 150 with 100 lent. */
    static void staffFillBorrows(GameTestHelper h) {
        ServerPlayer p = staffCaster(h);
        ItemStack staff = wand(p);
        PlayerMagic.of(p).mana = 50;
        Lender.give(p, 1000);
        StaffCharging.start(p);
        fill(p, 200);
        near(h, StaffItem.stored(staff), 150, "a full staff");
        near(h, PlayerMagic.of(p).mana, 0, "the pool gave all it had");
        near(h, 1000 - Lender.left(p), 100, "the reserve lent the rest");
        h.succeed();
    }

    private static dev.logos.lang.Element look(String src) {
        return dev.logos.lang.Compiler.inferElement(dev.logos.runtime.Casting.compile(src).body());
    }
}
