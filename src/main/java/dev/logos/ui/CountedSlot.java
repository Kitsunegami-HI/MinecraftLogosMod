package dev.logos.ui;

import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.IGUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelperClient;

import net.minecraft.world.item.ItemStack;

/**
 * An item slot for stacks larger than vanilla's: its count is written at half size in the item's
 * bottom-right corner, and from a thousand up shortened (1k, 1.5k), so even sixteen stacks stay inside
 * the slot. Built on the server too, where it is never drawn.
 */
public class CountedSlot extends ItemSlot {
    @Override
    protected void drawItemStack(IGUIContext context, ItemStack stack) {
        if (stack.getCount() <= 1 || !(context instanceof GUIContext gui)) {
            super.drawItemStack(context, stack);
            return;
        }
        DrawerHelperClient.drawItemStack(gui, stack.copyWithCount(1), 0, 0, 0);
        DrawerHelperClient.drawStringFixedCorner(gui, shortCount(stack.getCount()), 16, 16, 0xFFFFFFFF, true, 0.5f);
    }

    /** A count as written: whole below a thousand, else in thousands with one decimal, left out when nought (1024 is 1k, 1536 is 1.5k). */
    private static String shortCount(int count) {
        if (count < 1000) return Integer.toString(count);
        int tenths = count / 100;
        return tenths / 10 + (tenths % 10 == 0 ? "" : "." + tenths % 10) + "k";
    }
}
