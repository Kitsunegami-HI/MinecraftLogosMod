package dev.logos.gametest;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import dev.logos.LogosMod;
import dev.logos.alchemy.AlchemyManuscriptItem;
import dev.logos.alchemy.Process;
import dev.logos.alchemy.ProcessCard;
import dev.logos.alchemy.ProductionLine;
import dev.logos.alchemy.ProductionLine.Step;
import dev.logos.block.AlchemyTableBlockEntity;
import dev.logos.block.AlchemyTableUI;
import io.netty.buffer.Unpooled;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import dev.logos.port.ItemResource;

/** In-world tests for the alchemy manuscript: writing a table's production line down, and laying it out on a table without cards. */
final class AlchemyManuscriptGameTests {
    private AlchemyManuscriptGameTests() {}

    private static final ItemResource FOUL_BRINE = ItemResource.of(LogosMod.FOUL_BRINE.get()), NITER = ItemResource.of(LogosMod.NITER_MOTHER_LIQUOR.get()),
            SULFUR = ItemResource.of(LogosMod.SULFUR_POWDER.get()), SALTPETER = ItemResource.of(LogosMod.SALTPETER.get());

    /** Distilling foul brine, its mother liquor wired on to a settling card, its sulfur and the saltpeter to the product area. */
    private static ProductionLine brineLine() {
        return new ProductionLine(List.of(
                new Step(Process.DISTILL, 10, 20, List.of(FOUL_BRINE), List.of(),
                        List.of(new ProcessCard.Route(NITER, 1), new ProcessCard.Route(SULFUR, ProcessCard.PRODUCTS)), ProcessCard.KEEP),
                new Step(Process.SETTLE, 200, 30, List.of(), List.of(), List.of(), ProcessCard.PRODUCTS)));
    }

    /** A survival player holding {@code stack}. */
    @SuppressWarnings("removal")
    private static ServerPlayer holding(GameTestHelper h, ItemStack stack) {
        ServerPlayer p = MockPlayers.inLevel(h);
        p.setGameMode(GameType.SURVIVAL);
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        return p;
    }

