package dev.logos.client.uitest;

import java.util.concurrent.CompletableFuture;

import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.LogosMod;
import dev.logos.alchemy.Process;
import dev.logos.alchemy.ProcessCard;
import dev.logos.block.AlchemyTableBlock;
import dev.logos.block.AlchemyTableBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

/**
 * Real-client look at the alchemy manuscript, in Chinese: a blank one copies a table's wired
 * distillation and settling, the written one lays them out on an empty table (glyphs drifting onto
 * it, then its screen with the cards and their wire), and both icons in the inventory with the
 * written one's tooltip.
 * Run: {@code gradlew runClient -PldTest=logos_alchemy_manuscript}.
 */
@LDLRegisterClient(name = "logos_alchemy_manuscript", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AlchemyManuscriptScenario implements UIScenario {
    /** The empty table the line is laid on, in view; the one it is copied from, off to the side. */
    private static final BlockPos EMPTY = new BlockPos(0, 101, 0), WIRED = new BlockPos(-8, 101, 0);

    @Override
    public void configure(ScenarioOptions o) {
        o.tags("logos", "alchemy", "items").guiScale(3);
    }

    private static boolean reloaded(TestContext ctx) {
        CompletableFuture<Void> future = ctx.get("language_reload");
        return future.isDone() && !future.isCompletedExceptionally();
    }

    private static AlchemyTableBlockEntity table(ServerLevel level, BlockPos main) {
        BlockState state = LogosMod.ALCHEMY_TABLE.get().defaultBlockState().setValue(AlchemyTableBlock.FACING, Direction.SOUTH);
        level.setBlock(main, state, 3);
        level.setBlock(AlchemyTableBlock.otherHalf(main, state), state.setValue(AlchemyTableBlock.PART, AlchemyTableBlock.Part.SIDE), 3);
        return (AlchemyTableBlockEntity) level.getBlockEntity(main);
    }

    private static InteractionResult use(ServerPlayer p, ItemStack stack, BlockPos main) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(main), Direction.UP, main, false);
        return p.level().getBlockState(main).useItemOn(stack, p.level(), p, InteractionHand.MAIN_HAND, hit);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("switch to Chinese", ctx -> {
                    var mc = Minecraft.getInstance();
                    ctx.put("original_language", mc.getLanguageManager().getSelected());
                    mc.getLanguageManager().setSelected("zh_cn");
                    ctx.put("language_reload", mc.reloadResourcePacks());
                })
                .waitUntil("Chinese resources loaded", AlchemyManuscriptScenario::reloaded)
                .setGameMode(GameType.SURVIVAL)
                .runCommand("time set noon")
                .clearArea(EMPTY.offset(-4, 4, 0), 10)
                .fill(EMPTY.offset(-12, -1, -4), EMPTY.offset(4, -1, 5), Blocks.SMOOTH_STONE.defaultBlockState())
                .teleportPlayer(EMPTY.getX() + 1.0, EMPTY.getY(), EMPTY.getZ() + 2.6, 180, 30)
                .server("copy a wired table onto a blank manuscript, then lay the copy on the empty table", sc -> {
                    ServerLevel level = (ServerLevel) sc.player().level();
                    ServerPlayer p = (ServerPlayer) sc.player();
                    AlchemyTableBlockEntity wired = table(level, WIRED);
                    table(level, EMPTY);
                    wired.setMana(10);
                    ProcessCard distill = wired.addCard(Process.DISTILL, 10, 20);
                    wired.addCard(Process.SETTLE, 200, 30).setDefaultRoute(ProcessCard.PRODUCTS);
                    distill.designate(0, LogosMod.FOUL_BRINE.get());
                    distill.setRoute(LogosMod.NITER_MOTHER_LIQUOR.get(), 1);
                    distill.setRoute(LogosMod.SULFUR_POWDER.get(), ProcessCard.PRODUCTS);
                    try (Transaction tx = Transaction.openRoot()) {
                        distill.inputs().insert(ItemResource.of(LogosMod.FOUL_BRINE.get()), 1, tx);
                        tx.commit();
                    }
                    distill.craft(wired, true);

                    var inv = p.getInventory();
                    inv.clearContent();
                    inv.setSelectedSlot(0);
                    inv.setItem(0, new ItemStack(LogosMod.ALCHEMY_MANUSCRIPT.get(), 4));
                    if (use(p, inv.getItem(0), WIRED) != InteractionResult.SUCCESS || !inv.getItem(1).has(LogosMod.PRODUCTION_LINE.get()))
                        throw new AssertionError("the blank manuscript was not written: " + inv.getItem(1));
                    if (use(p, inv.getItem(1), EMPTY) != InteractionResult.SUCCESS)
                        throw new AssertionError("the written manuscript did not lay its line");
                })
                .awaitClientBlockEntity(EMPTY)
                .ticks(4)
                .screenshot("glyphs_onto_the_table")
                .ticks(20)
                .screenshot("glyphs_landing")
                .server("open the table the line was laid on", sc -> BlockUIMenuType.openUI((ServerPlayer) sc.player(), EMPTY))
                .awaitModularUI()
                .ticks(10)
                .checkVisible("#card0")
                .checkVisible("#card1")
                .screenshot("laid_line_screen")
                .closeScreen()
                .step("open the inventory", ctx -> Minecraft.getInstance().setScreen(new InventoryScreen(Minecraft.getInstance().player)))
                .awaitScreen(InventoryScreen.class)
                .step("away from the slots", ctx -> ctx.input().moveTo(2, 2))
                .ticks(3)
                .screenshot("manuscripts_in_inventory")
                .step("hover the written one", ctx -> ctx.input().moveTo((ctx.screen().width - 176) / 2f + 34, (ctx.screen().height - 166) / 2f + 151))
                .ticks(3)
                .screenshot("written_tooltip")
                .step("close", ctx -> Minecraft.getInstance().setScreen(null))
                .step("restore language", ctx -> {
                    var mc = Minecraft.getInstance();
                    mc.getLanguageManager().setSelected(ctx.get("original_language"));
                    ctx.put("language_reload", mc.reloadResourcePacks());
                })
                .waitUntil("original language restored", AlchemyManuscriptScenario::reloaded);
    }
}
