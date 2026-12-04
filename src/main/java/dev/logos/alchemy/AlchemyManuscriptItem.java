package dev.logos.alchemy;

import java.util.List;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import dev.logos.LogosMod;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/**
 * 炼金术手稿: a blank one used on an alchemy table with cards writes down the table's production line
 * ({@link ProductionLine}, kept as {@link LogosMod#PRODUCTION_LINE}); a written one used on a table
 * without cards lays that line out on it. Blank ones stack; a written one stands alone.
 */
public final class AlchemyManuscriptItem extends Item implements LineCarrier {
    /** Steps the tooltip names on one row. */
    private static final int STEPS_A_ROW = 4;

    public AlchemyManuscriptItem(Properties properties) {
        super(properties);
    }

    @Override
    public @Nullable ProductionLine line(ItemStack stack, Level level) {
        return stack.get(LogosMod.PRODUCTION_LINE.get());
    }

    /** A manuscript with {@code line} written on it. */
    public static ItemStack written(ProductionLine line) {
        ItemStack stack = new ItemStack(LogosMod.ALCHEMY_MANUSCRIPT.get());
        stack.set(LogosMod.PRODUCTION_LINE.get(), line);
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        return stack;
    }

    /** A written one lists its cards ({@link #describe}). */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> builder, TooltipFlag flag) {
        ProductionLine line = stack.get(LogosMod.PRODUCTION_LINE.get());
        if (line != null) describe(line, builder);
    }

    /** The cards of {@code line} in order, by sign and process, for a tooltip: "🝠 蒸馏 → 🝟 沉淀". */
    static void describe(ProductionLine line, Consumer<Component> builder) {
        List<ProductionLine.Step> steps = line.steps();
        for (int row = 0; row < steps.size(); row += STEPS_A_ROW) {
            MutableComponent text = Component.empty().withStyle(ChatFormatting.GRAY);
            for (int i = row; i < Math.min(row + STEPS_A_ROW, steps.size()); i++) {
                Process p = steps.get(i).process();
                if (i > 0) text.append(i == row ? "→ " : " → ");
                text.append(p.symbol + " ").append(p.displayName());
            }
            builder.accept(text);
        }
    }
}
