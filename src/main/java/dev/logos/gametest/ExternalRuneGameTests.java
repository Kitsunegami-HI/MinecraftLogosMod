package dev.logos.gametest;

import com.lowdragmc.lowdraglib2.nodegraphtookit.api.node.NodeAttribute;

import dev.logos.graph.GraphBuilder;
import dev.logos.graph.GraphCompiler;
import dev.logos.graph.RuneNode;
import dev.logos.graph.RuneNodes;
import dev.logos.graph.SpellGraph;
import dev.logos.lang.Category;
import dev.logos.lang.Compiler;
import dev.logos.lang.LogosError;
import dev.logos.lang.Runes;
import dev.logos.lang.Type;
import net.minecraft.gametest.framework.GameTestHelper;

/** Another mod's rune ({@link Runes#external}) is drawn in the editor by the node that mod registers ({@link RuneNodes#register}). */
public final class ExternalRuneGameTests {
    private ExternalRuneGameTests() {}

    static final String CHANT = "gametest-chant";
    /** One whose mod gave it no node. */
    static final String SILENT = "gametest-silent";
    /** One that picks a word from its mod's list. */
    static final String RECITE = "gametest-recite";
    /** That mod's words; a test drops one, as the mod might when its config changes. */
    static final java.util.List<String> SPELLS = new java.util.concurrent.CopyOnWriteArrayList<>(java.util.List.of("ember", "gale"));

    static {
        if (Runes.get(CHANT) == null) {
            Runes.external(CHANT, Category.EFFECT, Type.ACTION).opt("power", Type.NUM, "3").doc("世界内测试用的外部符文。").exec((n, c) -> null);
            RuneNodes.register(CHANT, ChantNode::new);
        }
        if (Runes.get(SILENT) == null) Runes.external(SILENT, Category.EFFECT, Type.ACTION).doc("世界内测试用的、没有节点的外部符文。").exec((n, c) -> null);
        if (Runes.get(RECITE) == null) {
            Runes.external(RECITE, Category.EFFECT, Type.ACTION).pick("spell", () -> SPELLS, null).unlearned()
                    .doc("世界内测试用的、从词表里取词的外部符文。").exec((n, c) -> null);
            RuneNodes.register(RECITE, ReciteNode::new);
        }
    }

    /** The node a mod writes for its rune, as Logos's own are written in {@link RuneNodes}. */
    @NodeAttribute(name = CHANT, group = RuneNodes.EFFECT, graphTypes = SpellGraph.class)
    public static final class ChantNode extends RuneNode {
        public ChantNode() {
            super(CHANT);
        }
    }

    @NodeAttribute(name = RECITE, group = RuneNodes.EFFECT, graphTypes = SpellGraph.class)
    public static final class ReciteNode extends RuneNode {
        public ReciteNode() {
            super(RECITE);
        }
    }

    /** The word picked from its mod's list stays through the graph; one the list has dropped since is kept for the compiler to name. */
    static void pickedWordKept(GameTestHelper h) {
        if (!SPELLS.contains("gale")) SPELLS.add("gale");
        SpellGraph graph = GraphBuilder.build(Compiler.compile("(spell :mana 20 (" + RECITE + " :spell gale))"));
        GraphCompiler.Result r = GraphCompiler.compile(graph);
        h.assertTrue(r.ok() && r.source().contains(":spell gale"), "the picked word should survive the graph: " + r.error() + " " + r.source());
        SPELLS.remove("gale");
        try {
            GraphCompiler.Result gone = GraphCompiler.compile(graph);
            h.assertTrue(!gone.ok() && gone.error() != null && gone.error().contains("gale"),
                    "a word the list no longer holds should be named, not dropped: " + gone.error() + " " + gone.source());
        } finally {
            SPELLS.add("gale");
        }
        h.succeed();
    }

    /** Drawn as its mod's node and compiled back the same; one with no node is refused by name rather than crashing. */
    static void drawnByItsModsNode(GameTestHelper h) {
        SpellGraph graph = GraphBuilder.build(Compiler.compile("(spell :mana 20 (" + CHANT + " 5))"));
        h.assertTrue(graph.getNodes().stream().anyMatch(n -> n instanceof ChantNode), "the rune should become its mod's node");
        GraphCompiler.Result r = GraphCompiler.compile(graph);
        h.assertTrue(r.ok() && r.source().contains("(" + CHANT + " 5)"), "it should compile back the same: " + r.error() + " " + r.source());
        LogosError refused = null;
        try {
            GraphBuilder.build(Compiler.compile("(" + SILENT + ")"));
        } catch (LogosError e) {
            refused = e;
        }
        h.assertTrue(refused != null && refused.getMessage().contains(SILENT), "a rune with no node should be refused by name: " + refused);
        h.succeed();
    }
}
