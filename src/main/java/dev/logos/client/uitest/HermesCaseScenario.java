package dev.logos.client.uitest;

import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.gui.factory.HeldItemUIMenuType;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.LogosMod;
import dev.logos.alchemy.Process;
import dev.logos.block.AlchemyTableBlock;
import dev.logos.block.AlchemyTableBlockEntity;
import dev.logos.block.HermesCaseBlock;
import dev.logos.block.HermesCaseBlockEntity;
import dev.logos.block.HermesCaseContents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import dev.logos.port.ItemResource;

/**
 * Real-client look at the Hermes case: set down in all four facings (front, three quarters, side and
 * back of the north-facing one, then all four from above), beside an alchemy table, and its screen with
 * large counts on each page of compartments; then the case held and opened in hand, its hotbar slot
 * locked; then shift-clicking into a case (to a thing's compartment, else a general slot); last, the
 * table's designation list offering what the case beside it holds.
 * Run: {@code gradlew runClient -PldTest=logos_hermes_case}.
 */
@LDLRegisterClient(name = "logos_hermes_case", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class HermesCaseScenario implements UIScenario {
    private static final BlockPos ORIGIN = new BlockPos(0, 100, 0);
    /** The north-facing case, which is filled and opened. */
    private static final BlockPos FILLED = ORIGIN.offset(0, 1, 0);
    private static final BlockPos TABLE = ORIGIN.offset(1, 1, 6);
    /** A player's eyes over their feet, to put the camera at a height. */
    private static final double EYE = 1.62;
    /** Whether the HUD (and the hand) was hidden before the shots of the case in hand showed them. */
    private boolean hudHidden;

    @Override
    public void configure(ScenarioOptions o) {
        // GUI scale 4 on the test window: the 480×270 a 16:9 1080p screen gets at the usual setting.
        o.tags("logos", "alchemy").guiScale(4);
    }

    private static void fill(HermesCaseBlockEntity box, Item item, int amount) {
        int compartment = HermesCaseContents.compartmentItems().indexOf(item);
        box.storage().set(compartment, ItemResource.of(item), amount);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE)
                .runCommand("time set noon")
                .runCommand("weather clear")
                .clearArea(ORIGIN.offset(4, 6, 4), 12)
                .fill(ORIGIN.offset(-4, 0, -4), ORIGIN.offset(12, 0, 12), Blocks.SMOOTH_STONE.defaultBlockState())
                .server("set down a case in each facing, and one beside a table", sc -> {
                    var level = sc.player().level();
                    Direction[] facings = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
                    for (int i = 0; i < facings.length; i++) {
                        level.setBlock(ORIGIN.offset(i * 3, 1, 0), LogosMod.HERMES_CASE.get().defaultBlockState().setValue(HermesCaseBlock.FACING, facings[i]), 3);
                    }
                    BlockState table = LogosMod.ALCHEMY_TABLE.get().defaultBlockState().setValue(AlchemyTableBlock.FACING, Direction.NORTH);
                    level.setBlock(TABLE, table, 3);
                    level.setBlock(AlchemyTableBlock.otherHalf(TABLE, table), table.setValue(AlchemyTableBlock.PART, AlchemyTableBlock.Part.SIDE), 3);
                    level.setBlock(TABLE.east(), LogosMod.HERMES_CASE.get().defaultBlockState().setValue(HermesCaseBlock.FACING, Direction.NORTH), 3);
                    HermesCaseBlockEntity box = (HermesCaseBlockEntity) level.getBlockEntity(FILLED);
                    fill(box, LogosMod.MANA_SHARD.get(), 640);
                    fill(box, LogosMod.MANA_CRYSTAL.get(), 1000);
                    fill(box, LogosMod.COPPER_MANA_CASKET.get(), 12);
                    fill(box, LogosMod.MAINTENANCE_KIT.get(), 256);
                    fill(box, LogosMod.SALTPETER.get(), 1024);
                    fill(box, LogosMod.SULFUR_POWDER.get(), 512);
                    fill(box, LogosMod.PHILOSOPHERS_MERCURY.get(), 256);
                    fill(box, LogosMod.MERCURY_BOTTLE.get(), 99);
                    fill(box, LogosMod.MANDRAKE_ROOT.get(), 999);
                    fill(box, LogosMod.LIVING_GOLD_INGOT.get(), 1024);
                    fill(box, LogosMod.STARLIGHT_MOSS.get(), 33);
                    fill(box, LogosMod.CHALK.get(), 300);
                    fill(box, LogosMod.PHILOSOPHERS_STONE.get(), 5);
                    int general = HermesCaseContents.firstGeneral();
                    box.storage().set(general, ItemResource.of(Items.COBBLESTONE), 1024);
                    box.storage().set(general + 1, ItemResource.of(Items.DIAMOND_SWORD), 16);
                    box.storage().set(general + 2, ItemResource.of(Items.OAK_LOG), 1536);
                    box.storage().set(general + 9, ItemResource.of(Items.BREAD), 200);
                })
                // A spectator's camera goes where it is put, even half into the floor.
                .setGameMode(GameType.SPECTATOR)
                .ticks(10)
                .teleportPlayer(FILLED.getX() + 0.5, FILLED.getY() + 1.05 - EYE, FILLED.getZ() - 0.9, 0, 33)
                .ticks(30)
                .screenshot("case_front")
                .teleportPlayer(FILLED.getX() - 0.5, FILLED.getY() + 1.0 - EYE, FILLED.getZ() - 0.5, -45, 33)
                .ticks(10)
                .screenshot("case_three_quarters")
                .teleportPlayer(FILLED.getX() + 1.9, FILLED.getY() + 0.6 - EYE, FILLED.getZ() + 0.5, 90, 18)
                .ticks(10)
                .screenshot("case_side")
                .teleportPlayer(FILLED.getX() + 0.5, FILLED.getY() + 0.9 - EYE, FILLED.getZ() + 1.9, 180, 26)
                .ticks(10)
                .screenshot("case_back")
                .teleportPlayer(ORIGIN.getX() + 5.0, ORIGIN.getY() + 3.5 - EYE, ORIGIN.getZ() - 3.0, 0, 30)
                .ticks(15)
                .screenshot("four_facings")
                .teleportPlayer(TABLE.getX() + 0.6, TABLE.getY() + 1.5 - EYE, TABLE.getZ() - 1.8, 0, 30)
                .ticks(15)
                .screenshot("beside_a_table")
                .setGameMode(GameType.CREATIVE)
                .teleportPlayer(FILLED.getX() + 0.5, FILLED.getY(), FILLED.getZ() - 2.5, 0, 20)
                .ticks(10)
                .server("open the filled case", sc -> BlockUIMenuType.openUI((ServerPlayer) sc.player(), FILLED))
                .awaitModularUI()
                .ticks(10)
                .checkVisible("#case_page_apparatus")
                .checkHidden("#case_page_solutions")
                .hoverAt(2, 2)
                .screenshot("screen_apparatus")
                .click("#case_tab_solutions")
                .ticks(5)
                .checkVisible("#case_page_solutions")
                .checkHidden("#case_page_apparatus")
                .hoverAt(2, 2)
                .screenshot("screen_solutions")
                .click("#case_tab_cultivation")
                .ticks(5)
                .hoverAt(2, 2)
                .screenshot("screen_cultivation")
                .click("#case_tab_great_work")
                .ticks(5)
                .hoverAt(2, 2)
                .screenshot("screen_great_work")
                .closeScreen()
                .ticks(5)
                .server("hold a filled case", sc -> {
                    HermesCaseBlockEntity box = (HermesCaseBlockEntity) sc.player().level().getBlockEntity(FILLED);
                    ItemStack held = new ItemStack(LogosMod.HERMES_CASE_ITEM.get());
                    held.set(LogosMod.CASE_CONTENTS.get(), box.contents());
                    sc.player().setItemInHand(InteractionHand.MAIN_HAND, held);
                })
                .ticks(15)
                .step("the case in hand is there", ctx -> {
                    if (!ctx.player().getMainHandItem().is(LogosMod.HERMES_CASE_ITEM.get())) throw new AssertionError("the hand holds " + ctx.player().getMainHandItem());
                    hudHidden = Minecraft.getInstance().options.hideGui;
                    Minecraft.getInstance().options.hideGui = false;
                })
                .screenshot("held_in_hand")
                .step("look at the player", ctx -> Minecraft.getInstance().options.setCameraType(CameraType.THIRD_PERSON_FRONT))
                .ticks(5)
                .screenshot("held_third_person")
                .step("back to the player's eyes", ctx -> {
                    Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON);
                    Minecraft.getInstance().options.hideGui = hudHidden;
                })
                .server("open it in hand", sc -> HeldItemUIMenuType.openUI((ServerPlayer) sc.player(), InteractionHand.MAIN_HAND))
                .awaitModularUI()
                .ticks(10)
                .step("the case's own slot is locked", ctx -> {
                    int selected = ctx.player().getInventory().selected;
                    for (var slot : ctx.player().containerMenu.slots) {
                        if (slot.container == ctx.player().getInventory() && slot.getContainerSlot() == selected && slot.mayPickup(ctx.player())) {
                            throw new AssertionError("the slot holding the open case can be picked up");
                        }
                    }
                })
                .hoverAt(2, 2)
                .screenshot("held_open")
                .closeScreen()
                // Shift-clicked from the inventory, a thing goes to its compartment; one without a compartment, to a general slot.
                .teleportPlayer(TABLE.getX() + 0.5, TABLE.getY(), TABLE.getZ() - 2.5, 0, 20)
                .server("carry sulfur and cobblestone, and open the empty case", sc -> {
                    sc.player().getInventory().setItem(9, new ItemStack(LogosMod.SULFUR_POWDER.get(), 64));
                    sc.player().getInventory().setItem(10, new ItemStack(Items.COBBLESTONE, 32));
                    BlockUIMenuType.openUI((ServerPlayer) sc.player(), TABLE.east());
                })
                .awaitModularUI()
                .ticks(5)
                // 1.21.1's LDLib2 reads shift from the real keyboard, which the headless driver's key events do not press, so
                // its shiftClick arrives as a plain click: the two shift-clicks go to the server's menu as a client's would.
                .server("shift-click the sulfur, then the cobblestone", sc -> {
                    var menu = sc.player().containerMenu;
                    for (int from : new int[] {9, 10}) {
                        for (var slot : menu.slots) {
                            if (slot.container == sc.player().getInventory() && slot.getContainerSlot() == from) {
                                menu.clicked(slot.index, 0, net.minecraft.world.inventory.ClickType.QUICK_MOVE, sc.player());
                            }
                        }
                    }
                    menu.broadcastChanges();
                })
                .waitUntilServer("the sulfur is in its compartment, the cobblestone in a general slot", sc -> {
                    var box = ((HermesCaseBlockEntity) sc.player().level().getBlockEntity(TABLE.east())).storage();
                    int first = HermesCaseContents.firstGeneral();
                    return box.getAmountAsInt(HermesCaseContents.compartmentItems().indexOf(LogosMod.SULFUR_POWDER.get())) == 64
                            && box.getResource(first).is(Items.COBBLESTONE) && box.getAmountAsInt(first) == 32;
                })
                .hoverAt(2, 2)
                .screenshot("shift_clicked_in")
                .closeScreen()
                // The table beside the other case lists what that case holds among the things a card may designate.
                .server("lay a card on the table beside the other case, which holds sugar", sc -> {
                    var level = sc.player().level();
                    ((HermesCaseBlockEntity) level.getBlockEntity(TABLE.east())).storage().set(HermesCaseContents.firstGeneral() + 1, ItemResource.of(Items.SUGAR), 300);
                    ((AlchemyTableBlockEntity) level.getBlockEntity(TABLE)).addCard(Process.FERMENT, 0, 0);
                })
                .teleportPlayer(TABLE.getX() + 0.5, TABLE.getY(), TABLE.getZ() - 2.5, 0, 20)
                .ticks(5)
                .server("open the table", sc -> BlockUIMenuType.openUI((ServerPlayer) sc.player(), TABLE))
                .awaitModularUI()
                .waitUntil("the designate list offers the case's sugar", ctx -> {
                    @SuppressWarnings("unchecked")
                    Selector<ItemResource> list = ctx.el("#card0_designate").as(Selector.class);
                    return list.getCandidates().contains(ItemResource.of(Items.SUGAR));
                })
                .step("open the list", ctx -> ctx.el("#card0_designate").as(Selector.class).show())
                .ticks(3)
                .screenshot("table_designates_from_case")
                .closeScreen();
    }
}
