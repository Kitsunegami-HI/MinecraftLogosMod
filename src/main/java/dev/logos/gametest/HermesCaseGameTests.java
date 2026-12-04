package dev.logos.gametest;

import java.util.List;
import java.util.function.IntSupplier;

import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;

import dev.logos.LogosMod;
import dev.logos.alchemy.Process;
import dev.logos.alchemy.ProcessCard;
import dev.logos.block.AlchemyTableBlockEntity;
import dev.logos.block.HermesCaseBlock;
import dev.logos.block.HermesCaseBlockEntity;
import dev.logos.block.HermesCaseContents;
import dev.logos.block.HermesCaseItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import dev.logos.port.Capabilities;
import dev.logos.port.ResourceHandler;
import dev.logos.port.ItemResource;
import dev.logos.port.ResourceHandlerSlot;
import dev.logos.port.Transaction;

/**
 * In-world tests of the Hermes case: its compartments and general slots, clicks on its screen, a hopper under it,
 * keeping its contents (broken, blown up, not burnt, destroyed as an item), the case in hand, and the alchemy table beside it.
 */
final class HermesCaseGameTests {
    private HermesCaseGameTests() {}

    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private static HermesCaseBlockEntity placeCase(GameTestHelper h, BlockPos at) {
        h.setBlock(at, LogosMod.HERMES_CASE.get());
        return (HermesCaseBlockEntity) h.getBlockEntity(at);
    }

    private static int compartment(Item item) {
        return HermesCaseContents.compartmentItems().indexOf(item);
    }

    /** Puts {@code amount} of {@code item} in at {@code slot} (or wherever it goes, for -1) and answers how much went in. */
    private static int put(ResourceHandler<ItemResource> handler, int slot, Item item, int amount) {
        try (Transaction tx = Transaction.openRoot()) {
            int in = slot < 0 ? handler.insert(ItemResource.of(item), amount, tx) : handler.insert(slot, ItemResource.of(item), amount, tx);
            tx.commit();
            return in;
        }
    }

    private static int count(ResourceHandler<ItemResource> handler, Item item) {
        int n = 0;
        for (int i = 0; i < handler.size(); i++) if (handler.getResource(i).is(item)) n += handler.getAmountAsInt(i);
        return n;
    }

    /** A compartment takes only its own item, sixteen stacks of it; put in without a slot, the item goes to its compartment first. */
    static void compartmentsTakeTheirOwn(GameTestHelper h) {
        placeCase(h, AT);
        ResourceHandler<ItemResource> box = h.getLevel().getCapability(Capabilities.Item.BLOCK, h.absolutePos(AT), null);
        h.assertTrue(box != null, "the case has no item handler");
        int mercury = compartment(LogosMod.PHILOSOPHERS_MERCURY.get()), saltpeter = compartment(LogosMod.SALTPETER.get());
        h.assertTrue(mercury >= 0 && saltpeter >= 0 && compartment(LogosMod.HERMES_CASE_ITEM.get()) < 0, "the compartments are wrong");
        h.assertTrue(put(box, mercury, LogosMod.PHILOSOPHERS_MERCURY.get(), 300) == 256, "philosophers' mercury (stacks of 16) took 256");
        h.assertTrue(put(box, mercury, Items.DIRT, 1) == 0, "dirt went into a compartment");
        h.assertTrue(put(box, -1, LogosMod.SALTPETER.get(), 1500) == 1500, "1500 saltpeter did not go in");
        h.assertTrue(box.getAmountAsInt(saltpeter) == 1024, "the saltpeter compartment holds " + box.getAmountAsInt(saltpeter) + " of 1024");
        h.assertTrue(box.getResource(HermesCaseContents.firstGeneral()).is(LogosMod.SALTPETER.get())
                && box.getAmountAsInt(HermesCaseContents.firstGeneral()) == 476, "the rest did not go to the first general slot");
        h.succeed();
    }

