package dev.logos.block;

import java.util.List;

import javax.annotation.Nullable;

import dev.logos.port.ProblemReporter;
import dev.logos.port.TagValueInput;
import dev.logos.port.TagValueOutput;
import net.minecraft.core.HolderLookup;
import dev.logos.LogosMod;
import dev.logos.item.SpellPages;
import dev.logos.lang.Spell;
import dev.logos.runtime.DisabledRunes;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Block;
import dev.logos.port.ValueInput;
import dev.logos.port.ValueOutput;

/**
 * 术式拓印台: the original (a written page or an ember, or another mod's item a {@link SpellPages.Transcriber}
 * writes) and the empty pages to copy onto. The copy itself is never stored; {@link #result} works it out
 * from what lies here.
 */
public class CopyTableBlockEntity extends BlockEntity implements dev.logos.port.RemovalSideEffects {
    public static final int ORIGINAL = 0, BLANK = 1;

    private final SimpleContainer inputs = new SimpleContainer(2) {
        @Override
        public void setChanged() {
            super.setChanged();
            CopyTableBlockEntity.this.setChanged();
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return slot == ORIGINAL ? takesOriginal(stack) : SpellPages.isBlank(stack);
        }
    };

    /** The copy on offer; taking it uses up one empty page. */
    private final Container result = new SimpleContainer(1) {
        @Override
        public ItemStack getItem(int slot) {
            return result();
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            return result();
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return result();
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            // Computed from the inputs; nothing to store.
        }

        @Override
        public boolean canPlaceItem(int slot, ItemStack stack) {
            return false;
        }
    };

    public CopyTableBlockEntity(BlockPos pos, BlockState state) {
        super(LogosMod.COPY_TABLE_BE.get(), pos, state);
    }

    @Override
    public void setChanged() {
        super.setChanged();
        syncAppearance();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        syncAppearance();
    }

    private void syncAppearance() {
        if (level == null || level.isClientSide()) return;
        BlockState state = getBlockState();
        if (!state.hasProperty(CopyTableBlock.LEFT_PAGE)) return;
        BlockState shown = state.setValue(CopyTableBlock.LEFT_PAGE, CopyTableBlock.Sheet.of(inputs.getItem(ORIGINAL)))
                .setValue(CopyTableBlock.RIGHT_PAGE, SpellPages.isBlank(inputs.getItem(BLANK))
                        ? CopyTableBlock.Sheet.of(inputs.getItem(BLANK)) : CopyTableBlock.Sheet.NONE);
        if (shown != state) level.setBlock(worldPosition, shown, Block.UPDATE_ALL);
    }

    /** A written page, or the ember of a burnt one: anything that still carries a spell. */
    public static boolean isOriginal(ItemStack stack) {
        return (SpellPages.isInscribed(stack) || SpellPages.isEmber(stack)) && stack.has(LogosMod.SPELL_SOURCE.get());
    }

    /** What the original slot takes: an {@link #isOriginal original}, or an item a transcriber writes. */
    public static boolean takesOriginal(ItemStack stack) {
        return isOriginal(stack) || SpellPages.transcriber(stack) != null;
    }

    /** The transcriber that writes {@code original}, or null for a written page or ember (copied as such) and anything else. */
    private static @Nullable SpellPages.Transcriber transcriberOf(ItemStack original) {
        return isOriginal(original) ? null : SpellPages.transcriber(original);
    }

    public SimpleContainer inputs() {
        return inputs;
    }

    public Container resultContainer() {
        return result;
    }

    /**
     * The original's spell (its drawing, and 言出法随 if it has it) written onto one of the empty pages, keeping that page's
     * grade; another mod's item is written by its transcriber. Nothing if the copy would use what the server disabled.
     */
    public ItemStack result() {
        ItemStack copy = written();
        return disabledIn(copy).isEmpty() ? copy : ItemStack.EMPTY;
    }

    /** What the server disabled that a copy of what lies here now would use, as this side knows it: why there is no copy. */
    public List<String> disabledWords() {
        return disabledIn(written());
    }

    private List<String> disabledIn(ItemStack copy) {
        if (copy.isEmpty() || level == null) return List.of();
        Spell spell = SpellPages.spell(copy);
        return spell == null ? List.of() : DisabledRunes.in(spell, level.isClientSide());
    }

    private ItemStack written() {
        ItemStack original = inputs.getItem(ORIGINAL), blank = inputs.getItem(BLANK);
        if (!SpellPages.isBlank(blank)) return ItemStack.EMPTY;
        SpellPages.Transcriber transcriber = transcriberOf(original);
        if (transcriber != null) return transcriber.transcribe(original, blank.copyWithCount(1));
        if (!isOriginal(original)) return ItemStack.EMPTY;
        CompoundTag graph = original.get(LogosMod.SPELL_GRAPH.get());
        ItemStack copy = SpellPages.write(blank.copyWithCount(1), original.get(LogosMod.SPELL_SOURCE.get()), graph);
        String voice = original.get(LogosMod.VOICE.get());
        if (voice != null) copy.set(LogosMod.VOICE.get(), voice);
        return copy;
    }

    /**
     * Called when a copy is taken: the empty page it was written on is used up, and an original a transcriber wrote
     * as well if the transcriber says so (after it has seen the taking, on the server).
     */
    public void onCopyTaken(@Nullable Player player) {
        ItemStack original = inputs.getItem(ORIGINAL);
        SpellPages.Transcriber transcriber = transcriberOf(original);
        if (transcriber != null) {
            if (player != null && !player.level().isClientSide()) transcriber.taken(player, original.copy(), result());
            if (transcriber.usesUp(original)) inputs.removeItem(ORIGINAL, 1);
        }
        inputs.removeItem(BLANK, 1);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        ValueOutput output = TagValueOutput.of(tag, registries);
        super.saveAdditional(tag, registries);
        for (int i = 0; i < inputs.getContainerSize(); i++) {
            ItemStack s = inputs.getItem(i);
            if (!s.isEmpty()) output.store("slot" + i, ItemStack.CODEC, s);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        ValueInput input = TagValueInput.create(ProblemReporter.DISCARDING, registries, tag);
        super.loadAdditional(tag, registries);
        for (int i = 0; i < inputs.getContainerSize(); i++) inputs.setItem(i, input.read("slot" + i, ItemStack.CODEC).orElse(ItemStack.EMPTY));
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level != null) Containers.dropContents(level, pos, inputs);
    }
}
