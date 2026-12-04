package dev.logos.port;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Stands in for 26.1's {@code net.neoforged.neoforge.transfer.access.ItemAccess}: where an item that holds things
 * (a case, a bucket) lies, so that changing what it holds can write the changed item back there inside a
 * {@link Transaction}. Only what Logos uses: a player's inventory slot.
 */
public interface ItemAccess {
    /**
     * The item in {@code player}'s inventory slot {@code slot} (numbered as {@code Inventory}: 0–35 the main
     * inventory, 36–39 armour, 40 the off hand). What does not fit back into the slot goes elsewhere in the
     * inventory, or is dropped, when the outermost transaction commits.
     */
    static ItemAccess forPlayerSlot(Player player, int slot) {
        return new PlayerSlot(player, slot);
    }

    ItemResource getResource();

    int getAmount();

    int insert(ItemResource resource, int amount, TransactionContext transaction);

    int extract(ItemResource resource, int amount, TransactionContext transaction);

    /** Swaps {@code amount} of the item here for as many of {@code newResource}, all or nothing; returns how many were swapped. */
    default int exchange(ItemResource newResource, int amount, @Nullable TransactionContext transaction) {
        if (newResource.isEmpty() || amount < 0) throw new IllegalArgumentException("Bad exchange: " + amount + "x " + newResource);
        ItemResource current = getResource();
        if (current.isEmpty()) throw new IllegalStateException("Nothing here to exchange");
        try (Transaction sub = Transaction.open(transaction)) {
            int extracted = extract(current, amount, sub);
            if (extracted > 0 && insert(newResource, extracted, sub) == extracted) {
                sub.commit();
                return extracted;
            }
        }
        return 0;
    }

    /**
     * A player's inventory slot, changed as 26.1's inventory wrapper changes it: inside a transaction the slot holds a
     * copy; when the outermost one commits and the slot still holds the same item, the original stack takes the new
     * count and components and goes back into the slot, so the stack in hand stays the same object (an open screen on
     * it stays open).
     */
    final class PlayerSlot extends SnapshotJournal<ItemStack> implements ItemAccess {
        private final Player player;
        private final int slot;
        private final Overflow overflow = new Overflow();

        PlayerSlot(Player player, int slot) {
            this.player = player;
            this.slot = slot;
        }

        private ItemStack stack() {
            return player.getInventory().getItem(slot);
        }

        private void setStack(ItemStack stack) {
            player.getInventory().setItem(slot, stack);
        }

        @Override
        public ItemResource getResource() {
            return ItemResource.of(stack());
        }

        @Override
        public int getAmount() {
            return stack().getCount();
        }

        @Override
        public int insert(ItemResource resource, int amount, TransactionContext transaction) {
            ItemStack current = stack();
            int inserted = 0;
            if ((current.isEmpty() || resource.matches(current)) && player.getInventory().canPlaceItem(slot, resource.toStack())) {
                inserted = Math.max(0, Math.min(amount, Math.min(player.getInventory().getMaxStackSize(), resource.getMaxStackSize()) - current.getCount()));
                if (inserted > 0) {
                    updateSnapshots(transaction);
                    current = stack();
                    if (current.isEmpty()) current = resource.toStack(inserted);
                    else current.grow(inserted);
                    setStack(current);
                }
            }
            if (inserted < amount) {
                overflow.updateSnapshots(transaction);
                overflow.pending.add(resource.toStack(amount - inserted));
            }
            // What does not fit is placed elsewhere or dropped, so the whole amount is always taken.
            return amount;
        }

        @Override
        public int extract(ItemResource resource, int amount, TransactionContext transaction) {
            ItemStack current = stack();
            if (!resource.matches(current)) return 0;
            int extracted = Math.min(current.getCount(), amount);
            if (extracted <= 0) return 0;
            updateSnapshots(transaction);
            current = stack();
            current.shrink(extracted);
            setStack(current);
            return extracted;
        }

        @Override
        protected ItemStack createSnapshot() {
            ItemStack original = stack();
            setStack(original.copy());
            return original;
        }

        @Override
        protected void revertToSnapshot(ItemStack snapshot) {
            setStack(snapshot);
        }

        @Override
        protected void onRootCommit(ItemStack original) {
            ItemStack current = stack();
            if (!original.isEmpty() && original.getItem() == current.getItem()) {
                ((PatchedDataComponentMap) original.getComponents()).restorePatch(current.getComponentsPatch());
                original.setCount(current.getCount());
                setStack(original);
            } else {
                original.setCount(0);
            }
            player.getInventory().setChanged();
        }

        /** What did not fit back into the slot, handed to the inventory (or dropped) once the outermost transaction commits. */
        private final class Overflow extends SnapshotJournal<Integer> {
            final List<ItemStack> pending = new ArrayList<>();

            @Override
            protected Integer createSnapshot() {
                return pending.size();
            }

            @Override
            protected void revertToSnapshot(Integer snapshot) {
                while (pending.size() > snapshot) pending.removeLast();
            }

            @Override
            protected void onRootCommit(Integer originalState) {
                for (ItemStack stack : pending) player.getInventory().placeItemBackInInventory(stack);
                pending.clear();
            }
        }
    }
}
