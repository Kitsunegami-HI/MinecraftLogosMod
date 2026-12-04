package dev.logos.gametest;

import static dev.logos.gametest.AlchemyGameTests.MAIN;
import static dev.logos.gametest.AlchemyGameTests.SIDE;
import static dev.logos.gametest.AlchemyGameTests.placeTable;
import static dev.logos.gametest.AlchemyGameTests.put;

import dev.logos.LogosMod;
import dev.logos.alchemy.Process;
import dev.logos.alchemy.ProcessCard;
import dev.logos.block.AlchemyTableBlock;
import dev.logos.block.AlchemyTableBlockEntity;
import dev.logos.net.AlchemyCardPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** The apparatus rack: room for two more process cards per rack on a table, and how it fits the table under it. */
final class ApparatusRackGameTests {
    private static final Component NO_RACK = Component.translatable("logos.alchemy_card.no_rack");

    private ApparatusRackGameTests() {}

    private static BlockState rack() {
        return LogosMod.APPARATUS_RACK.get().defaultBlockState();
    }

    /** A table holds four cards; a rack over either half makes room for six, racks over both for eight. */
    static void racksRaiseTheCardCap(GameTestHelper h) {
        AlchemyTableBlockEntity table = placeTable(h);
        h.assertTrue(table.cardCap() == 4, "a bare table holds " + table.cardCap());
        h.setBlock(MAIN.above(), rack());
        h.assertTrue(table.cardCap() == 6, "with a rack over the main half the table holds " + table.cardCap());
        h.setBlock(MAIN.above(), Blocks.AIR);
        h.setBlock(SIDE.above(), rack());
        h.assertTrue(table.cardCap() == 6, "with a rack over the side half the table holds " + table.cardCap());
        h.setBlock(MAIN.above(), rack());
        h.assertTrue(table.cardCap() == AlchemyTableBlockEntity.MOST_CARDS, "with two racks the table holds " + table.cardCap());
        h.succeed();
    }

    /** With one rack a seventh card is refused; a second rack takes two more, and no more. */
    static void oneRackRefusesASeventhCard(GameTestHelper h) {
        AlchemyTableBlockEntity table = placeTable(h);
        h.setBlock(SIDE.above(), rack());
        for (int i = 0; i < 6; i++) h.assertTrue(table.addCard(Process.FERMENT) != null, "card " + (i + 1) + " was refused");
        // The rest are laid as a client lays them: by the packet sent when a card is dropped on the board.
        BlockPos pos = h.absolutePos(MAIN);
        ServerPlayer p = EditPayloadGameTests.playerAt(h, 1.5, 2.5);
        EditAccessGameTests.openMenu(p, pos);
        Runnable lay = () -> AlchemyCardPayload.handle(AlchemyCardPayload.add(pos, Process.FERMENT, 0, 0), EditPayloadGameTests.from(p));
        lay.run();
        h.assertTrue(table.cards().size() == 6, "the table took a seventh card with one rack");
        h.setBlock(MAIN.above(), rack());
        lay.run();
        lay.run();
        h.assertTrue(table.cards().size() == AlchemyTableBlockEntity.MOST_CARDS, "the second rack made no room: " + table.cards().size());
        lay.run();
        h.assertTrue(table.cards().size() == AlchemyTableBlockEntity.MOST_CARDS, "the table took a ninth card");
        h.succeed();
    }

