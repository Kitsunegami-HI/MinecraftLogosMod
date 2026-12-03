package dev.logos.gametest;

import static dev.logos.gametest.AlchemyGameTests.MAIN;
import static dev.logos.gametest.AlchemyGameTests.SIDE;
import static dev.logos.gametest.AlchemyGameTests.count;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import com.google.gson.JsonParser;

import dev.logos.LogosMod;
import dev.logos.alchemy.AlchemyRecipe;
import dev.logos.alchemy.CultivationRecipe;
import dev.logos.alchemy.EmeraldTablet;
import dev.logos.alchemy.EmeraldTabletItem;
import dev.logos.alchemy.JarPlant;
import dev.logos.alchemy.Process;
import dev.logos.alchemy.ProductionLine;
import dev.logos.alchemy.ProductionLine.Step;
import dev.logos.block.AlchemyTableBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

/**
 * Every emerald tablet the mod ships makes what it is named for: laid from the tablet onto a table with the blocks
 * (and apparatus racks) its cards need, and stocked with just what its locked recipes take for one target, worked back
 * card by card, plus water and mana, it puts its target in the product area. One test per tablet, made from the tablet
 * files; then the rules that bind the tablets together, and where they are found.
 */
final class EmeraldTabletGameTests {
    /** Where the shipped tablets lie among the mod's resources. */
    private static final String FOLDER = "data/" + LogosMod.MODID + "/" + LogosMod.MODID + "/emerald_tablet";
    /** The longest lines craft one card after another for most of a minute. */
    static final int TICKS = 1200;
    private static final Identifier RACK = Identifier.fromNamespaceAndPath(LogosMod.MODID, "apparatus_rack");
    /** The apparatus racks each tablet's test needs, by test name. */
    private static final Map<String, Integer> RACKS = new HashMap<>();

    private EmeraldTabletGameTests() {}

    /** Registers one test per tablet file the mod ships; returns their names. */
    static List<String> register(DeferredRegister<Consumer<GameTestHelper>> functions) {
        Map<String, Integer> steps = new TreeMap<>();
        ModList.get().getModFileById(LogosMod.MODID).getFile().getContents().visitContent(FOLDER, (path, resource) -> {
            if (!path.endsWith(".json")) return;
            try (Reader in = resource.bufferedReader()) {
                steps.put(path.substring(path.lastIndexOf('/') + 1, path.length() - ".json".length()),
                        JsonParser.parseReader(in).getAsJsonObject().getAsJsonObject("line").getAsJsonArray("steps").size());
            } catch (IOException e) {
                throw new IllegalStateException("Could not read " + path, e);
            }
        });
        List<String> names = new ArrayList<>();
        steps.forEach((id, cards) -> {
            String name = "emerald_tablet_makes_" + id;
            ResourceKey<EmeraldTablet> key = ResourceKey.create(EmeraldTablet.REGISTRY, Identifier.fromNamespaceAndPath(LogosMod.MODID, id));
            functions.register(name, () -> h -> makes(h, key));
            RACKS.put(name, ProductionLine.racksFor(cards));
            names.add(name);
        });
        return names;
    }

    /** Whether test {@code name} can run here: a tablet that needs apparatus racks only where the game has them. */
    static boolean runnable(String name) {
        return RACKS.getOrDefault(name, 0) == 0 || BuiltInRegistries.BLOCK.containsKey(RACK);
    }

    private static void makes(GameTestHelper h, ResourceKey<EmeraldTablet> key) {
        Holder<EmeraldTablet> holder = h.getLevel().registryAccess().lookupOrThrow(EmeraldTablet.REGISTRY).getOrThrow(key);
        EmeraldTablet tablet = holder.value();
        ProductionLine line = tablet.line(h.getLevel().registryAccess());
        h.assertTrue(line != null, key.identifier() + " does not read");
        AlchemyTableBlockEntity table = AlchemyGameTests.placeTable(h);
        Set<Process> processes = line.steps().stream().map(Step::process).collect(Collectors.toSet());
        if (processes.contains(Process.CALCINE)) h.setBlock(SIDE.east(), Blocks.BLAST_FURNACE);
        if (processes.contains(Process.PURIFY)) h.setBlock(MAIN.west(), Blocks.CAULDRON);
        if (processes.contains(Process.SUBLIME)) {
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) h.setBlock(MAIN.north().offset(x, -1, z), Blocks.IRON_BLOCK);
            h.setBlock(MAIN.north(), Blocks.BEACON);
        }
        for (BlockPos half : List.of(MAIN, SIDE).subList(0, line.racks())) h.setBlock(half.above(), BuiltInRegistries.BLOCK.getValue(RACK));

