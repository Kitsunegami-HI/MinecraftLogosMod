package dev.logos.runtime;

import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.transfer.IndexModifier;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ResourceHandlerSlot;

/**
 * A screen's slot onto an item handler, through which a bundle cannot be emptied or filled where it lies. Use it instead
 * of NeoForge's {@link ResourceHandlerSlot}, which hands out a copy of what it holds: a bundle clicked in a slot changes
 * itself, here that copy, which is never written back, so a right-click would hand over what the bundle holds and leave
 * it in there too, and a click with a stack would swallow the stack. Only what stacks may be changed in place; anything
 * else has to be taken out first.
 */
public class BundleSafeSlot extends ResourceHandlerSlot {
    public BundleSafeSlot(ResourceHandler<ItemResource> handler, IndexModifier<ItemResource> modifier, int index, int x, int y) {
        super(handler, modifier, index, x, y);
    }

    @Override
    public boolean allowModification(Player player) {
        return getItem().isStackable() && super.allowModification(player);
    }
}
