package dev.logos.alchemy;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import dev.logos.LogosMod;
import dev.logos.block.JarHerb;
import dev.logos.block.JarMetal;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;

/**
 * 伟大功业: every alchemy item, in four sections, in the order the creative tab of that name lists
 * them. The tab and the Hermes case (a compartment for each item) both read this list, so an
 * alchemy item is added here once and shows up in both. The emerald tablet stands here once, so the
 * case gives it one compartment; the tab shows every tablet in its place ({@link #stacks}).
 */
public final class GreatWork {
    /** A run of the list: its name ({@code logos.great_work.<key>}), the item that stands for it, and its items. */
    public record Section(String key, ItemLike icon, List<ItemLike> items) {
        public Section {
            items = List.copyOf(items);
        }
    }

    public static final List<Section> SECTIONS = List.of(
            new Section("apparatus", LogosMod.ALCHEMY_TABLE_ITEM, List.of(
                    LogosMod.ALCHEMY_TABLE_ITEM, LogosMod.APPARATUS_RACK_ITEM, LogosMod.HERMES_CASE_ITEM, LogosMod.DIVIDERS_ITEM, LogosMod.ANCHOR_NAIL,
                    LogosMod.ALCHEMY_MANUSCRIPT, LogosMod.EMERALD_TABLET_ITEM,
                    LogosMod.COLOSSUS_HEART, LogosMod.DISORDER_CRYSTAL, LogosMod.MAINTENANCE_KIT,
                    LogosMod.TAINTED_MANA_SHARD, LogosMod.MANA_SHARD, LogosMod.MANA_CRYSTAL, LogosMod.MANA_GEMSTONE,
                    LogosMod.EMPTY_COPPER_CASKET, LogosMod.EMPTY_IRON_CASKET, LogosMod.EMPTY_GOLD_CASKET, LogosMod.EMPTY_NETHERITE_CASKET,
                    LogosMod.COPPER_MANA_CASKET, LogosMod.IRON_MANA_CASKET, LogosMod.GOLD_MANA_CASKET, LogosMod.NETHERITE_MANA_CASKET)),
            new Section("solutions", LogosMod.PHILOSOPHERS_MERCURY, List.of(
                    LogosMod.STARTER_CULTURE, LogosMod.RAW_MASH, LogosMod.FOUL_BRINE, LogosMod.NITER_MOTHER_LIQUOR,
                    LogosMod.SULFUR_POWDER, LogosMod.SALTPETER, LogosMod.ADHESIVE, LogosMod.ECHO_TINCTURE,
                    LogosMod.MERCURY_BOTTLE, LogosMod.PHILOSOPHERS_MERCURY, LogosMod.REBIS, LogosMod.RAVEN_HEAD,
                    LogosMod.VITAL_MASH, LogosMod.TINCTURE_OF_LIFE,
                    LogosMod.CAPUT_MORTUUM, LogosMod.CAPUT_MORTUUM_BLOCK_ITEM, LogosMod.SOUL_HUMUS_ITEM)),
            new Section("cultivation", LogosMod.CULTIVATION_JAR_ITEM, cultivation()),
            new Section("great_work", LogosMod.PHILOSOPHERS_STONE, List.of(
                    LogosMod.CHALK, LogosMod.SOLAR_AMALGAM, LogosMod.SOLAR_BLOSSOM, LogosMod.INCANDESCENT_WHITE_STONE,
                    LogosMod.FIRMAMENT_LIQUID, LogosMod.FIRMAMENT_STONE, LogosMod.REDDENING_STONE, LogosMod.RED_LION,
                    LogosMod.AETHER, LogosMod.QUINTESSENCE, LogosMod.PHILOSOPHERS_STONE)));

    private GreatWork() {}

    /** Every item of the list, section after section. */
    public static List<ItemLike> items() {
        return SECTIONS.stream().flatMap(s -> s.items().stream()).toList();
    }

    /**
     * The creative tab's stacks: each item of the list once, but in the emerald tablet's place every tablet
     * {@code registries} hold, by tier, since the tablet is one item with a kind for each line.
     */
    public static List<ItemStack> stacks(HolderLookup.Provider registries) {
        return items().stream().flatMap(item -> item.asItem() instanceof EmeraldTabletItem
                ? EmeraldTabletItem.byTier(registries).stream() : Stream.of(new ItemStack(item))).toList();
    }

    /** The jar and what grows in it: the metals (embryos, seeds, pods), living ingots, then the herbs, each seed by its plant. */
    private static List<ItemLike> cultivation() {
        List<ItemLike> items = new ArrayList<>(List.of(LogosMod.CULTIVATION_JAR_ITEM, LogosMod.GERMINAL_ESSENCE, LogosMod.NITER_SPROUT,
                LogosMod.AMETHYST_SPROUT, LogosMod.QUARTZ_SPROUT));
        for (JarMetal metal : JarMetal.values()) items.add(metal.embryo);
        for (JarMetal metal : JarMetal.values()) items.add(metal.seed);
        for (JarMetal metal : JarMetal.values()) items.add(metal.pod);
        items.addAll(List.of(LogosMod.LIVING_COPPER_INGOT, LogosMod.LIVING_IRON_INGOT, LogosMod.LIVING_GOLD_INGOT, LogosMod.LIVING_NETHERITE_INGOT,
                LogosMod.MANDRAKE_SEED, LogosMod.MANDRAKE_ROOT, LogosMod.MERCURY_SPORE, LogosMod.MERCURY_MUSHROOM,
                LogosMod.STARLIGHT_MOSS_SPORE, LogosMod.STARLIGHT_MOSS));
        for (JarHerb herb : JarHerb.values()) {
            items.add(herb.seed);
            items.add(herb.plant);
            if (herb.harvest != herb.plant) items.add(herb.harvest);
        }
        return items;
    }
}