        @SuppressWarnings("removal")
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        ItemStack stack = EmeraldTabletItem.of(holder);
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(h.absolutePos(SIDE)), Direction.UP, h.absolutePos(SIDE), false);
        h.assertTrue(h.getBlockState(SIDE).useItemOn(stack, h.getLevel(), p, InteractionHand.MAIN_HAND, hit) == InteractionResult.SUCCESS
                && table.cards().size() == line.steps().size(), key.identifier() + " was not laid on the table");
        h.assertTrue(p.getMainHandItem() == stack && stack.getCount() == 1, "laying the tablet used it up");
        h.assertTrue(table.cards().stream().allMatch(c -> c.recipe() != null), "a card of " + key.identifier() + " is not locked");

        Bill bill = bill(h.getLevel(), line, tablet.target().value());
        try (Transaction tx = Transaction.openRoot()) {
            bill.items().forEach((what, n) -> h.assertTrue(table.rawArea().insert(what, n, tx) == n, "no room for " + n + " " + what));
            h.assertTrue(table.tank().insert(FluidResource.of(Fluids.WATER), bill.water(), tx) == bill.water(), "no room for " + bill.water() + " mB of water");
            tx.commit();
        }
        h.onEachTick(() -> table.setMana(AlchemyTableBlockEntity.MAX_MANA));
        Item target = tablet.target().value();
        h.succeedWhen(() -> h.assertTrue(count(table.productArea(), target) > 0, key.identifier() + " made no " + target + " from " + bill
                + "; its cards say " + table.cards().stream().map(c -> c.process + ": " + c.status().getString()).toList()));
    }

    /** What one target takes: the things the line starts from, by count, and the water. */
    private record Bill(Map<ItemResource, Integer> items, int water) {}

    /**
     * Works one target back through the line, the cards that take a thing before the card that makes it: each card crafts
     * enough of its locked recipe for what is wanted of it, and wants what it takes of the card that feeds it, or of the
     * table's stock when no card does. A tag's ingredient is taken as the first item the card designates for it.
     */
    private static Bill bill(ServerLevel level, ProductionLine line, Item target) {
        List<Step> steps = line.steps();
        Map<ItemResource, Integer> wanted = new HashMap<>(Map.of(ItemResource.of(target), 1));
        Map<ItemResource, Integer> stock = new LinkedHashMap<>();
        int water = 0;
        for (int i : takersFirst(steps)) {
            int card = i;
            Step step = steps.get(i);
            AlchemyRecipe recipe = (AlchemyRecipe) level.recipeAccess().byKey(step.recipe().orElseThrow()).map(RecipeHolder::value).orElseThrow();
            int crafts = 0;
            for (ItemStackTemplate result : recipe.results()) crafts = Math.max(crafts, Math.ceilDiv(wanted.getOrDefault(ItemResource.of(result), 0), result.count()));
            for (SizedIngredient need : recipe.ingredients()) {
                ItemResource what = step.designations().stream().filter(d -> !d.isEmpty() && need.ingredient().test(d.toStack())).findFirst()
                        .orElseThrow(() -> new IllegalStateException("card " + card + " designates nothing for " + need));
                boolean fed = steps.stream().anyMatch(s -> s.routes().stream().anyMatch(r -> r.target() == card && r.product().equals(what)));
                (fed ? wanted : stock).merge(what, crafts * need.count(), Integer::sum);
            }
            water += crafts * recipe.fluid().map(SizedFluidIngredient::amount).orElse(0);
        }
        return new Bill(stock, water);
    }

    /** The cards in an order where every card comes after all the cards it hands its products to. */
    private static List<Integer> takersFirst(List<Step> steps) {
        List<Integer> order = new ArrayList<>();
        while (order.size() < steps.size()) {
            int before = order.size();
            for (int i = 0; i < steps.size(); i++) {
                if (!order.contains(i) && steps.get(i).routes().stream().allMatch(r -> r.target() < 0 || order.contains(r.target()))) order.add(i);
            }
            if (order.size() == before) throw new IllegalStateException("the line's routes go round in a circle");
        }
        return order;
    }

    /**
     * Every Logos thing a tablet starts from is what a tablet of a lower tier makes, or grows in a cultivation jar, so each
     * tablet is reached from vanilla things through the others; and every tablet has a test that lays it.
     */
    static void startFromLowerTiers(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        List<EmeraldTablet> tablets = level.registryAccess().lookupOrThrow(EmeraldTablet.REGISTRY).listElements().map(Holder::value).toList();
        h.assertTrue(tablets.size() == RACKS.size(), tablets.size() + " tablets loaded, " + RACKS.size() + " tested");
        Set<Item> grown = grownInJars(level, h.absolutePos(MAIN));
        for (EmeraldTablet tablet : tablets) {
            ProductionLine line = tablet.line(level.registryAccess());
            h.assertTrue(line != null, "the tablet of " + tablet.target().getRegisteredName() + " does not read");
            for (ItemResource start : line.startingItems()) {
                if (!BuiltInRegistries.ITEM.getKey(start.getItem()).getNamespace().equals(LogosMod.MODID) || grown.contains(start.getItem())) continue;
                h.assertTrue(tablets.stream().anyMatch(o -> o.tier() < tablet.tier() && o.target().value() == start.getItem()),
                        "the tablet of " + tablet.target().getRegisteredName() + " (tier " + tablet.tier() + ") starts from " + start
                                + ", which no tablet of a lower tier makes and no jar grows");
            }
        }
        h.succeed();
    }

    /** What cultivation jars yield: each recipe's harvest, or the ripe plant's loot (taken a few times, as it varies). */
    private static Set<Item> grownInJars(ServerLevel level, BlockPos pos) {
        Set<Item> grown = new HashSet<>();
        for (RecipeHolder<CultivationRecipe> r : level.recipeAccess().recipeMap().byType(LogosMod.CULTIVATION_RECIPE.get())) {
            r.value().harvest().forEach(t -> grown.add(t.item().value()));
            r.value().seed().items().forEach(seed -> {
                JarPlant plant = r.value().jarPlant(new ItemStack(seed));
                if (plant == null) return;
                for (int n = 0; n < 8; n++) Block.getDrops(plant.state(plant.maxAge()), level, pos, null).forEach(s -> grown.add(s.getItem()));
            });
        }
        return grown;
    }

    /**
     * Warlocks offer every tablet, each by chance, at the level its tier asks: the first two tiers at the first two levels,
     * the next two at the next, the rest at master. Chests hold every tablet too: the low tiers in dungeons, mineshafts and
     * temples, the middle ones in strongholds and mansions, the top ones in ancient cities, end cities and bastions.
     */
    static void tradedAndLooted(GameTestHelper h) {
        Map<Holder<EmeraldTablet>, Set<Integer>> offered = new HashMap<>();
        for (int level = 1; level <= 5; level++) {
            for (int n = 0; n < 80; n++) {
                for (MerchantOffer o : WarlockGameTests.offers(h, level)) {
                    Holder<EmeraldTablet> tablet = o.getResult().get(LogosMod.EMERALD_TABLET.get());
                    if (tablet != null) offered.computeIfAbsent(tablet, t -> new HashSet<>()).add(level);
                }
            }
        }
        Map<String, Set<Holder<EmeraldTablet>>> looted = new LinkedHashMap<>();
        for (String chest : List.of("simple_dungeon", "abandoned_mineshaft", "desert_pyramid", "jungle_temple", "stronghold_library", "stronghold_corridor",
                "stronghold_crossing", "woodland_mansion", "ancient_city", "end_city_treasure", "bastion_treasure")) {
            Set<Holder<EmeraldTablet>> found = new HashSet<>();
            LootTable loot = h.getLevel().getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, Identifier.withDefaultNamespace("chests/" + chest)));
            LootParams context = new LootParams.Builder(h.getLevel()).withParameter(LootContextParams.ORIGIN, h.absoluteVec(new Vec3(1, 1, 1))).create(LootContextParamSets.CHEST);
            for (int n = 0; n < 300; n++) loot.getRandomItems(context, s -> {
                Holder<EmeraldTablet> tablet = s.get(LogosMod.EMERALD_TABLET.get());
                if (tablet != null) found.add(tablet);
            });
            looted.put(chest, found);
        }
        for (Holder.Reference<EmeraldTablet> tablet : h.getLevel().registryAccess().lookupOrThrow(EmeraldTablet.REGISTRY).listElements().toList()) {
            int tier = tablet.value().tier();
            h.assertTrue(Set.of(Math.min(tier, 5)).equals(offered.get(tablet)), tablet.key().identifier() + " (tier " + tier + ") offered at levels " + offered.get(tablet));
            h.assertTrue(looted.values().stream().anyMatch(found -> found.contains(tablet)), "no chest held " + tablet.key().identifier());
            h.assertTrue(tier <= 2 || !looted.get("simple_dungeon").contains(tablet), "a dungeon chest held " + tablet.key().identifier());
            h.assertTrue(tier >= 5 || !looted.get("ancient_city").contains(tablet), "an ancient city chest held " + tablet.key().identifier());
        }
        h.succeed();
    }
}
