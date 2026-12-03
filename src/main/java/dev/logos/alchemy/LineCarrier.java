package dev.logos.alchemy;

import org.jspecify.annotations.Nullable;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * An item that carries a production line, which an alchemy table without cards lays out when the
 * item is used on it. The table asks this rather than knowing each such item (a written alchemy manuscript, an emerald tablet).
 */
public interface LineCarrier {
    /** The line {@code stack} carries, or null if it carries none. */
    @Nullable ProductionLine line(ItemStack stack, Level level);
}
