package dev.logos.gametest;

import java.util.List;
import java.util.Optional;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import dev.logos.LogosMod;
import dev.logos.alchemy.AlchemyManuscriptItem;
import dev.logos.alchemy.Process;
import dev.logos.alchemy.ProcessCard;
import dev.logos.alchemy.ProductionLine;
import dev.logos.block.AlchemyTableBlockEntity;
import dev.logos.net.AlchemyCardPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.storage.TagValueInput;
import net.neoforged.neoforge.transfer.item.ItemResource;

/** In-world tests for locking a process card to one data recipe: it makes that and nothing else, and the lock is kept wherever the card goes. */
final class CardRecipeLockGameTests {
    private CardRecipeLockGameTests() {}

    /** Starter culture from sugar, a mushroom and wheat (the richer), and from starter culture and wheat. */
    private static final ResourceKey<Recipe<?>> FROM_MUSHROOM = recipe("starter_culture_from_mushroom"), FROM_WHEAT = recipe("starter_culture_from_wheat");

    private static ResourceKey<Recipe<?>> recipe(String name) {
        return ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath(LogosMod.MODID, "alchemy/" + name));
    }

    private static int starter(ProcessCard card) {
        return AlchemyGameTests.count(card.outputs(), LogosMod.STARTER_CULTURE.get());
    }

    /**
     * Two fermentation cards hold sugar, a mushroom, two wheat and a starter culture. The free one makes
     * the richer recipe first and then the other; the one locked to starter culture and wheat makes only
     * that, and leaves the sugar and the mushroom. Locking an empty card designates the recipe's ingredients.
     */
    static void makesOnlyItsRecipe(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        table.setMana(10);
        ProcessCard free = table.addCard(Process.FERMENT), locked = table.addCard(Process.FERMENT);
        h.assertTrue(locked.lock(h.getLevel(), FROM_WHEAT) && FROM_WHEAT.equals(locked.recipe()), "the card was not locked");
        h.assertTrue(locked.designated(0).is(LogosMod.STARTER_CULTURE.get()) && locked.designated(1).is(Items.WHEAT) && locked.designated(2).isEmpty(),
                "locking did not designate the recipe's ingredients");
        for (ProcessCard card : List.of(free, locked)) {
            AlchemyGameTests.put(card.inputs(), new ItemStack(LogosMod.STARTER_CULTURE.get()));
            AlchemyGameTests.put(card.inputs(), new ItemStack(Items.WHEAT, 2));
            AlchemyGameTests.put(card.inputs(), new ItemStack(Items.SUGAR));
            AlchemyGameTests.put(card.inputs(), new ItemStack(Items.RED_MUSHROOM));
        }
        h.succeedWhen(() -> {
            h.assertTrue(starter(free) == 6 && AlchemyGameTests.count(free.inputs(), Items.SUGAR) == 0, "the free card made " + starter(free) + " of 6");
            h.assertTrue(starter(locked) == 3, "the locked card made " + starter(locked) + " starter culture, not 3");
            h.assertTrue(AlchemyGameTests.count(locked.inputs(), Items.SUGAR) == 1 && AlchemyGameTests.count(locked.inputs(), Items.RED_MUSHROOM) == 1,
                    "the locked card made the richer recipe");
        });
    }

    /**
     * A card locked to the richer recipe, holding only starter culture and wheat, waits and says what that
     * recipe lacks, while a free card beside it makes starter culture from the same; a tag ingredient (the mushroom) is not designated.
     */
    static void waitsInsteadOfFallingBack(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        table.setMana(10);
        ProcessCard free = table.addCard(Process.FERMENT), locked = table.addCard(Process.FERMENT);
        locked.lock(h.getLevel(), FROM_MUSHROOM);
        h.assertTrue(locked.designated(0).is(Items.SUGAR) && locked.designated(1).is(Items.WHEAT) && locked.designated(2).isEmpty(),
                "the plain ingredients were not designated, or the mushroom tag was");
        for (ProcessCard card : List.of(free, locked)) {
            AlchemyGameTests.put(card.inputs(), new ItemStack(LogosMod.STARTER_CULTURE.get()));
            AlchemyGameTests.put(card.inputs(), new ItemStack(Items.WHEAT));
        }
        h.succeedWhen(() -> {
            h.assertTrue(starter(free) == 3, "the free card has not made its starter culture yet");
            h.assertTrue(starter(locked) == 0 && AlchemyGameTests.count(locked.inputs(), LogosMod.STARTER_CULTURE.get()) == 1, "the locked card fell back to another recipe");
            String said = locked.status().toString();
            h.assertTrue(said.contains("logos.alchemy_card.missing") && said.contains("item.minecraft.sugar"), "the locked card does not say it lacks sugar: " + said);
        });
    }

    /** The lock is saved with the table (an old card without one loads free), written into a manuscript, and laid out again from it. */
    static void survivesSaveAndManuscript(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        table.addCard(Process.FERMENT).lock(h.getLevel(), FROM_WHEAT);
        table.addCard(Process.FERMENT);
        var registries = h.getLevel().registryAccess();
        AlchemyTableBlockEntity copy = new AlchemyTableBlockEntity(table.getBlockPos(), table.getBlockState());
        copy.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, registries, table.saveCustomOnly(registries)));
        h.assertTrue(FROM_WHEAT.equals(copy.cards().get(0).recipe()) && copy.cards().get(1).recipe() == null, "the locks were not saved as they were");

        ProductionLine line = table.line();
        h.assertTrue(line.steps().get(0).recipe().equals(Optional.of(FROM_WHEAT)) && line.steps().get(1).recipe().isEmpty(), "the line reads " + line);
        var ops = registries.createSerializationContext(JsonOps.INSTANCE);
        ItemStack manuscript = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, AlchemyManuscriptItem.written(line)).getOrThrow()).getOrThrow();
        ProductionLine written = manuscript.get(LogosMod.PRODUCTION_LINE.get());
        h.assertTrue(line.equals(written), "the manuscript holds " + written);
        table.removeCard(1);
        table.removeCard(0);
        h.assertTrue(table.lay(written) && FROM_WHEAT.equals(table.cards().get(0).recipe()) && table.cards().get(1).recipe() == null, "laying the line lost the lock");

        ProductionLine byHand = ProductionLine.CODEC.parse(ops, JsonParser.parseString(
                "{\"steps\": [{\"process\": \"ferment\", \"recipe\": \"logos:alchemy/starter_culture_from_wheat\"}]}")).getOrThrow();
        h.assertTrue(byHand.steps().getFirst().recipe().equals(Optional.of(FROM_WHEAT)), "a hand-written lock reads " + byHand);
        h.succeed();
    }

    /**
     * Locking from the screen goes through the same gate as other card edits, and only to a data recipe
     * of the card's process: not another process's, not a crafting recipe, not one that does not exist.
     */
    static void refusesAnotherProcess(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        ProcessCard card = table.addCard(Process.FERMENT);
        BlockPos pos = h.absolutePos(AlchemyGameTests.MAIN);
        ServerPlayer p = EditPayloadGameTests.playerAt(h, 1.5, 2.5);
        AlchemyCardPayload.handle(AlchemyCardPayload.lock(pos, 0, FROM_WHEAT), EditPayloadGameTests.from(p));
        h.assertTrue(card.recipe() == null, "a player without the table's screen open locked the card");
        EditAccessGameTests.openMenu(p, pos);

        List<ResourceKey<Recipe<?>>> refused = List.of(recipe("mercury_from_redstone"),
                ResourceKey.create(Registries.RECIPE, Identifier.withDefaultNamespace("bread")), recipe("no_such_recipe"));
        for (ResourceKey<Recipe<?>> key : refused) {
            AlchemyCardPayload.handle(AlchemyCardPayload.lock(pos, 0, key), EditPayloadGameTests.from(p));
            h.assertTrue(card.recipe() == null && card.designated(0).isEmpty(), "the fermentation card was locked to " + key);
        }
        // Sent as a client sends it, through the packet's codec.
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), h.getLevel().registryAccess());
        try {
            AlchemyCardPayload.CODEC.encode(buffer, AlchemyCardPayload.lock(pos, 0, FROM_WHEAT));
            AlchemyCardPayload.handle(AlchemyCardPayload.CODEC.decode(buffer), EditPayloadGameTests.from(p));
        } finally {
            buffer.release();
        }
        h.assertTrue(FROM_WHEAT.equals(card.recipe()), "a recipe of the card's own process was refused");
        AlchemyCardPayload.handle(AlchemyCardPayload.lock(pos, 0, null), EditPayloadGameTests.from(p));
        h.assertTrue(card.recipe() == null && card.designated(0).equals(ItemResource.of(LogosMod.STARTER_CULTURE.get())),
                "unlocking did not free the card, or took its designations");
        h.succeed();
    }

    /** A card laid locked to a recipe that is not there (a data pack took it away) keeps the lock, makes nothing and says why. */
    static void lockedToAMissingRecipeWaits(GameTestHelper h) {
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        table.setMana(10);
        ResourceKey<Recipe<?>> gone = recipe("no_such_recipe");
        table.lay(new ProductionLine(List.of(new ProductionLine.Step(Process.FERMENT, 0, 0, List.of(), List.of(), List.of(), ProcessCard.KEEP, Optional.of(gone)))));
        ProcessCard card = table.cards().getFirst();
        AlchemyGameTests.put(card.inputs(), new ItemStack(LogosMod.STARTER_CULTURE.get()));
        AlchemyGameTests.put(card.inputs(), new ItemStack(Items.WHEAT));
        h.succeedWhen(() -> {
            h.assertTrue(card.status().toString().contains("logos.alchemy_card.recipe_gone"), "the card says " + card.status());
            h.assertTrue(gone.equals(card.recipe()) && starter(card) == 0, "the card dropped its lock or made something");
        });
    }
}
