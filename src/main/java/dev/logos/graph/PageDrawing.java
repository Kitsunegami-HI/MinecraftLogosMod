package dev.logos.graph;

import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;

import net.minecraft.nbt.CompoundTag;

/**
 * Which picture of a written page the workbench opens. A page keeps its source and, when it was drawn, the drawing.
 * The drawing names each node by its Java class, and a node whose class is gone (its rune's mod was removed) does not
 * come back when the drawing is read: written back, the page would lose that part without the player ever seeing it.
 * So a drawing that lost nodes gives way to the source, which still holds the whole spell, and a source that no longer
 * compiles opens as its own text rather than as a blank page.
 */
public final class PageDrawing {
    /** The page's drawing: none (or one that could not be read at all), read whole, or read with nodes left out. */
    public enum Drawing { NONE, WHOLE, LOSSY }

    /** The page's source: none, compiling, or no longer compiling. */
    public enum Source { NONE, COMPILES, BROKEN }

    /** What the canvas opens with. */
    public enum Open {
        /** The saved drawing. */
        DRAWING,
        /** A drawing rebuilt from the source, with its ;; notes. */
        SOURCE,
        /** The source's text on a note beside a fresh root, its error shown: what the page holds stays in view. */
        TEXT,
        /** A fresh root: the page holds nothing. */
        BLANK
    }

    private PageDrawing() {}

    /** A whole drawing opens as it was; otherwise the source decides, and what is left of a drawing serves only a page with no source. */
    public static Open open(Drawing drawing, Source source) {
        if (drawing == Drawing.WHOLE) return Open.DRAWING;
        return switch (source) {
            case COMPILES -> Open.SOURCE;
            case BROKEN -> Open.TEXT;
            case NONE -> drawing == Drawing.LOSSY ? Open.DRAWING : Open.BLANK;
        };
    }

    /**
     * Whether reading {@code saved} into {@code graph} left nodes out. The toolkit reports neither kind of loss, it only
     * logs them: a node whose class it no longer finds stays as an empty shell (no rune, no ports, its wires parked on
     * placeholders the compiler does not follow), and one it cannot read at all is dropped.
     */
    public static boolean lossy(SpellGraph graph, CompoundTag saved) {
        var models = graph.graphModel.getNodeModels();
        for (var m : models) if (m instanceof ICustomNodeModel custom && custom.getNode() == null) return true;
        // The toolkit keeps the nodes it saved under "_additional"; fewer read back than were saved is a loss as well.
        return models.size() < saved.getCompound("_additional").getList("nodes", net.minecraft.nbt.Tag.TAG_COMPOUND).size();
    }
}
