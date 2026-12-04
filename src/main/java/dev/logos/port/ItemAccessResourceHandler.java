package dev.logos.port;

import java.util.Objects;

import javax.annotation.Nullable;

/**
 * Stands in for 26.1's {@code net.neoforged.neoforge.transfer.ItemAccessResourceHandler}: a handler whose contents
 * live in an item's data, reached through an {@link ItemAccess}. A change rewrites the item: the old item is
 * exchanged for the updated one where it lies. With several items there, each holds the same, so amounts are per item.
 */
public abstract class ItemAccessResourceHandler<T extends Resource> implements ResourceHandler<T> {
    protected final ItemAccess itemAccess;
    protected final int size;

    protected ItemAccessResourceHandler(ItemAccess itemAccess, int size) {
        this.itemAccess = itemAccess;
        this.size = size;
    }

    protected abstract T getResourceFrom(ItemResource accessResource, int index);

    protected abstract int getAmountFrom(ItemResource accessResource, int index);

    /** The item holding {@code newAmount} of {@code newResource} at {@code index}; null: it is used up, empty: it cannot. */
    protected abstract @Nullable ItemResource update(ItemResource accessResource, int index, T newResource, int newAmount);

    @Override
    public boolean isValid(int index, T resource) {
        return true;
    }

    protected abstract int getCapacity(int index, T resource);

    @Override
    public int size() {
        return size;
    }

    @Override
    public T getResource(int index) {
        Objects.checkIndex(index, size());
        return getResourceFrom(itemAccess.getResource(), index);
    }

    @Override
    public long getAmountAsLong(int index) {
        Objects.checkIndex(index, size());
        return (long) itemAccess.getAmount() * getAmountFrom(itemAccess.getResource(), index);
    }

    @Override
    public long getCapacityAsLong(int index, T resource) {
        Objects.checkIndex(index, size());
        return resource.isEmpty() || isValid(index, resource) ? (long) itemAccess.getAmount() * getCapacity(index, resource) : 0;
    }

    @Override
    public int insert(int index, T resource, int amount, TransactionContext transaction) {
        Objects.checkIndex(index, size());
        checkInsertable(resource, amount);
        int accessAmount = itemAccess.getAmount();
        if (accessAmount == 0) return 0;
        ItemResource accessResource = itemAccess.getResource();
        int had = getAmountFrom(accessResource, index);
        if ((had != 0 && !resource.equals(getResourceFrom(accessResource, index))) || !isValid(index, resource)) return 0;
        int perItem = Math.min(amount / accessAmount, getCapacity(index, resource) - had);
        if (perItem <= 0) return 0;
        return perItem * apply(update(accessResource, index, resource, had + perItem), accessAmount, transaction);
    }

    @Override
    public int extract(int index, T resource, int amount, TransactionContext transaction) {
        Objects.checkIndex(index, size());
        checkInsertable(resource, amount);
        int accessAmount = itemAccess.getAmount();
        if (accessAmount == 0) return 0;
        ItemResource accessResource = itemAccess.getResource();
        if (!resource.equals(getResourceFrom(accessResource, index))) return 0;
        int had = getAmountFrom(accessResource, index);
        int perItem = Math.min(amount / accessAmount, had);
        if (perItem <= 0) return 0;
        return perItem * apply(update(accessResource, index, resource, had - perItem), accessAmount, transaction);
    }

    /** Writes {@code updated} back for all {@code accessAmount} items; returns how many were rewritten. */
    private int apply(@Nullable ItemResource updated, int accessAmount, TransactionContext transaction) {
        if (updated == null) return itemAccess.extract(itemAccess.getResource(), accessAmount, transaction);
        return updated.isEmpty() ? 0 : itemAccess.exchange(updated, accessAmount, transaction);
    }

    private static void checkInsertable(Resource resource, int amount) {
        if (resource.isEmpty()) throw new IllegalArgumentException("Empty resource");
        if (amount < 0) throw new IllegalArgumentException("Negative amount " + amount);
    }
}
