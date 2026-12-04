package dev.logos.block;

import java.util.ArrayList;
import java.util.List;

import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.gui.factory.HeldItemUIMenuType;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.GuiTextureGroup;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;

import dev.logos.alchemy.GreatWork;
import dev.logos.ui.AlchemyArt;
import dev.logos.ui.CountedSlot;
import dev.vfyjxf.taffy.style.AlignContent;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import dev.vfyjxf.taffy.style.FlexWrap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.neoforged.neoforge.transfer.item.ResourceHandlerSlot;

/**
 * The Hermes case's screen: the case lying open (see {@code ui.AlchemyArt.hermesCase}). On the lid, a
 * specimen box with a compartment for each 伟大功业 item, a page for each section behind brass tags,
 * an empty compartment showing its item faintly; in the body, the general slots; below, the player's
 * inventory on a ledger. Every slot is built with the screen (the pages only show and hide theirs),
 * holds sixteen stacks and shows a large count shortened, and a click takes at most one stack.
 * Shift-clicking from the inventory fills a thing's compartment first, then the general slots. The
 * case set down and the case in hand share the screen; in hand, its inventory slot is locked.
 */
public final class HermesCaseUI {
    private static final int SLOT = 18, COLUMNS = 9, PAGE_ROWS = 5;
    /** The leather rim round each half, and the gap the hinges span between them. */
    private static final int RIM = 9, HINGE = 6;
    /** An empty compartment shows its item under this veil of velvet. */
    private static final int VEIL = 0x90451418;
    private static final Identifier MANUSCRIPT = Identifier.fromNamespaceAndPath(dev.logos.LogosMod.MODID, "lss/manuscript.lss");

    private HermesCaseUI() {}

    static ModularUI placed(BlockUIMenuType.BlockUIHolder holder) {
        Player player = holder.player;
        if (!(player.level().getBlockEntity(holder.pos) instanceof HermesCaseBlockEntity box)) return ModularUI.of(UI.of(new UIElement()), player);
        return create(player, box.storage(), -1);
    }

    static ModularUI held(HeldItemUIMenuType.HeldItemUIHolder holder) {
        Player player = holder.player;
        int slot = HermesCaseItem.slotOf(player, holder.hand);
        return create(player, HermesCaseItem.held(player, slot), slot);
    }

