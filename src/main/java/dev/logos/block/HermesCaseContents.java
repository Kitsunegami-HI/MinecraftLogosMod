package dev.logos.block;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.logos.alchemy.GreatWork;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.transfer.IndexModifier;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.resource.ResourceStack;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

/**
 * What a Hermes case holds, as its block keeps it and its item carries it ({@code logos:case_contents}):
 * a compartment for each 伟大功业 item but the case itself, which takes only that item, and
 * {@link #GENERAL} general slots, which take anything that may go inside a container. Every slot holds
 * {@link #STACKS} of its thing's stacks. Handlers number the slots the same way, the compartments first
 * in the tab's order, then the general slots; saved, a compartment is named by its item, so a list that
 * grows never moves what is kept.
 */
public record HermesCaseContents(Map<Item, ResourceStack<ItemResource>> compartments, Map<Integer, ResourceStack<ItemResource>> general) {
    /** The general slots: a large chest's worth. */
    public static final int GENERAL = 54;
    /** How many of its thing's own stacks a slot holds (1024 of what stacks to 64, 16 of what does not stack). */
    public static final int STACKS = 16;
    public static final HermesCaseContents EMPTY = new HermesCaseContents(Map.of(), Map.of());
    private static final ResourceStack<ItemResource> NOTHING = new ResourceStack<>(ItemResource.EMPTY, 0);

    private static final MapCodec<ResourceStack<ItemResource>> STACK_FIELDS = RecordCodecBuilder.mapCodec(i -> i.group(
            ItemResource.CODEC.fieldOf("resource").forGetter(ResourceStack::resource),
            ExtraCodecs.POSITIVE_INT.fieldOf("amount").forGetter(ResourceStack::amount)).apply(i, ResourceStack::new));
    private static final Codec<ResourceStack<ItemResource>> STACK = STACK_FIELDS.codec();

    /** A general slot as saved: its number and what lies in it. */
    private record Kept(int slot, ResourceStack<ItemResource> stack) {
        static final Codec<Kept> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.intRange(0, GENERAL - 1).fieldOf("slot").forGetter(Kept::slot),
                STACK_FIELDS.forGetter(Kept::stack)).apply(i, Kept::new));
    }

    /** Written in a fixed order (items by registry number, slots by number), so a case is written the same on every side. */
    public static final Codec<HermesCaseContents> CODEC = RecordCodecBuilder.create(i -> i.group(
            STACK.listOf().xmap(list -> list.stream().collect(Collectors.toMap(s -> s.resource().getItem(), Function.identity(), (a, b) -> a)),
                    map -> map.values().stream().sorted(Comparator.comparingInt(s -> BuiltInRegistries.ITEM.getId(s.resource().getItem()))).toList())
                    .optionalFieldOf("compartments", Map.of()).forGetter(HermesCaseContents::compartments),
            Kept.CODEC.listOf().xmap(list -> list.stream().collect(Collectors.toMap(Kept::slot, Kept::stack, (a, b) -> a)),
                    map -> map.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(e -> new Kept(e.getKey(), e.getValue())).toList())
                    .optionalFieldOf("general", Map.of()).forGetter(HermesCaseContents::general)).apply(i, HermesCaseContents::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, HermesCaseContents> STREAM_CODEC = ByteBufCodecs.fromCodecWithRegistries(CODEC);

    public HermesCaseContents {
        compartments = Map.copyOf(compartments);
        general = Map.copyOf(general);
    }

    /** Worked out when first asked for, once every item exists. */
    private static final class Roster {
        static final List<Item> ITEMS = GreatWork.items().stream().map(ItemLike::asItem).filter(item -> !(item instanceof HermesCaseItem)).toList();
    }

    /** The compartments' items, in slot order: the 伟大功业 list without the case. */
    public static List<Item> compartmentItems() {
        return Roster.ITEMS;
    }

    /** How many slots a case has, compartments and general together. */
    public static int size() {
        return Roster.ITEMS.size() + GENERAL;
    }

    /** The first general slot. */
    public static int firstGeneral() {
        return Roster.ITEMS.size();
    }

    /** What may lie in {@code slot}: its compartment's item, or in a general slot anything that may go inside a container (not a case, not a shulker box). */
    public static boolean isValid(int slot, ItemResource resource) {
        return slot < firstGeneral() ? resource.is(Roster.ITEMS.get(slot)) : resource.toStack().canFitInsideContainerItems();
    }

    /** How much of {@code resource} fits in {@code slot}: sixteen of its stacks (for nothing in particular, of the compartment's item, or of 64). */
    public static int capacity(int slot, ItemResource resource) {
        if (!resource.isEmpty()) return resource.getMaxStackSize() * STACKS;
        return (slot < firstGeneral() ? Roster.ITEMS.get(slot).getDefaultMaxStackSize() : Item.DEFAULT_MAX_STACK_SIZE) * STACKS;
    }

    /** What lies in {@code slot}; an empty stack for nothing. */
    public ResourceStack<ItemResource> get(int slot) {
        ResourceStack<ItemResource> held = slot < firstGeneral() ? compartments.get(Roster.ITEMS.get(slot)) : general.get(slot - firstGeneral());
        return held == null ? NOTHING : held;
    }

    /** These contents with {@code amount} of {@code resource} in {@code slot} (none: the slot emptied). */
    public HermesCaseContents with(int slot, ItemResource resource, int amount) {
        boolean empty = resource.isEmpty() || amount <= 0;
        if (slot < firstGeneral()) {
            Map<Item, ResourceStack<ItemResource>> now = new HashMap<>(compartments);
            if (empty) now.remove(Roster.ITEMS.get(slot));
            else now.put(Roster.ITEMS.get(slot), new ResourceStack<>(resource, amount));
            return new HermesCaseContents(now, general);
        }
        Map<Integer, ResourceStack<ItemResource>> now = new HashMap<>(general);
        if (empty) now.remove(slot - firstGeneral());
        else now.put(slot - firstGeneral(), new ResourceStack<>(resource, amount));
        return new HermesCaseContents(compartments, now);
    }

    /** Whether the case holds nothing at all. */
    public boolean isEmpty() {
        return compartments.isEmpty() && general.isEmpty();
    }

    /** Everything held, in stacks no larger than vanilla's, for when the case is destroyed and spills. */
    public Stream<ItemStack> stacks() {
        return Stream.concat(compartments.values().stream(), general.values().stream()).flatMap(s -> {
            int max = s.resource().getMaxStackSize();
            return IntStream.range(0, (s.amount() + max - 1) / max).mapToObj(n -> s.resource().toStack(Math.min(max, s.amount() - n * max)));
        });
    }

    /** A case's slots, set down or in hand: a handler whose slots can also be set outright, as a screen's slots are. */
    public interface Slots extends ResourceHandler<ItemResource>, IndexModifier<ItemResource> {}

    /**
     * Puts {@code resource} into a case's {@code handler} where a player would look for it: its compartment,
     * then general slots already holding it, then empty ones. Returns how much went in.
     */
    static int insert(Slots handler, ItemResource resource, int amount, TransactionContext tx) {
        int in = 0, compartment = Roster.ITEMS.indexOf(resource.getItem());
        if (compartment >= 0) in = handler.insert(compartment, resource, amount, tx);
        for (int pass = 0; pass < 2 && in < amount; pass++) {
            for (int slot = firstGeneral(); slot < handler.size() && in < amount; slot++) {
                if (handler.getResource(slot).isEmpty() == (pass == 1)) in += handler.insert(slot, resource, amount - in, tx);
            }
        }
        return in;
    }
}
