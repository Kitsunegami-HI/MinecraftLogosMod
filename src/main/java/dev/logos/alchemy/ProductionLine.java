package dev.logos.alchemy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.logos.block.AlchemyTableBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.Recipe;
import net.neoforged.neoforge.transfer.item.ItemResource;

/**
 * An alchemy table's production line written down apart from the table: its process cards in order
 * (routes name a card by its place in the line), each with where it lies on the canvas, what its
 * input slots designate, the products it lists and where they go, and the recipe it is locked to, if
 * any. What the cards hold, and how far they have got, is not part of it. An alchemy manuscript
 * carries one; written by hand (or by a data pack) it reads, for example (a card whose place is left out lies where
 * the table puts a card by default):
 * <pre>{@code
 * {"steps": [{"process": "distill", "recipe": "logos:alchemy/sulfur_from_foul_brine", "designations": [{"id": "logos:foul_brine"}],
 *             "routes": [{"product": {"id": "logos:niter_mother_liquor"}, "target": 1}], "default_route": -1},
 *            {"process": "settle", "x": 150}]}
 * }</pre>
 */
public record ProductionLine(List<Step> steps) {
    /**
     * The most steps a line has: the most cards a table can hold ({@link AlchemyTableBlockEntity#MOST_CARDS}, with an
     * apparatus rack over each half). A line of more could never be laid out.
     */
    public static final int MOST_STEPS = AlchemyTableBlockEntity.MOST_CARDS;
    /** The cards each apparatus rack on a table makes room for. */
    private static final int RACK_CARDS = 2;

    public static final Codec<ProductionLine> CODEC = RecordCodecBuilder.create(i -> i.group(
            Step.CODEC.listOf(1, MOST_STEPS).fieldOf("steps").forGetter(ProductionLine::steps)).apply(i, ProductionLine::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, ProductionLine> STREAM_CODEC = ByteBufCodecs.fromCodecWithRegistries(CODEC);

    public ProductionLine {
        steps = List.copyOf(steps);
    }

    /** What the line starts from: whatever its cards designate that none of them makes, in the order designated. */
    public List<ItemResource> startingItems() {
        Set<ItemResource> made = new HashSet<>();
        for (Step step : steps) made.addAll(step.products());
        List<ItemResource> out = new ArrayList<>();
        for (Step step : steps) {
            for (ItemResource d : step.designations()) if (!d.isEmpty() && !made.contains(d) && !out.contains(d)) out.add(d);
        }
        return out;
    }

    /** The apparatus racks a table needs to hold every card of the line. */
    public int racks() {
        return racksFor(steps.size());
    }

    /** The apparatus racks a table needs to hold {@code cards} cards: it has room for four, and two more for each rack. */
    public static int racksFor(int cards) {
        return Math.max(0, cards - AlchemyTableBlockEntity.MAX_CARDS + RACK_CARDS - 1) / RACK_CARDS;
    }

    /**
     * One card of a line: its process, its place on the canvas (left out, the table lays the card where
     * it puts a card of that place in the line by default), what its input slots designate (empty
     * for none), the products it lists (and so can be wired), the routes those products take
     * ({@link ProcessCard#KEEP}, {@link ProcessCard#PRODUCTS} or another card's place in the line),
     * where the rest go, and the data recipe it is locked to (left out, it makes whatever fits).
     */
    public record Step(Process process, Optional<Integer> x, Optional<Integer> y, List<ItemResource> designations, List<ItemResource> products,
            List<ProcessCard.Route> routes, int defaultRoute, Optional<ResourceKey<Recipe<?>>> recipe) {
        public static final Codec<Step> CODEC = RecordCodecBuilder.create(i -> i.group(
                Process.CODEC.fieldOf("process").forGetter(Step::process),
                Codec.INT.optionalFieldOf("x").forGetter(Step::x),
                Codec.INT.optionalFieldOf("y").forGetter(Step::y),
                ItemResource.OPTIONAL_CODEC.listOf(0, ProcessCard.SLOTS).optionalFieldOf("designations", List.of()).forGetter(Step::designations),
                ItemResource.CODEC.listOf(0, ProcessCard.MAX_ROUTES).optionalFieldOf("products", List.of()).forGetter(Step::products),
                ProcessCard.Route.CODEC.listOf(0, ProcessCard.MAX_ROUTES).optionalFieldOf("routes", List.of()).forGetter(Step::routes),
                Codec.INT.optionalFieldOf("default_route", ProcessCard.KEEP).forGetter(Step::defaultRoute),
                ResourceKey.codec(Registries.RECIPE).optionalFieldOf("recipe").forGetter(Step::recipe)).apply(i, Step::new));

        public Step {
            designations = List.copyOf(designations);
            products = List.copyOf(products);
            routes = List.copyOf(routes);
        }

        /** A step whose card lies at ({@code x}, {@code y}) on the canvas, as a table writes its cards down. */
        public Step(Process process, int x, int y, List<ItemResource> designations, List<ItemResource> products,
                List<ProcessCard.Route> routes, int defaultRoute, Optional<ResourceKey<Recipe<?>>> recipe) {
            this(process, Optional.of(x), Optional.of(y), designations, products, routes, defaultRoute, recipe);
        }

        /** A step whose card lies at ({@code x}, {@code y}) and is not locked to a recipe. */
        public Step(Process process, int x, int y, List<ItemResource> designations, List<ItemResource> products,
                List<ProcessCard.Route> routes, int defaultRoute) {
            this(process, x, y, designations, products, routes, defaultRoute, Optional.empty());
        }
    }
}