    /** The screen over {@code storage}, the inventory slot {@code locked} (if any) kept where it is. */
    private static ModularUI create(Player player, HermesCaseContents.Slots storage, int locked) {
        UIElement open = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).gapAll(HINGE));
        open.setId("hermes_case");
        open.style(s -> s.background(AlchemyArt.hermesCase(HINGE)));
        open.addChildren(lid(storage), body(storage));
        UIElement ledger = new UIElement().layout(l -> l.paddingAll(6).paddingTop(8));
        ledger.style(s -> s.background(AlchemyArt.ledger()));
        ledger.addChild(inventory(player, locked));
        UIElement root = new UIElement().layout(l -> l.widthPercent(100).heightPercent(100).alignItems(AlignItems.CENTER)
                .justifyContent(AlignContent.CENTER).gapAll(8));
        root.addChildren(open, ledger);
        return ModularUI.of(UI.of(root, StylesheetManager.INSTANCE.getStylesheetSafe(StylesheetManager.GDP),
                StylesheetManager.INSTANCE.getStylesheetSafe(MANUSCRIPT)), player);
    }

    /** The lid: a brass tag for each section and the shown section's nameplate, above that section's page of compartments. */
    private static UIElement lid(HermesCaseContents.Slots storage) {
        Label name = new Label();
        name.setId("case_section_name");
        name.textStyle(s -> s.textColor(AlchemyArt.ENGRAVED).textShadow(false).textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL));
        name.layout(l -> l.flex(1).minWidth(0));
        UIElement plate = new UIElement().layout(l -> l.flex(1).height(16).paddingHorizontal(5).alignItems(AlignItems.CENTER).flexDirection(FlexDirection.ROW));
        plate.style(s -> s.background(AlchemyArt.nameplate()));
        plate.addChild(name);
        UIElement tags = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).alignItems(AlignItems.FLEX_END).gapAll(2).height(SLOT));
        UIElement pages = new UIElement().layout(l -> l.width(COLUMNS * SLOT).height(PAGE_ROWS * SLOT));
        List<UIElement> pageList = new ArrayList<>();
        int[] shown = {0};
        IGuiTexture cell = AlchemyArt.compartment();
        for (GreatWork.Section section : GreatWork.SECTIONS) {
            UIElement page = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).flexWrap(FlexWrap.WRAP).width(COLUMNS * SLOT));
            page.setId("case_page_" + section.key());
            for (ItemLike item : section.items()) {
                int index = HermesCaseContents.compartmentItems().indexOf(item.asItem());
                if (index >= 0) page.addChild(compartment(storage, index, item.asItem(), cell));
            }
            int n = pageList.size();
            page.setDisplay(n == 0);
            pageList.add(page);
            Component title = Component.translatable("logos.great_work." + section.key());
            UIElement tag = new UIElement().layout(l -> l.width(22).height(SLOT).alignItems(AlignItems.CENTER).justifyContent(AlignContent.CENTER).paddingTop(2));
            tag.setId("case_tab_" + section.key());
            tag.style(s -> s.background(AlchemyArt.tag(() -> shown[0] == n)).tooltips(title));
            UIElement icon = new UIElement().layout(l -> l.width(16).height(16));
            icon.style(s -> s.background(new ItemStackTexture(new ItemStack(section.icon()))));
            icon.setAllowHitTest(false);
            tag.addChild(icon);
            tag.addEventListener(UIEvents.MOUSE_DOWN, e -> {
                shown[0] = n;
                for (int j = 0; j < pageList.size(); j++) pageList.get(j).setDisplay(j == n);
                name.setText(title);
            });
            tags.addChild(tag);
            if (n == 0) name.setText(title);
        }
        pages.addChildren(pageList.toArray(UIElement[]::new));
        tags.addChild(plate);
        UIElement lid = new UIElement().layout(l -> l.paddingAll(RIM).gapAll(2));
        return lid.addChildren(tags, pages);
    }

    /** The body: the general slots. */
    private static UIElement body(HermesCaseContents.Slots storage) {
        UIElement body = new UIElement().layout(l -> l.paddingAll(RIM).flexDirection(FlexDirection.ROW).flexWrap(FlexWrap.WRAP)
                .width(COLUMNS * SLOT + 2 * RIM).alignContent(AlignContent.CENTER));
        IGuiTexture pocket = AlchemyArt.pocket();
        for (int i = 0; i < HermesCaseContents.GENERAL; i++) {
            ItemSlot slot = slot(storage, HermesCaseContents.firstGeneral() + i, pocket, 1);
            slot.setId("case_general_" + i);
            body.addChild(slot);
        }
        return body;
    }

    /** The compartment for {@code item}: a velvet well that shows the item faintly while it is empty, and is filled first by a shift-click. */
    private static ItemSlot compartment(HermesCaseContents.Slots storage, int index, Item item, IGuiTexture cell) {
        ItemSlot slot = slot(storage, index, cell, 2);
        slot.setId("case_" + BuiltInRegistries.ITEM.getKey(item).getPath());
        IGuiTexture ghost = new GuiTextureGroup(new ItemStackTexture(new ItemStack(item)), new ColorRectTexture(VEIL));
        slot.slotStyle(s -> s.slotOverlay(ghost).showSlotOverlayOnlyEmpty(true));
        return slot;
    }

    private static ItemSlot slot(HermesCaseContents.Slots storage, int index, IGuiTexture background, int priority) {
        ItemSlot slot = new CountedSlot();
        slot.bind(new CaseSlot(storage, index));
        slot.style(s -> s.background(background));
        slot.slotStyle(s -> s.quickMovePriority(priority));
        return slot;
    }

    /** The player's inventory, three rows and the hotbar, with the slot holding an open case locked in place. */
    private static UIElement inventory(Player player, int locked) {
        UIElement inventory = new UIElement();
        for (int row = 0; row < 4; row++) {
            UIElement line = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW));
            if (row == 3) line.layout(l -> l.marginTop(4));
            for (int column = 0; column < COLUMNS; column++) {
                int index = row < 3 ? COLUMNS + row * COLUMNS + column : column;
                ItemSlot slot = new ItemSlot();
                slot.setId("inventory_" + index);
                slot.bind(index != locked ? new Slot(player.getInventory(), index, 0, 0) : new Slot(player.getInventory(), index, 0, 0) {
                    @Override
                    public boolean mayPickup(Player p) {
                        return false;
                    }

                    @Override
                    public boolean mayPlace(ItemStack stack) {
                        return false;
                    }
                });
                line.addChild(slot);
            }
            inventory.addChild(line);
        }
        return inventory;
    }

    /**
     * A case slot as vanilla's clicks see it. It holds more than a hand can: a click takes at most one
     * stack, another thing is swapped in only while what lies here fits in a hand, and a number key
     * swapping it into an empty hotbar slot leaves all but one stack behind. A click sees a copy of what
     * lies here, so a thing that does not stack may not change itself in place (a bundle filled or
     * emptied in the slot): only the copy would change, and what went in or came out would be lost or
     * doubled.
     */
    private static final class CaseSlot extends ResourceHandlerSlot {
        CaseSlot(HermesCaseContents.Slots storage, int index) {
            super(storage, storage, index, 0, 0);
        }

        @Override
        public ItemStack remove(int amount) {
            return super.remove(Math.min(amount, getItem().getMaxStackSize()));
        }

        @Override
        public boolean allowModification(Player player) {
            return getItem().isStackable() && super.allowModification(player);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            ItemStack held = getItem();
            return super.mayPlace(stack) && (held.getCount() <= held.getMaxStackSize() || ItemStack.isSameItemSameComponents(held, stack));
        }

        @Override
        public void onTake(Player player, ItemStack stack) {
            int over = stack.getCount() - stack.getMaxStackSize();
            if (over > 0) {
                ItemStack here = getItem();
                stack.setCount(stack.getMaxStackSize());
                set(stack.copyWithCount(over + (ItemStack.isSameItemSameComponents(here, stack) ? here.getCount() : 0)));
            }
            super.onTake(player, stack);
        }
    }
}
