package dev.logos.gametest;

import java.util.ArrayList;
import java.util.List;

import dev.logos.LogosMod;
import dev.logos.block.CopyTableBlock;
import dev.logos.block.CopyTableBlockEntity;
import dev.logos.item.PageTier;
import dev.logos.item.SpellPages;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Another mod's item written onto a page at the copy table ({@link SpellPages.Transcriber}), as a scroll of another magic mod would be. */
public final class CopyTranscriberGameTests {
    private CopyTranscriberGameTests() {}

    /** The stand-in scroll: paper bearing this name. */
    static final String SCROLL = "gametest scroll";
    static final String SOURCE = "(spell :name \"誊\" :mana 60 (mark caster #scroll))";
    /** Who took a transcript, and of what, in order. */
    static final List<String> TAKEN = new ArrayList<>();

    static {
        SpellPages.addTranscriber(new SpellPages.Transcriber() {
            @Override
            public boolean accepts(ItemStack original) {
                return original.is(Items.PAPER) && Component.literal(SCROLL).equals(original.get(DataComponents.CUSTOM_NAME));
            }

            @Override
            public ItemStack transcribe(ItemStack original, ItemStack blank) {
                // Its spell needs 60 mana: a basic page (50) is too small.
                PageTier tier = SpellPages.tier(blank);
                return tier == null || tier.capacity() < 60 ? ItemStack.EMPTY : SpellPages.write(blank, SOURCE, null);
            }

            @Override
            public void taken(Player player, ItemStack original, ItemStack result) {
                TAKEN.add(player.getName().getString() + ":" + original.getCount() + ":" + result.get(LogosMod.SPELL_SOURCE.get()));
            }
        });
    }

    static ItemStack scroll() {
        ItemStack s = new ItemStack(Items.PAPER);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(SCROLL));
        return s;
    }

    /** The table takes the scroll, writes it on a big enough page, and taking the page uses up the scroll and one page; plain paper and pages are as before. */
    static void transcribes(GameTestHelper h) {
        BlockPos at = new BlockPos(1, 2, 1);
        h.setBlock(at, LogosMod.COPY_TABLE.get());
        CopyTableBlockEntity table = h.getBlockEntity(at, CopyTableBlockEntity.class);
        h.assertTrue(table.inputs().canPlaceItem(CopyTableBlockEntity.ORIGINAL, scroll()), "the original slot should take the scroll");
        h.assertFalse(table.inputs().canPlaceItem(CopyTableBlockEntity.ORIGINAL, new ItemStack(Items.PAPER)), "plain paper is no original");

        table.inputs().setItem(CopyTableBlockEntity.ORIGINAL, scroll());
        h.assertTrue(table.getBlockState().getValue(CopyTableBlock.LEFT_PAGE) == CopyTableBlock.Sheet.BASIC, "the stand should show the scroll as paper");
        table.inputs().setItem(CopyTableBlockEntity.BLANK, new ItemStack(PageTier.BASIC.blank(), 2));
        h.assertTrue(table.result().isEmpty(), "a page too small for the scroll's spell should give nothing");

        table.inputs().setItem(CopyTableBlockEntity.BLANK, new ItemStack(PageTier.CRYSTAL.blank(), 3));
        ItemStack page = table.result();
        h.assertTrue(page.is(PageTier.CRYSTAL.inscribed()), "the scroll should be written on a crystal page, got " + page);
        h.assertTrue(SOURCE.equals(page.get(LogosMod.SPELL_SOURCE.get())), "the page lost the scroll's spell");

        ServerPlayer p = h.makeMockServerPlayerInLevel();
        TAKEN.clear();
        table.onCopyTaken(p);
        h.assertTrue(TAKEN.equals(List.of(p.getName().getString() + ":1:" + SOURCE)), "the transcriber should see the taking once, before the scroll is used up: " + TAKEN);
        h.assertTrue(table.inputs().getItem(CopyTableBlockEntity.ORIGINAL).isEmpty(), "the scroll should be used up");
        h.assertTrue(table.inputs().getItem(CopyTableBlockEntity.BLANK).getCount() == 2, "one empty page should be used up");
        h.assertTrue(table.result().isEmpty(), "no scroll, no page");

        // A written page is still copied as one, and kept.
        String src = "(spell :name \"抄\" :mana 10 (mark caster #c))";
        table.inputs().setItem(CopyTableBlockEntity.ORIGINAL, SpellPages.inscribed(src, null));
        h.assertTrue(src.equals(table.result().get(LogosMod.SPELL_SOURCE.get())), "a page should copy as before");
        TAKEN.clear();
        table.onCopyTaken(p);
        h.assertTrue(TAKEN.isEmpty() && SpellPages.isInscribed(table.inputs().getItem(CopyTableBlockEntity.ORIGINAL)), "copying a page should keep it and call no transcriber");
        h.assertTrue(table.inputs().getItem(CopyTableBlockEntity.BLANK).getCount() == 1, "the page copy should use one empty page");
        h.succeed();
    }
}
