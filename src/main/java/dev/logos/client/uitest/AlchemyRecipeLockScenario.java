package dev.logos.client.uitest;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.LogosMod;
import dev.logos.alchemy.Process;
import dev.logos.block.AlchemyTableBlock;
import dev.logos.block.AlchemyTableBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

/**
 * Real-client look at locking a process card to one recipe, in Chinese and then in English: a
 * distillation card's recipe list open (both mercury recipes told apart by what they start from),
 * the card locked to mercury from redstone (its ingredients designated), the same card once it has
 * made mercury, beside a fermentation card left automatic, and both in the overview.
 * Run: {@code gradlew runClient -PldTest=logos_alchemy_recipe_lock}.
 */
@LDLRegisterClient(name = "logos_alchemy_recipe_lock", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class AlchemyRecipeLockScenario implements UIScenario {
    private static final BlockPos MAIN = new BlockPos(0, 101, 0);
    private static final ResourceKey<Recipe<?>> FROM_REDSTONE = ResourceKey.create(Registries.RECIPE,
            Identifier.fromNamespaceAndPath(LogosMod.MODID, "alchemy/mercury_from_redstone"));
    private AlchemyTableBlockEntity table;

    @Override
    public void configure(ScenarioOptions o) {
        // GUI scale 4: the 480×270 a 16:9 1080p screen gets at the usual setting, where a card is tightest.
        o.tags("logos", "alchemy").guiScale(4);
    }

    private static void language(TestContext ctx, String code) {
        var mc = Minecraft.getInstance();
        mc.getLanguageManager().setSelected(code);
        ctx.put("language_reload", mc.reloadResourcePacks());
    }

    private static boolean reloaded(TestContext ctx) {
        CompletableFuture<Void> future = ctx.get("language_reload");
        return future.isDone() && !future.isCompletedExceptionally();
    }

    @SuppressWarnings("unchecked")
    private static Selector<Optional<ResourceKey<Recipe<?>>>> recipes(TestContext ctx) {
        return ctx.el("#card0_recipe").as(Selector.class);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("switch to Chinese", ctx -> {
                    ctx.put("original_language", Minecraft.getInstance().getLanguageManager().getSelected());
                    language(ctx, "zh_cn");
                })
                .waitUntil("Chinese resources loaded", AlchemyRecipeLockScenario::reloaded)
                .setGameMode(GameType.CREATIVE)
                .runCommand("time set noon")
                .clearArea(MAIN.offset(0, 5, 0), 8)
                .fill(MAIN.offset(-4, -1, -4), MAIN.offset(4, -1, 4), Blocks.SMOOTH_STONE.defaultBlockState())
                .teleportPlayer(MAIN.getX() + 1.0, MAIN.getY() + 0.5, MAIN.getZ() + 3, 180, 20)
                .server("place a table with a distillation and a fermentation card, and redstone and bottles in storage", sc -> {
                    var level = sc.player().level();
                    BlockState main = LogosMod.ALCHEMY_TABLE.get().defaultBlockState().setValue(AlchemyTableBlock.FACING, Direction.SOUTH);
                    level.setBlock(MAIN, main, 3);
                    level.setBlock(AlchemyTableBlock.otherHalf(MAIN, main), main.setValue(AlchemyTableBlock.PART, AlchemyTableBlock.Part.SIDE), 3);
                    table = (AlchemyTableBlockEntity) level.getBlockEntity(MAIN);
                    table.setMana(100);
                    table.addCard(Process.DISTILL, 0, 0);
                    table.addCard(Process.FERMENT, 150, 0);
                    try (Transaction tx = Transaction.openRoot()) {
                        for (Item item : new Item[] {Items.REDSTONE, Items.GLASS_BOTTLE}) table.rawArea().insert(ItemResource.of(item), 6, tx);
                        tx.commit();
                    }
                })
                .awaitClientBlockEntity(MAIN)
                .ticks(5)
                .server("open it", sc -> BlockUIMenuType.openUI((ServerPlayer) sc.player(), MAIN))
                .awaitModularUI()
                .click("#tab_storage")
                .ticks(5)
                .checkVisible("#card0_recipe")
                .checkVisible("#card1_recipe")
                .step("the list holds automatic and both mercury recipes, told apart", ctx -> {
                    var list = recipes(ctx).getCandidates();
                    if (!list.getFirst().isEmpty() || !list.contains(Optional.of(FROM_REDSTONE)) || list.size() < 3)
                        throw new AssertionError("the distillation card lists " + list);
                })
                .step("open the list", ctx -> recipes(ctx).show())
                .ticks(3)
                .screenshot("recipe_list_open")
                .step("pick mercury from redstone", ctx -> {
                    recipes(ctx).hide();
                    recipes(ctx).setValue(Optional.of(FROM_REDSTONE), true);
                })
                .waitUntilServer("the card is locked and designates redstone and a bottle", sc -> FROM_REDSTONE.equals(table.cards().get(0).recipe())
                        && table.cards().get(0).designated(0).is(Items.REDSTONE) && table.cards().get(0).designated(1).is(Items.GLASS_BOTTLE))
                .ticks(10)
                .screenshot("locked_card")
                .waitUntilServer("the locked card made mercury and sulfur", sc -> table.cards().get(0).made().size() == 2)
                .ticks(10)
                .screenshot("locked_card_made")
                .click("#zoom_toggle")
                .ticks(5)
                .checkHidden("#card0_recipe")
                .screenshot("overview")
                .closeScreen()
                .step("back to the original language", ctx -> language(ctx, ctx.get("original_language")))
                .waitUntil("original language restored", AlchemyRecipeLockScenario::reloaded)
                .server("open it again", sc -> BlockUIMenuType.openUI((ServerPlayer) sc.player(), MAIN))
                .awaitModularUI()
                .click("#tab_storage")
                .ticks(5)
                .step("open the list", ctx -> recipes(ctx).show())
                .ticks(3)
                .screenshot("recipe_list_open_english")
                .step("close the list", ctx -> recipes(ctx).hide())
                .ticks(3)
                .screenshot("locked_card_english");
    }
}
