package dev.logos.client.port;

import java.util.List;

import org.joml.Vector2f;

import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lowdragmc.lowdraglib2.gui.util.DrawerHelper;
import com.lowdragmc.lowdraglib2.math.Rect;

import net.minecraft.world.item.ItemStack;

/** Stands in for LDLib2 26.1's {@code DrawerHelperClient}, which draws into a GUI context; 1.21.1's {@link DrawerHelper} draws into its graphics. */
public final class DrawerHelperClient {
    private DrawerHelperClient() {}

    public static void drawSolidRect(GUIContext context, float x, float y, float width, float height, int color) {
        DrawerHelper.drawSolidRect(context.graphics, x, y, width, height, color);
    }

    public static void drawSolidRect(GUIContext context, Rect rect, int color) {
        DrawerHelper.drawSolidRect(context.graphics, rect, color);
    }

    /** The item and its decorations, without a count; 26.1 ignores {@code color}, so the element's own colour is used, as 1.21.1's slots do. */
    public static void drawItemStack(GUIContext context, ItemStack stack, int x, int y, int color) {
        DrawerHelper.drawItemStack(context.graphics, stack, x, y, context.elementColor, null);
    }

    public static void drawStringFixedCorner(GUIContext context, String text, float x, float y, int color, boolean dropShadow, float scale) {
        DrawerHelper.drawStringFixedCorner(context.graphics, text, x, y, color, dropShadow, scale);
    }

    public static void drawLines(GUIContext context, List<Vector2f> points, int startColor, int endColor, float width) {
        DrawerHelper.drawLines(context.graphics, points, startColor, endColor, width);
    }
}