    /** The player uses what is in their hand on the table's side half. */
    private static ItemInteractionResult use(GameTestHelper h, ServerPlayer p) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(h.absolutePos(AlchemyGameTests.SIDE)), Direction.UP, h.absolutePos(AlchemyGameTests.SIDE), false);
        return h.getBlockState(AlchemyGameTests.SIDE).useItemOn(p.getMainHandItem(), h.getLevel(), p, InteractionHand.MAIN_HAND, hit);
    }

    /**
     * A blank manuscript used on a table of two wired cards becomes, one from the stack, a written one
     * holding their places, designations, products and routes; the table keeps its cards.
     */
    static void copiesTheLine(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        table.setMana(10);
        ProcessCard distill = table.addCard(Process.DISTILL, 10, 20);
        ProcessCard settle = table.addCard(Process.SETTLE, 200, 30);
        distill.designate(0, LogosMod.FOUL_BRINE.get());
        distill.setRoute(LogosMod.NITER_MOTHER_LIQUOR.get(), 1);
        distill.setRoute(LogosMod.SULFUR_POWDER.get(), ProcessCard.PRODUCTS);
        settle.setDefaultRoute(ProcessCard.PRODUCTS);
        // What a card has made is part of its line: distil once by hand.
        AlchemyGameTests.put(distill.inputs(), new ItemStack(LogosMod.FOUL_BRINE.get()));
        h.assertTrue(distill.craft(table, true) != null, "the distillation could not craft");

        ServerPlayer p = holding(h, new ItemStack(LogosMod.ALCHEMY_MANUSCRIPT.get(), 3));
        h.assertTrue(use(h, p) == ItemInteractionResult.SUCCESS, "the blank manuscript was not written");
        h.assertTrue(p.getMainHandItem().getCount() == 2 && !p.getMainHandItem().has(LogosMod.PRODUCTION_LINE.get()), "the hand holds " + p.getMainHandItem());
        ItemStack written = ItemStack.EMPTY;
        for (ItemStack s : p.getInventory().items) if (s.has(LogosMod.PRODUCTION_LINE.get())) written = s;
        h.assertTrue(written.is(LogosMod.ALCHEMY_MANUSCRIPT.get()) && written.getCount() == 1, "no written manuscript came out: " + written);
        h.assertTrue(written.getMaxStackSize() == 1 && p.getMainHandItem().getMaxStackSize() == 16, "a written manuscript stacks to " + written.getMaxStackSize());

        ProductionLine line = written.get(LogosMod.PRODUCTION_LINE.get());
        h.assertTrue(line.equals(table.line()), "the manuscript holds " + line + ", the table " + table.line());
        Step first = line.steps().get(0), second = line.steps().get(1);
        h.assertTrue(line.steps().size() == 2 && first.process() == Process.DISTILL && second.process() == Process.SETTLE, "the steps are " + line.steps());
        h.assertTrue(first.x().equals(Optional.of(10)) && first.y().equals(Optional.of(20)) && second.x().equals(Optional.of(200))
                && second.y().equals(Optional.of(30)), "the places were not written");
        h.assertTrue(first.designations().size() == ProcessCard.SLOTS && first.designations().get(0).equals(FOUL_BRINE)
                && first.designations().get(1).isEmpty(), "the designations are " + first.designations());
        h.assertTrue(first.products().equals(List.of(SULFUR, NITER)), "the products are " + first.products());
        h.assertTrue(first.routes().equals(List.of(new ProcessCard.Route(NITER, 1), new ProcessCard.Route(SULFUR, ProcessCard.PRODUCTS)))
                && first.defaultRoute() == ProcessCard.KEEP && second.defaultRoute() == ProcessCard.PRODUCTS, "the routes were not written");
        h.assertTrue(table.cards().size() == 2, "writing the line down took cards off the table");
        h.succeed();
    }

    /** A written manuscript used on a table without cards lays its line out there, and the cards it lays then craft along their wires. */
    static void laysALineThatCrafts(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        table.setMana(10);
        ServerPlayer p = holding(h, AlchemyManuscriptItem.written(brineLine()));
        h.assertTrue(use(h, p) == ItemInteractionResult.SUCCESS, "the line was not laid out");
        h.assertTrue(brineLine().equals(p.getMainHandItem().get(LogosMod.PRODUCTION_LINE.get())), "the manuscript was used up or changed");
        List<ProcessCard> cards = table.cards();
        h.assertTrue(cards.size() == 2 && cards.get(0).process == Process.DISTILL && cards.get(1).process == Process.SETTLE, "the table holds " + cards.size() + " cards");
        ProcessCard distill = cards.get(0);
        h.assertTrue(distill.x() == 10 && distill.y() == 20 && cards.get(1).x() == 200 && cards.get(1).y() == 30, "the cards lie elsewhere");
        h.assertTrue(distill.designated(0).equals(FOUL_BRINE), "the designation was not laid");
        h.assertTrue(distill.route(NITER) == 1 && distill.route(SULFUR) == ProcessCard.PRODUCTS && cards.get(1).defaultRoute() == ProcessCard.PRODUCTS, "the routes were not laid");
        h.assertTrue(distill.made().containsAll(List.of(NITER, SULFUR)), "the wired products are not listed, so their wires would not show: " + distill.made());
        AlchemyGameTests.put(table.rawArea(), new ItemStack(LogosMod.FOUL_BRINE.get()));
        h.succeedWhen(() -> {
            h.assertTrue(AlchemyGameTests.count(table.productArea(), LogosMod.SULFUR_POWDER.get()) == 2, "the products hold "
                    + AlchemyGameTests.count(table.productArea(), LogosMod.SULFUR_POWDER.get()) + " of 2 sulfur");
            h.assertTrue(AlchemyGameTests.count(table.productArea(), LogosMod.SALTPETER.get()) == 2, "the products hold "
                    + AlchemyGameTests.count(table.productArea(), LogosMod.SALTPETER.get()) + " of 2 saltpeter");
            h.assertTrue(table.mana() == 6, "a distillation (3) and a settling (1) left " + table.mana() + " mana");
        });
    }

    /** A written manuscript on a table with cards, or a blank one on a table without, changes nothing: the table's screen opens as usual. */
    static void otherwiseChangesNothing(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        ServerPlayer p = holding(h, new ItemStack(LogosMod.ALCHEMY_MANUSCRIPT.get(), 2));
        h.assertTrue(use(h, p) == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION, "a blank manuscript did something on a table without cards");
        h.assertTrue(p.getMainHandItem().getCount() == 2 && !p.getMainHandItem().has(LogosMod.PRODUCTION_LINE.get()), "the hand holds " + p.getMainHandItem());
        h.assertTrue(table.cards().isEmpty(), "a blank manuscript laid cards");

        table.addCard(Process.FERMENT, 30, 40);
        ProductionLine before = table.line();
        p.setItemInHand(InteractionHand.MAIN_HAND, AlchemyManuscriptItem.written(brineLine()));
        h.assertTrue(use(h, p) == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION, "a written manuscript did something on a table with cards");
        h.assertTrue(before.equals(table.line()), "the table's cards became " + table.line());
        h.assertTrue(brineLine().equals(p.getMainHandItem().get(LogosMod.PRODUCTION_LINE.get())), "the manuscript was rewritten");
        h.succeed();
    }

    /**
     * Laying puts a forged line right: cards go on the canvas, routes to cards the line lacks or back into
     * the same card keep their products, designations past the ninth are left out; a line longer than the table holds is refused.
     */
    static void layPutsRightAForgedLine(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        ProductionLine forged = new ProductionLine(List.of(
                new Step(Process.DISTILL, 9999, -50, Collections.nCopies(12, ItemResource.of(Items.SUGAR)), List.of(),
                        List.of(new ProcessCard.Route(NITER, 7), new ProcessCard.Route(SULFUR, 0)), 5),
                new Step(Process.SETTLE, 30, 40, List.of(ItemResource.of(Items.CLAY_BALL)), List.of(), List.of(new ProcessCard.Route(SALTPETER, -9)), 0)));
        h.assertFalse(table.lay(new ProductionLine(Collections.nCopies(AlchemyTableBlockEntity.MAX_CARDS + 1, forged.steps().get(1)))),
                "a line longer than the table holds was laid");
        h.assertTrue(table.cards().isEmpty() && table.lay(forged), "the forged line was refused");
        ProcessCard first = table.cards().get(0), second = table.cards().get(1);
        h.assertTrue(first.route(NITER) == ProcessCard.KEEP, "a route to card 7 of two was kept: " + first.route(NITER));
        h.assertTrue(first.route(SULFUR) == ProcessCard.KEEP && first.defaultRoute() == ProcessCard.KEEP, "a route into the card itself or past the line was kept");
        h.assertTrue(second.route(SALTPETER) == ProcessCard.KEEP && second.defaultRoute() == 0, "the settling card's routes are " + second.route(SALTPETER) + ", " + second.defaultRoute());
        h.assertTrue(first.x() == AlchemyTableUI.CANVAS_W - AlchemyTableUI.CARD_W && first.y() == 0, "the card lies off the canvas at " + first.x() + ", " + first.y());
        h.assertTrue(first.designated(ProcessCard.SLOTS - 1).is(Items.SUGAR) && second.designated(0).is(Items.CLAY_BALL) && second.designated(1).isEmpty(),
                "the designations were not fitted to nine slots");
        h.assertTrue(first.made().equals(List.of(NITER, SULFUR)), "the wired products are not listed: " + first.made());
        h.succeed();
    }

    /**
     * A line whose steps leave their places out (or one of them) lays each card where the table puts a card of that
     * place by default; the table writes them down again with their places.
     */
    static void laysUnplacedCardsByDefault(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        var ops = h.getLevel().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        ProductionLine line = ProductionLine.CODEC.parse(ops, JsonParser.parseString(
                "{\"steps\": [{\"process\": \"distill\"}, {\"process\": \"settle\"}, {\"process\": \"ferment\", \"x\": 300}]}")).getOrThrow();
        h.assertTrue(table.lay(line), "the line was refused");
        for (int i = 0; i < 3; i++) {
            ProcessCard card = table.cards().get(i);
            int x = i == 2 ? 300 : AlchemyTableUI.defaultX(i);
            h.assertTrue(card.x() == x && card.y() == AlchemyTableUI.defaultY(i), "card " + i + " lies at " + card.x() + ", " + card.y());
        }
        Step written = table.line().steps().get(1);
        h.assertTrue(written.x().equals(Optional.of(AlchemyTableUI.defaultX(1))) && written.y().equals(Optional.of(AlchemyTableUI.defaultY(1))),
                "the table wrote its card's place down as " + written.x() + ", " + written.y());
        h.succeed();
    }

    /**
     * A table with an apparatus rack lays a line of six, the cards past the fourth going to the rack's places on the
     * canvas; a line of more than the racks make room for is refused.
     */
    static void laysAsManyAsTheRacksHold(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        h.setBlock(AlchemyGameTests.SIDE.above(), LogosMod.APPARATUS_RACK.get());
        Step unplaced = new Step(Process.SETTLE, Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), ProcessCard.KEEP, Optional.empty());
        h.assertFalse(table.lay(new ProductionLine(Collections.nCopies(7, unplaced))), "a line of seven was laid with one rack");
        h.assertTrue(table.lay(new ProductionLine(Collections.nCopies(6, unplaced))) && table.cards().size() == 6, "a line of six was not laid with one rack");
        ProcessCard sixth = table.cards().get(5);
        h.assertTrue(sixth.x() == AlchemyTableUI.defaultX(5) && sixth.y() == AlchemyTableUI.defaultY(5), "the sixth card lies at " + sixth.x() + ", " + sixth.y());
        h.succeed();
    }

    /**
     * A line survives JSON, the network and a saved manuscript unchanged; written by hand it needs only its processes, one to eight
     * of them; a card with more products and routes than a line holds (saved before routes were bounded) still writes one that saves.
     */
    static void codecRoundTrip(GameTestHelper h) {
        var registries = h.getLevel().registryAccess();
        var ops = registries.createSerializationContext(JsonOps.INSTANCE);
        ItemResource water = ItemResource.of(PotionContents.createItemStack(Items.POTION, Potions.WATER));
        ItemResource mash = ItemResource.of(LogosMod.RAW_MASH.get());
        ProductionLine line = new ProductionLine(List.of(
                new Step(Process.DISSOLVE, 5, 6, List.of(water, ItemResource.EMPTY, ItemResource.of(LogosMod.STARTER_CULTURE.get())), List.of(mash),
                        List.of(new ProcessCard.Route(mash, 1)), ProcessCard.PRODUCTS),
                brineLine().steps().get(1)));

        JsonElement json = ProductionLine.CODEC.encodeStart(ops, line).getOrThrow();
        h.assertTrue(line.equals(ProductionLine.CODEC.parse(ops, json).getOrThrow()), "JSON changed the line: " + json);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        ProductionLine.STREAM_CODEC.encode(buf, line);
        h.assertTrue(line.equals(ProductionLine.STREAM_CODEC.decode(buf)), "the network changed the line");
        ItemStack saved = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, AlchemyManuscriptItem.written(line)).getOrThrow()).getOrThrow();
        h.assertTrue(line.equals(saved.get(LogosMod.PRODUCTION_LINE.get())) && saved.getMaxStackSize() == 1, "saving the manuscript changed it: " + saved);

        ProductionLine plain = ProductionLine.CODEC.parse(ops, JsonParser.parseString("{\"steps\": [{\"process\": \"settle\"}]}")).getOrThrow();
        h.assertTrue(plain.equals(new ProductionLine(List.of(new Step(Process.SETTLE, Optional.empty(), Optional.empty(), List.of(), List.of(), List.of(), ProcessCard.KEEP, Optional.empty())))),
                "a step with only its process reads as " + plain);
        String nine = "{\"steps\": [" + String.join(", ", Collections.nCopies(ProductionLine.MOST_STEPS + 1, "{\"process\": \"settle\"}")) + "]}";
        h.assertTrue(ProductionLine.CODEC.parse(ops, JsonParser.parseString("{\"steps\": []}")).isError(), "a line of no steps was read");
        h.assertTrue(ProductionLine.CODEC.parse(ops, JsonParser.parseString(nine)).isError(), "a line of nine steps was read");

        List<ItemResource> many = BuiltInRegistries.ITEM.stream().filter(i -> i != Items.AIR).limit(ProcessCard.MAX_ROUTES + 1).map(ItemResource::of).toList();
        ProcessCard crowded = ProcessCard.of(new Step(Process.PURIFY, 0, 0, List.of(), many,
                many.stream().map(r -> new ProcessCard.Route(r, ProcessCard.PRODUCTS)).toList(), ProcessCard.KEEP));
        h.assertTrue(ItemStack.CODEC.encodeStart(ops, AlchemyManuscriptItem.written(new ProductionLine(List.of(crowded.plan())))).isSuccess(),
                "a card of " + crowded.made().size() + " products wrote a manuscript that does not save");
        h.succeed();
    }

    /** Two paper, an ink sac and saltpeter craft two blank alchemy manuscripts. */
    static void craftsManuscript(GameTestHelper h) {
        CraftingInput input = CraftingInput.of(2, 2, List.of(new ItemStack(Items.PAPER), new ItemStack(Items.INK_SAC),
                new ItemStack(LogosMod.SALTPETER.get()), new ItemStack(Items.PAPER)));
        ItemStack out = h.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, h.getLevel())
                .map(r -> r.value().assemble(input, h.getLevel().registryAccess())).orElse(ItemStack.EMPTY);
        h.assertTrue(out.is(LogosMod.ALCHEMY_MANUSCRIPT.get()) && out.getCount() == 2 && !out.has(LogosMod.PRODUCTION_LINE.get()), "the recipe made " + out);
        h.succeed();
    }
}
