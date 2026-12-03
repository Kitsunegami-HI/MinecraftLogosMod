package dev.logos.ui;

import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.IGUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelperClient;

import net.minecraft.world.item.ItemStack;

/**
 * An item slot for stacks larger than vanilla's: from a thousand up its count is shortened (1k, 1.5k)
 * and written smaller, so it stays in the slot's corner. Built on the server too, where it is never drawn.
 */
public class CountedSlot extends ItemSlot {
    @Override
    protected void drawItemStack(IGUIContext context, ItemStack stack) {
        if (stack.getCount() < 1000 || !(context instanceof GUIContext gui)) {
            super.drawItemStack(context, stack);
            return;
        }
        DrawerHelperClient.drawItemStack(gui, stack.copyWithCount(1), 0, 0, 0);
        DrawerHelperClient.drawStringFixedCorner(gui, shortCount(stack.getCount()), 17, 17, 0xFFFFFFFF, true, 0.75f);
    }

    /** A count in thousands with one decimal, the decimal left out when it is nought: 1024 is 1k, 1536 is 1.5k. */
    public static String shortCount(int count) {
        int tenths = count / 100;
        return tenths / 10 + (tenths % 10 == 0 ? "" : "." + tenths % 10) + "k";
    }
}
