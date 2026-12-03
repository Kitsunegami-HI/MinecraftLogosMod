package dev.logos.gametest;

import java.util.List;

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
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

/** In-world tests of the Hermes case: its compartments and general slots, keeping its contents, the case in hand, and the alchemy table beside it. */
final class HermesCaseGameTests {
    private HermesCaseGameTests() {}

    private static final BlockPos AT = new BlockPos(2, 2, 2);

    private static HermesCaseBlockEntity placeCase(GameTestHelper h, BlockPos at) {
        h.setBlock(at, LogosMod.HERMES_CASE.get());
        return (HermesCaseBlockEntity) h.getBlockEntity(at, HermesCaseBlockEntity.class);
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

    /** Broken, the case drops itself with all it holds, counts beyond vanilla's included, and placed again it holds them still. */
    static void keepsContentsWhenBroken(GameTestHelper h) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) h.setBlock(x, 1, z, Blocks.STONE);
        HermesCaseBlockEntity box = placeCase(h, AT);
        put(box.storage(), -1, LogosMod.SALTPETER.get(), 700);
        put(box.storage(), -1, Items.COBBLESTONE, 300);
        BlockPos pos = h.absolutePos(AT);
        h.getLevel().destroyBlock(pos, true);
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
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.setItemInHand(InteractionHand.MAIN_HAND, reloaded);
        BlockPos floor = h.absolutePos(new BlockPos(1, 1, 1));
        reloaded.getItem().useOn(new UseOnContext(p, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false)));
        h.assertTrue(h.getBlockState(new BlockPos(1, 2, 1)).getBlock() instanceof HermesCaseBlock, "the case was not placed again");
        var again = ((HermesCaseBlockEntity) h.getBlockEntity(new BlockPos(1, 2, 1), HermesCaseBlockEntity.class)).storage();
        h.assertTrue(count(again, LogosMod.SALTPETER.get()) == 700 && count(again, Items.COBBLESTONE) == 300, "the placed case holds "
                + count(again, LogosMod.SALTPETER.get()) + " saltpeter and " + count(again, Items.COBBLESTONE) + " cobblestone");
        h.succeed();
    }

    /** Held, the case's slots write onto the very stack in hand; once the case leaves the hand, the handler holds and takes nothing. */
    static void heldWritesTheItem(GameTestHelper h) {
        @SuppressWarnings("removal")
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        ItemStack held = new ItemStack(LogosMod.HERMES_CASE_ITEM.get());
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
        HermesCaseItem.Held box = HermesCaseItem.held(p, InteractionHand.MAIN_HAND);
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
        ServerPlayer p = h.makeMockServerPlayerInLevel();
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
        h.assertTrue(LogosMod.HERMES_CASE_ITEM.get().useOn(use) == InteractionResult.SUCCESS, "the case was not set down");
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
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        BlockPos main = h.absolutePos(AlchemyGameTests.MAIN);
        h.assertTrue(h.getBlockState(AlchemyGameTests.MAIN).useItemOn(held, h.getLevel(), p, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(main), Direction.NORTH, main, false)) == InteractionResult.PASS, "a case in hand opened the table");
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
