package dev.logos.block;

import java.util.List;

import com.lowdragmc.lowdraglib2.gui.factory.HeldItemUIMenuType;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;

import dev.logos.LogosMod;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import dev.logos.port.ItemAccessResourceHandler;
import dev.logos.port.ItemAccess;
import dev.logos.port.ItemResource;
import dev.logos.port.Transaction;
import dev.logos.port.TransactionContext;

/**
 * 赫尔墨斯之匣 in hand: sneak and use it (at the air or at a block) to open it where one stands; use it
 * at a block to set it down. Its contents ride on it ({@code logos:case_contents}), and it goes inside no
 * other container, itself included. Like netherite it does not burn, so a full case dropped in lava or
 * fire does not burst into thousands of items.
 */
public class HermesCaseItem extends BlockItem implements HeldItemUIMenuType.HeldItemUI {
    public HermesCaseItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!player.isSecondaryUseActive()) return super.use(level, player, hand);
        open(player, hand);
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }

    /** Sneaking, it opens rather than being set down; vanilla hands a sneaking player's use to the item before the block. */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getPlayer() == null || !context.isSecondaryUseActive()) return super.useOn(context);
        open(context.getPlayer(), context.getHand());
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
    }

    private static void open(Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer sp)) return;
        HeldItemUIMenuType.openUI(sp, hand);
        HermesCaseBlock.playOpened(player.level(), player.blockPosition());
    }

    /** The compartments on the case's lid, the general slots in its body, and one's inventory: see {@link HermesCaseUI}. */
    @Override
    public ModularUI createUI(HeldItemUIMenuType.HeldItemUIHolder holder) {
        return HermesCaseUI.held(holder);
    }

    /**
     * What it holds changes while it is open in hand: the case is not lowered and raised again for that (26.1 marks
     * {@code logos:case_contents} {@code ignoreSwapAnimation}).
     */
    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        if (slotChanged || !ItemStack.isSameItem(oldStack, newStack)) return true;
        ItemStack before = oldStack.copy(), after = newStack.copy();
        before.remove(LogosMod.CASE_CONTENTS.get());
        after.remove(LogosMod.CASE_CONTENTS.get());
        return !ItemStack.isSameItemSameComponents(before, after);
    }

    @Override
    public boolean canFitInsideContainerItems() {
        return false;
    }

    /** Blown up, pricked by a cactus or otherwise destroyed as an item (fire and lava cannot), it spills what it held, in ordinary stacks. */
    @Override
    public void onDestroyed(ItemEntity entity) {
        HermesCaseContents contents = entity.getItem().remove(LogosMod.CASE_CONTENTS.get());
        if (contents != null) ItemUtils.onContainerDestroyed(entity, contents.stacks().toList());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("logos.hermes_case.use_hint").withStyle(ChatFormatting.DARK_GRAY));
    }

    /** The inventory slot behind {@code player}'s {@code hand}. */
    static int slotOf(Player player, InteractionHand hand) {
        return hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : Inventory.SLOT_OFFHAND;
    }

    /** The case in {@code player}'s inventory slot {@code slot}, as a handler over the same slots as a case set down. */
    public static Held held(Player player, int slot) {
        return new Held(ItemAccess.forPlayerSlot(player, slot));
    }

    /**
     * A held case's slots: what goes in or out is written onto the case in that inventory slot. Once the
     * slot holds something else, it holds nothing and takes nothing. It reaches the hand through its
     * inventory slot because {@code ItemAccess.forPlayerInteraction} never changes a creative player's held stack.
     */
    public static final class Held extends ItemAccessResourceHandler<ItemResource> implements HermesCaseContents.Slots {
        private Held(ItemAccess access) {
            super(access, HermesCaseContents.size());
        }

        private static HermesCaseContents contents(ItemResource held) {
            return held.getItem() instanceof HermesCaseItem ? held.getOrDefault(LogosMod.CASE_CONTENTS.get(), HermesCaseContents.EMPTY) : HermesCaseContents.EMPTY;
        }

        @Override
        protected ItemResource getResourceFrom(ItemResource held, int index) {
            return contents(held).get(index).resource();
        }

        @Override
        protected int getAmountFrom(ItemResource held, int index) {
            return contents(held).get(index).amount();
        }

        @Override
        protected ItemResource update(ItemResource held, int index, ItemResource resource, int amount) {
            HermesCaseContents now = contents(held).with(index, resource, amount);
            return now.isEmpty() ? held.without(LogosMod.CASE_CONTENTS) : held.with(LogosMod.CASE_CONTENTS, now);
        }

        @Override
        public boolean isValid(int index, ItemResource resource) {
            return itemAccess.getResource().getItem() instanceof HermesCaseItem && HermesCaseContents.isValid(index, resource);
        }

        @Override
        protected int getCapacity(int index, ItemResource resource) {
            return HermesCaseContents.capacity(index, resource);
        }

        @Override
        public int insert(ItemResource resource, int amount, TransactionContext transaction) {
            return HermesCaseContents.insert(this, resource, amount, transaction);
        }

        @Override
        public void set(int index, ItemResource resource, int amount) {
            ItemResource held = itemAccess.getResource();
            if (!(held.getItem() instanceof HermesCaseItem)) return;
            try (Transaction tx = Transaction.openRoot()) {
                if (itemAccess.exchange(update(held, index, resource, amount), itemAccess.getAmount(), tx) > 0) tx.commit();
            }
        }
    }
}
