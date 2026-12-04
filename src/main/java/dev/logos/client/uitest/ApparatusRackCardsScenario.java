package dev.logos.client.uitest;

import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.LogosMod;
import dev.logos.alchemy.Process;
import dev.logos.block.AlchemyTableBlock;
import dev.logos.block.AlchemyTableBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Real-client look at a table with a rack over each half holding all eight cards: the four laid
 * two by two as always and the racks' four in two columns beside them, on the whole board and in
 * the overview; then a rack is broken while the screen is open, and the two cards it made room for
 * say they wait for it. The rack's icon is in the hotbar under the board.
 * Run: {@code gradlew runClient -PldTest=logos_apparatus_rack_cards}.
 */
@LDLRegisterClient(name = "logos_apparatus_rack_cards", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ApparatusRackCardsScenario implements UIScenario {
    private static final BlockPos MAIN = new BlockPos(0, 101, 0);
    private static final Process[] LAID = {Process.FERMENT, Process.DISSOLVE, Process.DISTILL, Process.SETTLE,
            Process.FERMENT, Process.DISTILL, Process.DISSOLVE, Process.SETTLE};
    private AlchemyTableBlockEntity table;
    private BlockPos side;

    @Override
    public void configure(ScenarioOptions o) {
        o.tags("logos", "alchemy").guiScale(2);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE)
                .runCommand("time set noon")
                .clearArea(MAIN.offset(0, 5, 0), 8)
                .fill(MAIN.offset(-4, -1, -4), MAIN.offset(4, -1, 4), Blocks.SMOOTH_STONE.defaultBlockState())
                .teleportPlayer(MAIN.getX() + 1.0, MAIN.getY() + 0.5, MAIN.getZ() + 3, 180, 20)
                .server("a table with a rack over each half, holding eight cards", sc -> {
                    var level = sc.player().level();
                    BlockState main = LogosMod.ALCHEMY_TABLE.get().defaultBlockState().setValue(AlchemyTableBlock.FACING, Direction.SOUTH);
                    side = AlchemyTableBlock.otherHalf(MAIN, main);
                    level.setBlock(MAIN, main, 3);
                    level.setBlock(side, main.setValue(AlchemyTableBlock.PART, AlchemyTableBlock.Part.SIDE), 3);
                    level.setBlock(MAIN.above(), LogosMod.APPARATUS_RACK.get().defaultBlockState(), 3);
                    level.setBlock(side.above(), LogosMod.APPARATUS_RACK.get().defaultBlockState(), 3);
                    table = (AlchemyTableBlockEntity) level.getBlockEntity(MAIN);
                    table.setMana(400);
                    for (Process p : LAID) table.addCard(p);
                    sc.player().getInventory().setItem(0, new ItemStack(LogosMod.APPARATUS_RACK_ITEM.get()));
                })
                .checkServer("all eight cards are laid", sc -> table.cards().size() == AlchemyTableBlockEntity.MOST_CARDS)
                .awaitClientBlockEntity(MAIN)
                .ticks(5)
                .server("open it", sc -> BlockUIMenuType.openUI((ServerPlayer) sc.player(), MAIN))
                .awaitModularUI()
                .click("#tab_storage")
                .ticks(10)
                .checkVisible("#card7")
                .screenshot("eight_cards_whole_board")
                .click("#zoom_toggle")
                .ticks(10)
                .screenshot("eight_cards_overview")
                .server("break the side half's rack", sc -> sc.player().level().destroyBlock(side.above(), false))
                .waitUntilServer("the last two cards wait for the rack", sc ->
                        table.cards().get(7).status().equals(Component.translatable("logos.alchemy_card.no_rack"))
                                && table.cards().get(6).status().equals(Component.translatable("logos.alchemy_card.no_rack")))
                .click("#zoom_toggle")
                .ticks(10)
                .step("scroll to the racks' cards", ctx -> ctx.el("#canvas_view").as(com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView.class)
                        .horizontalScroller.scrollValue(1000))
                .ticks(10)
                .checkVisible("#card7_status")
                .screenshot("cards_without_room_wait")
                .closeScreen();
    }
}