    /** A general slot takes sixteen stacks of anything, but not a case or a shulker box. */
    static void generalTakesMostThings(GameTestHelper h) {
        HermesCaseBlockEntity box = placeCase(h, AT);
        int slot = HermesCaseContents.firstGeneral();
        h.assertTrue(put(box.storage(), slot, Items.COBBLESTONE, 2000) == 1024, "cobblestone did not fill a slot to 1024");
        h.assertTrue(put(box.storage(), slot + 1, Items.DIAMOND_SWORD, 20) == 16, "swords (which do not stack) did not fill a slot to 16");
        h.assertTrue(put(box.storage(), slot + 2, Items.SHULKER_BOX, 1) == 0, "a shulker box went in");
        h.assertTrue(put(box.storage(), slot + 2, LogosMod.HERMES_CASE_ITEM.get(), 1) == 0, "a case went into a case");
        h.assertTrue(put(box.storage(), -1, LogosMod.HERMES_CASE_ITEM.get(), 1) == 0, "a case went into a case without a slot");
        h.succeed();
    }

    /** A hopper under the case draws out what it holds, from the compartments too. */
    static void feedsAHopper(GameTestHelper h) {
        HermesCaseBlockEntity box = placeCase(h, AT);
        h.setBlock(AT.below(), Blocks.HOPPER);
        put(box.storage(), -1, LogosMod.SALTPETER.get(), 3);
        h.succeedWhen(() -> h.assertTrue(count(box.storage(), LogosMod.SALTPETER.get()) == 0
                && ((HopperBlockEntity) h.getBlockEntity(AT.below())).countItem(LogosMod.SALTPETER.get()) == 3, "the hopper has not drawn the saltpeter out"));
    }

