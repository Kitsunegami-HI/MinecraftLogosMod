package dev.logos.alchemy;

import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.logos.LogosMod;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.transfer.item.ItemResource;

/**
 * 翠玉残笺: an {@link EmeraldTablet} in hand ({@link LogosMod#EMERALD_TABLET} names which), called after what
 * its line makes ("翠玉残笺 · 以太"). Used on an alchemy table without cards it lays the line out, locks and all,
 * and stays whole; nothing is ever written on it.
 */
public final class EmeraldTabletItem extends Item implements LineCarrier {
    /** Starting items the tooltip names on one row. */
    private static final int ITEMS_A_ROW = 4;

    public EmeraldTabletItem(Properties properties) {
        super(properties);
    }

    /** The tablet {@code tablet} in hand. */
    public static ItemStack of(Holder<EmeraldTablet> tablet) {
        ItemStack stack = new ItemStack(LogosMod.EMERALD_TABLET_ITEM.get());
        stack.set(LogosMod.EMERALD_TABLET.get(), tablet);
        return stack;
    }

    /** Every tablet in hand, the lowest tier first (then by id), as the creative tab lists them. */
    public static List<ItemStack> byTier(HolderLookup.Provider registries) {
        return registries.lookup(EmeraldTablet.REGISTRY).stream().flatMap(HolderLookup.RegistryLookup::listElements)
                .sorted(Comparator.comparingInt((Holder.Reference<EmeraldTablet> t) -> t.value().tier()).thenComparing(t -> t.key().identifier()))
                .map(EmeraldTabletItem::of).toList();
    }

    private static @Nullable EmeraldTablet tablet(ItemStack stack) {
        Holder<EmeraldTablet> tablet = stack.get(LogosMod.EMERALD_TABLET.get());
        return tablet != null && tablet.isBound() ? tablet.value() : null;
    }

    @Override
    public @Nullable ProductionLine line(ItemStack stack, Level level) {
        EmeraldTablet tablet = tablet(stack);
        return tablet == null ? null : tablet.line(level.registryAccess());
    }

    /** "翠玉残笺 · 以太": named after what its line makes. */
    @Override
    public Component getName(ItemStack stack) {
        EmeraldTablet tablet = tablet(stack);
        return tablet == null ? super.getName(stack) : Component.translatable(getDescriptionId() + ".named", new ItemStack(tablet.target()).getHoverName());
    }

    /** Its cards in order, what the line starts from, and the apparatus racks a table needs to hold it all. */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> builder, TooltipFlag flag) {
        EmeraldTablet tablet = tablet(stack);
        ProductionLine line = tablet == null || context.registries() == null ? null : tablet.line(context.registries());
        if (line == null) return;
        AlchemyManuscriptItem.describe(line, builder);
        List<ItemResource> start = line.startingItems();
        for (int row = 0; row < start.size(); row += ITEMS_A_ROW) {
            MutableComponent items = Component.empty();
            for (int i = row; i < Math.min(row + ITEMS_A_ROW, start.size()); i++) {
                if (i > row) items.append(Component.translatable("item.logos.emerald_tablet.separator"));
                items.append(start.get(i).getHoverName());
            }
            if (row + ITEMS_A_ROW < start.size()) items.append(Component.translatable("item.logos.emerald_tablet.separator"));
            builder.accept((row == 0 ? Component.translatable("item.logos.emerald_tablet.starts", items) : items).withStyle(ChatFormatting.GRAY));
        }
        if (line.racks() > 0) builder.accept(Component.translatable("item.logos.emerald_tablet.racks", line.racks()).withStyle(ChatFormatting.GRAY));
    }
}