    /**
     * Taking a rack off leaves the cards it made room for on the table, waiting with what they hold;
     * the rack drops, and once one stands there again they work on.
     */
    static void cardsPastTheCapWaitForTheirRack(GameTestHelper h) {
        AlchemyTableBlockEntity table = placeTable(h);
        h.setBlock(MAIN.above(), rack());
        h.setBlock(SIDE.above(), rack());
        for (int i = 0; i < AlchemyTableBlockEntity.MOST_CARDS; i++) table.addCard(Process.FERMENT);
        ProcessCard last = table.cards().getLast();
        table.setMana(10);
        h.getLevel().destroyBlock(h.absolutePos(SIDE.above()), true);
        put(last.inputs(), new ItemStack(Items.SUGAR));
        put(last.inputs(), new ItemStack(Items.RED_MUSHROOM));
        put(last.inputs(), new ItemStack(Items.WHEAT));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(last.status().equals(NO_RACK), "the last card says " + last.status().getString()))
                .thenExecute(() -> {
                    h.assertTrue(table.cards().size() == AlchemyTableBlockEntity.MOST_CARDS, "cards were taken off: " + table.cards().size());
                    h.assertTrue(table.cards().get(6).status().equals(NO_RACK) && !table.cards().get(5).status().equals(NO_RACK),
                            "the cards waiting are not the two past six");
                    h.assertTrue(last.outputs().getResource(0).isEmpty() && last.inputs().getAmountAsInt(0) == 1 && table.mana() == 10,
                            "the card worked, or lost its materials, with no room for it");
                    h.assertTrue(!h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(SIDE.above())).inflate(2),
                            e -> e.getItem().is(LogosMod.APPARATUS_RACK_ITEM.get())).isEmpty(), "the broken rack did not drop itself");
                    h.setBlock(SIDE.above(), rack());
                })
                .thenWaitUntil(() -> h.assertTrue(last.outputs().getResource(0).is(LogosMod.STARTER_CULTURE.get()),
                        "the card did not go on once the rack was back: " + last.status().getString()))
                .thenSucceed();
    }

    /**
     * A rack takes the facing and the half of the table under it: set on its top by hand (the click places
     * the rack rather than opening the table, while a click on the table's front still opens it), or
     * standing there before the table came. Elsewhere it faces its placer.
     */
    static void rackFitsTheTableBelow(GameTestHelper h) {
        h.setBlock(MAIN.above(), rack());
        h.setBlock(SIDE.above(), rack());
        placeTable(h);
        assertFits(h, MAIN.above(), AlchemyTableBlock.Part.MAIN);
        assertFits(h, SIDE.above(), AlchemyTableBlock.Part.SIDE);

        h.setBlock(SIDE.above(), Blocks.AIR);
        @SuppressWarnings("removal") ServerPlayer p = MockPlayers.inLevel(h);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(LogosMod.APPARATUS_RACK_ITEM.get()));
        click(p, h.absolutePos(SIDE), Direction.UP);
        h.assertTrue(p.containerMenu == p.inventoryMenu, "clicking the table with a rack opened it");
        assertFits(h, SIDE.above(), AlchemyTableBlock.Part.SIDE);

        BlockPos floor = new BlockPos(5, 1, 5);
        click(p, h.absolutePos(floor), Direction.UP);
        BlockState alone = h.getBlockState(floor.above());
        h.assertTrue(alone.is(LogosMod.APPARATUS_RACK.get()) && alone.getValue(AlchemyTableBlock.FACING) == p.getDirection().getOpposite()
                && alone.getValue(AlchemyTableBlock.PART) == AlchemyTableBlock.Part.MAIN, "a rack on the floor is " + alone);

        // Opening the table sends its screen, which a mock player's connection refuses: that refusal is the table opening.
        // 1.21.1's mock connection takes the packet: there the table's screen is simply open.
        boolean opened = false;
        try {
            click(p, h.absolutePos(SIDE), Direction.SOUTH);
            opened = p.containerMenu != p.inventoryMenu;
        } catch (UnsupportedOperationException screen) {
            opened = screen.getMessage() != null && screen.getMessage().contains("may not be sent");
        }
        h.assertTrue(opened && h.getBlockState(SIDE.south()).isAir(),
                "clicking the table's front with a rack set the rack down in front of it instead of opening the table");
        h.succeed();
    }

    private static void click(ServerPlayer p, BlockPos pos, Direction face) {
        p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos).relative(face, 0.5), face, pos, false));
    }

    private static void assertFits(GameTestHelper h, BlockPos pos, AlchemyTableBlock.Part part) {
        BlockState rack = h.getBlockState(pos);
        h.assertTrue(rack.is(LogosMod.APPARATUS_RACK.get()) && rack.getValue(AlchemyTableBlock.FACING) == Direction.SOUTH
                && rack.getValue(AlchemyTableBlock.PART) == part, "the rack over the " + part + " half is " + rack);
    }
}
