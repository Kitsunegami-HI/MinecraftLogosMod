package dev.logos.alchemy;

import java.util.Optional;

import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.logos.LogosMod;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.RegistryFixedCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.Item;

/**
 * 翠玉残笺: a production line written out beforehand, named for the thing it makes, every card locked to
 * its recipe. Tablets are data ({@code data/<ns>/logos/emerald_tablet/<id>.json}, synced to clients), so
 * packs can add their own. {@code tier} ranks a tablet among the others: the first tier starts from
 * vanilla things, a higher one from the targets of lower tiers (or from what grows in a cultivation jar),
 * and it decides where a tablet is found.
 * <pre>{@code
 * {"target": "logos:raw_mash", "tier": 1,
 *  "line": {"steps": [{"process": "ferment", "recipe": "logos:alchemy/starter_culture_from_mushroom", …}, …]}}
 * }</pre>
 * The line is read ({@link ProductionLine#CODEC}) the first time it is wanted: tablets load before items know their
 * components, and a line's designations are exact items, which need them.
 */
public final class EmeraldTablet {
    public static final ResourceKey<Registry<EmeraldTablet>> REGISTRY =
            ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath(LogosMod.MODID, "emerald_tablet"));
    public static final Codec<EmeraldTablet> CODEC = RecordCodecBuilder.create(i -> i.group(
            net.minecraft.core.registries.BuiltInRegistries.ITEM.holderByNameCodec().fieldOf("target").forGetter(EmeraldTablet::target),
            ExtraCodecs.POSITIVE_INT.fieldOf("tier").forGetter(EmeraldTablet::tier),
            Codec.PASSTHROUGH.fieldOf("line").forGetter(t -> t.written)).apply(i, EmeraldTablet::new));
    /** A tablet as an item names it: by its id in the registry. */
    public static final Codec<Holder<EmeraldTablet>> HOLDER_CODEC = RegistryFixedCodec.create(REGISTRY);
    public static final StreamCodec<RegistryFriendlyByteBuf, Holder<EmeraldTablet>> HOLDER_STREAM_CODEC = ByteBufCodecs.holderRegistry(REGISTRY);

    private final Holder<Item> target;
    private final int tier;
    private final Dynamic<JsonElement> written;
    /** The line once read (empty if it would not read); null until it is first wanted. */
    private volatile @Nullable Optional<ProductionLine> line;

    private EmeraldTablet(Holder<Item> target, int tier, Dynamic<?> written) {
        this.target = target;
        this.tier = tier;
        this.written = written.convert(JsonOps.INSTANCE);
    }

    /** What the line makes, and the tablet is named for. */
    public Holder<Item> target() {
        return target;
    }

    /** Its rank among the tablets: what it starts from is made by tablets of lower tiers. */
    public int tier() {
        return tier;
    }

    /** The line, read with {@code registries} the first time; null (its error logged once) if it does not read. */
    public @Nullable ProductionLine line(HolderLookup.Provider registries) {
        Optional<ProductionLine> read = line;
        if (read == null) {
            line = read = ProductionLine.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), written.getValue())
                    .resultOrPartial(e -> LogosMod.LOGGER.error("Emerald tablet of {}: {}", target.getRegisteredName(), e));
        }
        return read.orElse(null);
    }
}
