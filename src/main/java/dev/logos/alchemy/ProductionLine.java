package dev.logos.alchemy;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.logos.block.AlchemyTableBlockEntity;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.neoforge.transfer.item.ItemResource;

/**
 * An alchemy table's production line written down apart from the table: its process cards in order
 * (routes name a card by its place in the line), each with where it lies on the canvas, what its
 * input slots designate, the products it lists and where they go. What the cards hold, and how far
 * they have got, is not part of it. An alchemy manuscript carries one; written by hand (or by a data
 * pack) it reads, for example (a card whose place is left out lies where the table puts a card by default):
 * <pre>{@code
 * {"steps": [{"process": "distill", "designations": [{"id": "logos:foul_brine"}],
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

    public static final Codec<ProductionLine> CODEC = RecordCodecBuilder.create(i -> i.group(
            Step.CODEC.listOf(1, MOST_STEPS).fieldOf("steps").forGetter(ProductionLine::steps)).apply(i, ProductionLine::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, ProductionLine> STREAM_CODEC = ByteBufCodecs.fromCodecWithRegistries(CODEC);

    public ProductionLine {
        steps = List.copyOf(steps);
    }

    /**
     * One card of a line: its process, its place on the canvas (left out, the table lays the card where
     * it puts a card of that place in the line by default), what its input slots designate (empty
     * for none), the products it lists (and so can be wired), the routes those products take
     * ({@link ProcessCard#KEEP}, {@link ProcessCard#PRODUCTS} or another card's place in the line) and
     * where the rest go.
     */
    public record Step(Process process, Optional<Integer> x, Optional<Integer> y, List<ItemResource> designations, List<ItemResource> products,
            List<ProcessCard.Route> routes, int defaultRoute) {
        public static final Codec<Step> CODEC = RecordCodecBuilder.create(i -> i.group(
                Process.CODEC.fieldOf("process").forGetter(Step::process),
                Codec.INT.optionalFieldOf("x").forGetter(Step::x),
                Codec.INT.optionalFieldOf("y").forGetter(Step::y),
                ItemResource.OPTIONAL_CODEC.listOf(0, ProcessCard.SLOTS).optionalFieldOf("designations", List.of()).forGetter(Step::designations),
                ItemResource.CODEC.listOf(0, ProcessCard.MAX_ROUTES).optionalFieldOf("products", List.of()).forGetter(Step::products),
                ProcessCard.Route.CODEC.listOf(0, ProcessCard.MAX_ROUTES).optionalFieldOf("routes", List.of()).forGetter(Step::routes),
                Codec.INT.optionalFieldOf("default_route", ProcessCard.KEEP).forGetter(Step::defaultRoute)).apply(i, Step::new));

        public Step {
            designations = List.copyOf(designations);
            products = List.copyOf(products);
            routes = List.copyOf(routes);
        }

        /** A step whose card lies at ({@code x}, {@code y}) on the canvas, as a table writes its cards down. */
        public Step(Process process, int x, int y, List<ItemResource> designations, List<ItemResource> products,
                List<ProcessCard.Route> routes, int defaultRoute) {
            this(process, Optional.of(x), Optional.of(y), designations, products, routes, defaultRoute);
        }
    }
}