    /**
     * Broken, the case drops itself with all it holds, counts beyond vanilla's included, and placed again it holds them
     * still. Its old slots then hold and take nothing: a screen left open on them (as one is when another case is set
     * down in its place) cannot reach what went with the case.
     */
    static void keepsContentsWhenBroken(GameTestHelper h) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) h.setBlock(x, 1, z, Blocks.STONE);
        HermesCaseBlockEntity box = placeCase(h, AT);
        put(box.storage(), -1, LogosMod.SALTPETER.get(), 700);
        put(box.storage(), -1, Items.COBBLESTONE, 300);
        BlockPos pos = h.absolutePos(AT);
        h.getLevel().destroyBlock(pos, true);
        h.assertTrue(count(box.storage(), LogosMod.SALTPETER.get()) == 0 && put(box.storage(), -1, Items.COBBLESTONE, 1) == 0,
                "the broken case's slots still hold or take things");
        List<ItemEntity> drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3), e -> e.getItem().is(LogosMod.HERMES_CASE_ITEM.get()));
        h.assertTrue(drops.size() == 1, "the case dropped " + drops.size() + " cases");
        ItemStack dropped = drops.getFirst().getItem();
        HermesCaseContents carried = dropped.get(LogosMod.CASE_CONTENTS.get());
        h.assertTrue(carried != null && carried.get(compartment(LogosMod.SALTPETER.get())).amount() == 700, "the dropped case holds " + carried);
        // The way it is saved (a player's inventory, a chest) keeps counts above 99.
        var ops = h.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        ItemStack reloaded = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, dropped).getOrThrow()).getOrThrow();
        h.assertTrue(carried.equals(reloaded.get(LogosMod.CASE_CONTENTS.get())), "saving lost what the case holds");

        @SuppressWarnings("removal")
        ServerPlayer p = MockPlayers.inLevel(h);
        p.setItemInHand(InteractionHand.MAIN_HAND, reloaded);
        BlockPos floor = h.absolutePos(new BlockPos(1, 1, 1));
        reloaded.getItem().useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false)));
        h.assertTrue(h.getBlockState(new BlockPos(1, 2, 1)).getBlock() instanceof HermesCaseBlock, "the case was not placed again");
        var again = ((HermesCaseBlockEntity) h.getBlockEntity(new BlockPos(1, 2, 1))).storage();
        h.assertTrue(count(again, LogosMod.SALTPETER.get()) == 700 && count(again, Items.COBBLESTONE) == 300, "the placed case holds "
                + count(again, LogosMod.SALTPETER.get()) + " saltpeter and " + count(again, Items.COBBLESTONE) + " cobblestone");
        h.succeed();
    }

    /** Blown up, even by a creeper whose blast lets most drops decay, the case drops itself with what it holds, as a shulker box does. */
    static void survivesExplosions(GameTestHelper h) {
        HermesCaseBlockEntity box = placeCase(h, AT);
        put(box.storage(), -1, LogosMod.SALTPETER.get(), 700);
        // A blast this wide would let one drop in a thousand survive its decay.
        LootParams.Builder blast = new LootParams.Builder(h.getLevel()).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(h.absolutePos(AT)))
                .withParameter(LootContextParams.TOOL, ItemStack.EMPTY).withParameter(LootContextParams.BLOCK_ENTITY, box)
                .withParameter(LootContextParams.EXPLOSION_RADIUS, 1000f);
        List<ItemStack> drops = h.getBlockState(AT).getDrops(blast);
        h.assertTrue(drops.size() == 1 && box.contents().equals(drops.getFirst().get(LogosMod.CASE_CONTENTS.get())), "the blown-up case dropped " + drops);
        h.succeed();
    }

    /**
     * Lava does not burn the case, as it does not burn netherite. Destroyed as an item another way (blown up,
     * say), the case spills what it held in ordinary stacks, no more and no less.
     */
    static void spillsWhenDestroyed(GameTestHelper h) {
        ItemStack held = new ItemStack(LogosMod.HERMES_CASE_ITEM.get());
        held.set(LogosMod.CASE_CONTENTS.get(), HermesCaseContents.EMPTY
                .with(compartment(LogosMod.SALTPETER.get()), ItemResource.of(LogosMod.SALTPETER.get()), 130)
                .with(HermesCaseContents.firstGeneral(), ItemResource.of(Items.DIAMOND_SWORD), 3));
        Vec3 at = h.absoluteVec(Vec3.atCenterOf(AT));
        ItemEntity dropped = new ItemEntity(h.getLevel(), at.x, at.y, at.z, held);
        h.getLevel().addFreshEntity(dropped);
        dropped.hurt(h.getLevel().damageSources().lava(), 100);
        h.assertTrue(!dropped.isRemoved() && dropped.getItem().has(LogosMod.CASE_CONTENTS.get()), "the case burnt in lava");
        dropped.hurt(h.getLevel().damageSources().explosion(null, null), 100);
        h.assertTrue(dropped.isRemoved(), "the case was not blown up");
        List<ItemStack> spilled = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(AT)).inflate(2), ItemEntity::isAlive)
                .stream().map(ItemEntity::getItem).toList();
        h.assertTrue(spilled.stream().allMatch(s -> s.getCount() <= s.getMaxStackSize()), "it spilled oversized stacks: " + spilled);
        int saltpeter = spilled.stream().filter(s -> s.is(LogosMod.SALTPETER.get())).mapToInt(ItemStack::getCount).sum();
        int swords = spilled.stream().filter(s -> s.is(Items.DIAMOND_SWORD)).mapToInt(ItemStack::getCount).sum();
        h.assertTrue(saltpeter == 130 && swords == 3, "it spilled " + saltpeter + " saltpeter of 130 and " + swords + " swords of 3");
        h.succeed();
    }

    /** The case's screen as the server builds it for {@code p}, clicked here the way a client's clicks arrive. */
    private static AbstractContainerMenu screen(GameTestHelper h, ServerPlayer p, BlockPos at) {
        BlockPos pos = h.absolutePos(at);
        AbstractContainerMenu menu = new BlockUIMenuType.BlockUIHolder(LogosMod.HERMES_CASE.get(), p, pos, h.getLevel().getBlockState(pos))
                .createMenu(1, p.getInventory(), p);
        p.containerMenu = menu;
        return menu;
    }

    /** The screen's slot showing the case's slot {@code index}. */
    private static int slotFor(AbstractContainerMenu menu, int index) {
        for (Slot slot : menu.slots) if (slot instanceof ResourceHandlerSlot shown && shown.getSlotIndex() == index) return slot.index;
        throw new IllegalArgumentException("no slot shows the case's slot " + index);
    }

    /**
     * Clicked, a slot holding more than a hand can gives one stack at a time (picked up, or by a number key onto an
     * empty hotbar slot), a drag splits a stack across slots, and nothing is made or lost. A bundle in a slot is neither
     * emptied nor filled where it lies: the click would change only a copy of it.
     */
    static void clicksKeepCounts(GameTestHelper h) {
        HermesCaseBlockEntity box = placeCase(h, AT);
        @SuppressWarnings("removal")
        ServerPlayer p = MockPlayers.inLevel(h);
        // The number key below swaps into an empty first hotbar slot; Touhou Little Maid hands a new player a smart slab there.
        p.getInventory().clearContent();
        int g = HermesCaseContents.firstGeneral();
        box.storage().set(g, ItemResource.of(Items.COBBLESTONE), 1024);
        AbstractContainerMenu menu = screen(h, p, AT);
        IntSupplier cobblestone = () -> count(box.storage(), Items.COBBLESTONE) + p.getInventory().countItem(Items.COBBLESTONE)
                + (menu.getCarried().is(Items.COBBLESTONE) ? menu.getCarried().getCount() : 0);
        menu.clicked(slotFor(menu, g), 0, ClickType.PICKUP, p);
        h.assertTrue(menu.getCarried().getCount() == 64 && box.storage().getAmountAsInt(g) == 960, "a click took " + menu.getCarried().getCount());
        menu.clicked(-999, AbstractContainerMenu.getQuickcraftMask(0, 0), ClickType.QUICK_CRAFT, p);
        for (int i = 1; i <= 2; i++) menu.clicked(slotFor(menu, g + i), AbstractContainerMenu.getQuickcraftMask(1, 0), ClickType.QUICK_CRAFT, p);
        menu.clicked(-999, AbstractContainerMenu.getQuickcraftMask(2, 0), ClickType.QUICK_CRAFT, p);
        h.assertTrue(menu.getCarried().isEmpty() && box.storage().getAmountAsInt(g + 1) == 32 && box.storage().getAmountAsInt(g + 2) == 32,
                "a drag over two slots left " + box.storage().getAmountAsInt(g + 1) + " and " + box.storage().getAmountAsInt(g + 2));
        menu.clicked(slotFor(menu, g), 0, ClickType.SWAP, p);
        h.assertTrue(p.getInventory().getItem(0).getCount() == 64 && box.storage().getAmountAsInt(g) == 896, "the number key took " + p.getInventory().getItem(0).getCount());
        h.assertTrue(cobblestone.getAsInt() == 1024, "the clicks left " + cobblestone.getAsInt() + " cobblestone of 1024");

        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStack(Items.DIAMOND, 10))));
        box.storage().set(g + 3, ItemResource.of(bundle), 1);
        // 1.21.1: where a bundle may not change, a click on it is an ordinary click, so a right-click picks it up whole.
        menu.clicked(slotFor(menu, g + 3), 1, ClickType.PICKUP, p);
        BundleContents taken = menu.getCarried().get(DataComponents.BUNDLE_CONTENTS);
        h.assertTrue(menu.getCarried().isEmpty() || taken != null && taken.itemCopyStream().mapToInt(ItemStack::getCount).sum() == 10,
                "a right-click took " + menu.getCarried() + " out of the bundle in the case");
        // 1.21.1 fills a bundle with a right-click (26.1 with a left one): neither may swallow the stack into a copy. Where
        // the bundle may not change the click swaps the two, and nothing is lost.
        for (int button : new int[] {1, 0}) {
            box.storage().set(g + 3, ItemResource.of(bundle), 1);
            menu.setCarried(new ItemStack(Items.EMERALD, 16));
            menu.clicked(slotFor(menu, g + 3), button, ClickType.PICKUP, p);
            int emeralds = count(box.storage(), Items.EMERALD) + p.getInventory().countItem(Items.EMERALD)
                    + (menu.getCarried().is(Items.EMERALD) ? menu.getCarried().getCount() : 0);
            h.assertTrue(emeralds == 16, "a click put emeralds into the bundle in the case, where they were lost");
            ItemStack held = menu.getCarried().is(Items.BUNDLE) ? menu.getCarried() : box.storage().getResource(g + 3).toStack();
            BundleContents kept = held.get(DataComponents.BUNDLE_CONTENTS);
            h.assertTrue(kept != null && kept.itemCopyStream().mapToInt(ItemStack::getCount).sum() == 10, "the bundle in the case holds " + kept);
        }
        menu.setCarried(ItemStack.EMPTY);
        p.containerMenu = p.inventoryMenu;
        h.succeed();
    }

    /** Held, the case's slots write onto the very stack in hand; once the case leaves the hand, the handler holds and takes nothing. */
    static void heldWritesTheItem(GameTestHelper h) {
        @SuppressWarnings("removal")
        ServerPlayer p = MockPlayers.inLevel(h);
        ItemStack held = new ItemStack(LogosMod.HERMES_CASE_ITEM.get());
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        HermesCaseItem.Held box = HermesCaseItem.held(p, p.getInventory().selected);
        int saltpeter = compartment(LogosMod.SALTPETER.get());
        h.assertTrue(put(box, saltpeter, LogosMod.SALTPETER.get(), 300) == 300, "the held case refused saltpeter");
        h.assertTrue(p.getMainHandItem() == held, "the stack in hand was replaced, which closes its open screen");
        HermesCaseContents carried = held.get(LogosMod.CASE_CONTENTS.get());
        h.assertTrue(carried != null && carried.get(saltpeter).amount() == 300, "the case in hand holds " + carried);
        box.set(saltpeter, ItemResource.of(LogosMod.SALTPETER.get()), 120);
        h.assertTrue(held.get(LogosMod.CASE_CONTENTS.get()).get(saltpeter).amount() == 120, "setting a slot did not reach the case in hand");

        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
        h.assertTrue(put(box, -1, Items.DIRT, 1) == 0 && box.getResource(saltpeter).isEmpty(), "the handler still works with the case gone from the hand");
        h.assertTrue(held.get(LogosMod.CASE_CONTENTS.get()).get(saltpeter).amount() == 120, "the case lost its saltpeter on leaving the hand");
        h.succeed();
    }

    /** Sneaking, using the case at a block opens it rather than setting it down; plainly, it is set down facing the player. */
    static void sneakingOpensInsteadOfPlacing(GameTestHelper h) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) h.setBlock(x, 1, z, Blocks.STONE);
        @SuppressWarnings("removal")
        ServerPlayer p = MockPlayers.inLevel(h);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(LogosMod.HERMES_CASE_ITEM.get()));
        BlockPos floor = h.absolutePos(new BlockPos(2, 1, 2));
        UseOnContext use = new UseOnContext(p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false));
        p.setShiftKeyDown(true);
        try {
            LogosMod.HERMES_CASE_ITEM.get().useOn(use);
        } catch (UnsupportedOperationException e) {
            // A mock player's connection refuses the packet that shows the screen: the screen was built and opened.
        }
        h.assertTrue(h.getBlockState(AT).isAir(), "sneaking set the case down");
        p.setShiftKeyDown(false);
        h.assertTrue(LogosMod.HERMES_CASE_ITEM.get().useOn(use).consumesAction(), "the case was not set down");
        h.assertTrue(h.getBlockState(AT).getValue(HermesCaseBlock.FACING) == p.getDirection().getOpposite(), "the case does not face the player");
        h.succeed();
    }

    /** Beside an alchemy table, the case is storage for its cards (designated materials are taken from it) and their products go on into it. */
    static void feedsTheAlchemyTable(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        BlockPos beside = AlchemyGameTests.MAIN.west();
        HermesCaseBlockEntity box = placeCase(h, beside);
        put(box.storage(), -1, Items.SUGAR, 2);
        put(box.storage(), -1, Items.BROWN_MUSHROOM, 2);
        put(box.storage(), -1, Items.WHEAT, 2);
        table.setMana(10);
        ProcessCard card = table.addCard(Process.FERMENT);
        card.designate(0, Items.SUGAR);
        card.designate(1, Items.BROWN_MUSHROOM);
        card.designate(2, Items.WHEAT);
        card.setRoute(LogosMod.STARTER_CULTURE.get(), ProcessCard.PRODUCTS);
        // In hand, a case is set down against the table rather than opening it.
        ItemStack held = new ItemStack(LogosMod.HERMES_CASE_ITEM.get());
        @SuppressWarnings("removal")
        ServerPlayer p = MockPlayers.inLevel(h);
        BlockPos main = h.absolutePos(AlchemyGameTests.MAIN);
        h.assertTrue(h.getBlockState(AlchemyGameTests.MAIN).useItemOn(held, h.getLevel(), p, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(main), Direction.NORTH, main, false)) == ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION, "a case in hand opened the table");
        h.succeedWhen(() -> {
            int made = box.storage().getAmountAsInt(compartment(LogosMod.STARTER_CULTURE.get()));
            h.assertTrue(made == 6, "the case's starter culture compartment holds " + made + " of 6");
            h.assertTrue(count(box.storage(), Items.SUGAR) + count(box.storage(), Items.WHEAT) + count(box.storage(), Items.BROWN_MUSHROOM) == 0,
                    "the materials in the case were not used");
            h.assertTrue(count(table.productArea(), LogosMod.STARTER_CULTURE.get()) == 0, "products stayed in the table");
            h.assertTrue(table.mana() == 8, "two crafts left " + table.mana() + " mana");
        });
    }
}
