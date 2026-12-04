package dev.logos.block;

import dev.logos.LogosMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import dev.logos.port.ProblemReporter;
import dev.logos.port.TagValueInput;
import dev.logos.port.TagValueOutput;
import dev.logos.port.ValueInput;
import dev.logos.port.ValueOutput;
import dev.logos.port.ItemResource;
import dev.logos.port.ResourceStack;
import dev.logos.port.SnapshotJournal;
import dev.logos.port.TransactionContext;

/**
 * 赫尔墨斯之匣 set down: it keeps its {@link HermesCaseContents}, which go with it when it is broken and
 * come back when it is placed again. Hoppers, pipes and an alchemy table beside it see {@link #storage()}.
 */
public class HermesCaseBlockEntity extends BlockEntity {
    private HermesCaseContents contents = HermesCaseContents.EMPTY;
    private final Storage storage = new Storage();

    public HermesCaseBlockEntity(BlockPos pos, BlockState state) {
        super(LogosMod.HERMES_CASE_BE.get(), pos, state);
    }

    /** The case's slots for handlers and the screen; things put in without a slot go to their compartment first. */
    public Storage storage() {
        return storage;
    }

    /** Everything the case holds, as it would go with it if it were broken now. */
    public HermesCaseContents contents() {
        return contents;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        ValueOutput output = TagValueOutput.of(tag, registries);
        super.saveAdditional(tag, registries);
        if (!contents.isEmpty()) output.store("contents", HermesCaseContents.CODEC, contents);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        ValueInput input = TagValueInput.create(ProblemReporter.DISCARDING, registries, tag);
        super.loadAdditional(tag, registries);
        contents = input.read("contents", HermesCaseContents.CODEC).orElse(HermesCaseContents.EMPTY);
    }

    /** The contents go with the case when it is broken (its loot copies this onto the item). */
    @Override
    protected void collectImplicitComponents(DataComponentMap.Builder components) {
        super.collectImplicitComponents(components);
        if (!contents.isEmpty()) components.set(LogosMod.CASE_CONTENTS.get(), contents);
    }

    @Override
    protected void applyImplicitComponents(BlockEntity.DataComponentInput components) {
        super.applyImplicitComponents(components);
        contents = components.getOrDefault(LogosMod.CASE_CONTENTS.get(), HermesCaseContents.EMPTY);
    }

    /**
     * The contents as a transactional handler: a change is kept once its outermost transaction commits, and then saved.
     * Once the case is broken its slots hold and take nothing, so a screen still open on them cannot reach what went
     * with the case (another case set down in its place keeps that screen open).
     */
    public final class Storage extends SnapshotJournal<HermesCaseContents> implements HermesCaseContents.Slots {
        private Storage() {}

        @Override
        public int size() {
            return HermesCaseContents.size();
        }

        /** What lies in slot {@code index}, nothing once the case is broken. */
        private ResourceStack<ItemResource> at(int index) {
            return (isRemoved() ? HermesCaseContents.EMPTY : contents).get(index);
        }

        @Override
        public ItemResource getResource(int index) {
            return at(index).resource();
        }

        @Override
        public long getAmountAsLong(int index) {
            return at(index).amount();
        }

        @Override
        public long getCapacityAsLong(int index, ItemResource resource) {
            return resource.isEmpty() || isValid(index, resource) ? HermesCaseContents.capacity(index, resource) : 0;
        }

        @Override
        public boolean isValid(int index, ItemResource resource) {
            return !isRemoved() && HermesCaseContents.isValid(index, resource);
        }

        @Override
        public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
            var held = at(index);
            if (!held.resource().isEmpty() && !held.resource().equals(resource) || !isValid(index, resource)) return 0;
            int in = Math.min(amount, HermesCaseContents.capacity(index, resource) - held.amount());
            if (in <= 0) return 0;
            updateSnapshots(transaction);
            contents = contents.with(index, resource, held.amount() + in);
            return in;
        }

        @Override
        public int insert(ItemResource resource, int amount, TransactionContext transaction) {
            return HermesCaseContents.insert(this, resource, amount, transaction);
        }

        @Override
        public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
            var held = at(index);
            int out = held.resource().equals(resource) ? Math.min(amount, held.amount()) : 0;
            if (out <= 0) return 0;
            updateSnapshots(transaction);
            contents = contents.with(index, resource, held.amount() - out);
            return out;
        }

        @Override
        public void set(int index, ItemResource resource, int amount) {
            if (isRemoved()) return;
            contents = contents.with(index, resource, amount);
            setChanged();
        }

        @Override
        protected HermesCaseContents createSnapshot() {
            return contents;
        }

        @Override
        protected void revertToSnapshot(HermesCaseContents snapshot) {
            contents = snapshot;
        }

        @Override
        protected void onRootCommit(HermesCaseContents original) {
            setChanged();
        }
    }
}
