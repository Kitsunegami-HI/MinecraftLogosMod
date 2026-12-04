package dev.logos.graph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.lowdragmc.lowdraglib2.Platform;

import dev.logos.graph.PageDrawing.Drawing;
import dev.logos.graph.PageDrawing.Open;
import dev.logos.graph.PageDrawing.Source;
import dev.logos.lang.Compiler;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import dev.logos.port.ProblemReporter;
import dev.logos.port.TagValueInput;
import dev.logos.port.TagValueOutput;

/** How a written page opens in the workbench, and that a drawing read back without some of its nodes is noticed. */
class PageDrawingTest {
    private static final String SPELL = "(spell :name \"测试\" :mana 30 (projectile (on-hit (damage target 5 fire))))";

    @Test
    void aWholeDrawingOpensAsItWas() {
        for (Source s : Source.values()) assertEquals(Open.DRAWING, PageDrawing.open(Drawing.WHOLE, s), s.name());
    }

    @Test
    void aLossyDrawingGivesWayToTheSource() {
        assertEquals(Open.SOURCE, PageDrawing.open(Drawing.LOSSY, Source.COMPILES));
        // Neither shows the whole spell: the text does, so nothing is written over unseen.
        assertEquals(Open.TEXT, PageDrawing.open(Drawing.LOSSY, Source.BROKEN));
        // With no source, what is left of the drawing is all the page has.
        assertEquals(Open.DRAWING, PageDrawing.open(Drawing.LOSSY, Source.NONE));
    }

    @Test
    void withoutADrawingTheSourceDecides() {
        assertEquals(Open.SOURCE, PageDrawing.open(Drawing.NONE, Source.COMPILES));
        assertEquals(Open.TEXT, PageDrawing.open(Drawing.NONE, Source.BROKEN));
        assertEquals(Open.BLANK, PageDrawing.open(Drawing.NONE, Source.NONE));
    }

    @Test
    void aDrawingReadBackWholeIsNotLossy() {
        CompoundTag saved = save(GraphBuilder.build(Compiler.compile(SPELL)));
        SpellGraph read = read(saved);
        assertTrue(read.graphModel.getNodeModels().size() > 1, "the drawing should come back with its nodes");
        assertEquals(read.graphModel.getNodeModels().size(), saved.getCompound("_additional").getList("nodes", net.minecraft.nbt.Tag.TAG_COMPOUND).size(),
                "the toolkit should keep its nodes where lossy() counts them");
        assertFalse(PageDrawing.lossy(read, saved));
    }

    @Test
    void aNodeWhoseClassIsGoneIsALoss() {
        CompoundTag saved = save(GraphBuilder.build(Compiler.compile(SPELL)));
        assertEquals(1, onDamage(saved, "nodeClass", "dev.logos.compat.gone.GoneNodes$Damage"));
        assertTrue(PageDrawing.lossy(read(saved), saved));
    }

    @Test
    void aNodeTheToolkitCannotReadIsALoss() {
        CompoundTag saved = save(GraphBuilder.build(Compiler.compile(SPELL)));
        // An unknown kind of node is not kept even as a shell: only the count shows it is gone.
        assertEquals(1, onDamage(saved, "_type", "gone"));
        assertTrue(PageDrawing.lossy(read(saved), saved));
    }

    private static CompoundTag save(SpellGraph graph) {
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, Platform.getFrozenRegistry());
        dev.logos.port.Persisted.serialize(graph.graphModel, out);
        return out.buildResult();
    }

    private static SpellGraph read(CompoundTag saved) {
        SpellGraph g = new SpellGraph();
        dev.logos.port.Persisted.deserialize(g.graphModel, TagValueInput.create(ProblemReporter.DISCARDING, Platform.getFrozenRegistry(), saved));
        return g;
    }

    /** Sets {@code key} to {@code value} on the saved damage node, wherever the toolkit keeps it; returns how many it changed. */
    private static int onDamage(Tag tag, String key, String value) {
        int n = 0;
        if (tag instanceof CompoundTag c) {
            if (c.getString("nodeClass").equals(RuneNodes.Damage.class.getName())) {
                c.putString(key, value);
                return 1;
            }
            for (String k : c.getAllKeys()) n += onDamage(c.get(k), key, value);
        } else if (tag instanceof ListTag list) {
            for (Tag t : list) n += onDamage(t, key, value);
        }
        return n;
    }
}
