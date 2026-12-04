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
import dev.logos.alchemy.EmeraldTablet;
import dev.logos.alchemy.EmeraldTabletItem;
import dev.logos.block.AlchemyTableBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Real-client look at the emerald tablets, in Chinese: every tablet in the 伟大功业 tab, the tooltips of the aether
 * tablet and of the gold casket one (which needs an apparatus rack), and the saltpeter tablet laid on an empty table,
 * its four locked cards in the table's screen.
 * Run: {@code gradlew runClient -PldTest=logos_emerald_tablet}.
 */
@LDLRegisterClient(name = "logos_emerald_tablet", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class EmeraldTabletScenario implements UIScenario {
    private static final BlockPos TABLE = new BlockPos(0, 101, 0);

    @Override
    public void configure(ScenarioOptions o) {
        o.tags("logos", "alchemy", "items").guiScale(3);
    }

    private static boolean reloaded(TestContext ctx) {
        CompletableFuture<Void> future = ctx.get("language_reload");
        return future.isDone() && !future.isCompletedExceptionally();
    }

    private static ResourceKey<EmeraldTablet> tablet(String id) {
        return ResourceKey.create(EmeraldTablet.REGISTRY, ResourceLocation.fromNamespaceAndPath(LogosMod.MODID, id));
    }

    /** Moves the mouse onto the creative tab's slot holding the tablet {@code id}. */
    private static void hover(ScenarioBuilder s, String id) {
        s.step("hover the " + id + " tablet", ctx -> {
            CreativeModeInventoryScreen screen = (CreativeModeInventoryScreen) ctx.screen();
            Slot slot = screen.getMenu().slots.stream().filter(sl -> sl.getItem().has(LogosMod.EMERALD_TABLET.get())
                    && sl.getItem().get(LogosMod.EMERALD_TABLET.get()).is(tablet(id))).findFirst().orElseThrow(() -> new AssertionError("no " + id + " tablet in the tab"));
            ctx.input().moveTo(screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8);
        }).ticks(3).screenshot("tooltip_" + id);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("switch to Chinese", ctx -> {
                    var mc = Minecraft.getInstance();
                    ctx.put("original_language", mc.getLanguageManager().getSelected());
                    mc.getLanguageManager().setSelected("zh_cn");
                    ctx.put("language_reload", mc.reloadResourcePacks());
                })
                .waitUntil("Chinese resources loaded", EmeraldTabletScenario::reloaded)
                .setGameMode(GameType.CREATIVE)
                .ticks(5)
                .step("open the great work tab", ctx -> {
                    var mc = Minecraft.getInstance();
                    mc.setScreen(new CreativeModeInventoryScreen(mc.player, mc.player.connection.enabledFeatures(), false));
                })
                .awaitScreen(CreativeModeInventoryScreen.class)
                .step("select it", ctx -> {
                    try {
                        var select = CreativeModeInventoryScreen.class.getDeclaredMethod("selectTab", CreativeModeTab.class);
                        select.setAccessible(true);
                        select.invoke(ctx.screen(), LogosMod.OPUS_TAB.get());
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                    long tablets = LogosMod.OPUS_TAB.get().getDisplayItems().stream().filter(st -> st.is(LogosMod.EMERALD_TABLET_ITEM.get())).count();
                    if (tablets != 21) throw new AssertionError("the great work tab holds " + tablets + " emerald tablets");
                    ctx.input().moveTo(2, 2);
                })
                .ticks(3)
                .screenshot("great_work_tab");
        hover(s, "aether");
        hover(s, "gold_mana_casket");
        s.step("close", ctx -> Minecraft.getInstance().setScreen(null))
                .runCommand("time set noon")
                .clearArea(TABLE.offset(0, 4, 0), 8)
                .fill(TABLE.offset(-4, -1, -4), TABLE.offset(5, -1, 5), Blocks.SMOOTH_STONE.defaultBlockState())
                .teleportPlayer(TABLE.getX() + 1.0, TABLE.getY(), TABLE.getZ() + 2.6, 180, 30)
                .server("lay the saltpeter tablet on an empty table", sc -> {
                    ServerPlayer p = (ServerPlayer) sc.player();
                    ServerLevel level = (ServerLevel) p.level();
                    BlockState state = LogosMod.ALCHEMY_TABLE.get().defaultBlockState().setValue(AlchemyTableBlock.FACING, Direction.SOUTH);
                    level.setBlock(TABLE, state, 3);
                    level.setBlock(AlchemyTableBlock.otherHalf(TABLE, state), state.setValue(AlchemyTableBlock.PART, AlchemyTableBlock.Part.SIDE), 3);
                    ItemStack stack = EmeraldTabletItem.of(level.registryAccess().lookupOrThrow(EmeraldTablet.REGISTRY).getOrThrow(tablet("saltpeter")));
                    p.getInventory().setItem(p.getInventory().selected, stack);
                    BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(TABLE), Direction.UP, TABLE, false);
                    if (state.useItemOn(stack, level, p, InteractionHand.MAIN_HAND, hit) != ItemInteractionResult.SUCCESS)
                        throw new AssertionError("the saltpeter tablet was not laid");
                })
                .awaitClientBlockEntity(TABLE)
                .ticks(6)
                .screenshot("glyphs_onto_the_table")
                .server("open the table", sc -> BlockUIMenuType.openUI((ServerPlayer) sc.player(), TABLE))
                .awaitModularUI()
                .ticks(10)
                .checkVisible("#card3")
                .screenshot("laid_tablet_screen")
                .closeScreen()
                .step("restore language", ctx -> {
                    var mc = Minecraft.getInstance();
                    mc.getLanguageManager().setSelected(ctx.get("original_language"));
                    ctx.put("language_reload", mc.reloadResourcePacks());
                })
                .waitUntil("original language restored", EmeraldTabletScenario::reloaded);
    }
}
