package dev.logos.client.uitest;

import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.gui.GraphPreview;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.LogosMod;
import dev.logos.client.ClientHooks;
import dev.logos.graph.GraphBuilder;
import dev.logos.graph.GraphCompiler;
import dev.logos.graph.RuneNodes;
import dev.logos.graph.SpecialNodes;
import dev.logos.graph.SpellGraph;
import dev.logos.item.PageTier;
import dev.logos.item.SpellPages;
import dev.logos.lang.Compiler;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import dev.logos.port.ProblemReporter;
import net.minecraft.world.item.ItemStack;
import dev.logos.port.TagValueOutput;

/**
 * A page the workbench can no longer read whole is not opened as a blank or a shortened spell: a source that no longer
 * compiles (a rune whose mod is gone) opens as its text on a note with its error in the status, and a drawing that lost
 * a node to a missing class is passed over for the source. Run: {@code gradlew runClient -PldTest=logos_unreadable_page -PldTestHeadless}.
 */
@LDLRegisterClient(name = "logos_unreadable_page", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class UnreadablePageScenario implements UIScenario {
    /** Written with a rune from a mod that is no longer installed. */
    private static final String BROKEN = String.join("\n",
            ";; 残页",
            "(spell :name \"残页\" :mana 60",
            "  (projectile",
            "    (on-hit",
            "      (scroll-recite \"irons_spellbooks:fireball\" 3)",
            "      (damage target 5 fire))))");
    private static final String SOUND = "(spell :name \"灼弹\" :mana 30 (projectile (on-hit (damage target 5 fire))))";

    @Override
    public void configure(ScenarioOptions o) {
        o.tags("logos").guiScale(2);
    }

    private static SpellGraph graph(TestContext ctx) {
        return (SpellGraph) ctx.ui().select("#spell_navigation", GraphPreview.class).findFirst().orElseThrow().graphView.getGraph();
    }

    private static String status(TestContext ctx) {
        return ctx.ui().select("#status", Label.class).findFirst().orElseThrow().getText().getString();
    }

    /** A page holding {@code source} and the sound spell's drawing, saved while its damage rune's class had another name. */
    private static ItemStack withLostNode(String source) {
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, Platform.getFrozenRegistry());
        dev.logos.port.Persisted.serialize(GraphBuilder.build(Compiler.compile(SOUND)).graphModel, out);
        CompoundTag drawing = out.buildResult();
        if (rename(drawing) != 1) throw new IllegalStateException("the damage node was not found in the saved drawing");
        ItemStack page = SpellPages.inscribed(PageTier.BASIC, source, null);
        page.set(LogosMod.SPELL_GRAPH.get(), drawing);
        return page;
    }

    private static int rename(Tag tag) {
        int n = 0;
        if (tag instanceof CompoundTag c) {
            if (c.getString("nodeClass").equals(RuneNodes.Damage.class.getName())) {
                c.putString("nodeClass", "dev.logos.compat.gone.GoneNodes$Damage");
                return 1;
            }
            for (String k : c.getAllKeys()) n += rename(c.get(k));
        } else if (tag instanceof ListTag list) {
            for (Tag t : list) n += rename(t);
        }
        return n;
    }

    /** The canvas holds a fresh root and the page's text on one note, unchanged; the status says why, and nothing can be written yet. */
    private static void showsText(TestContext ctx, String source) {
        var model = graph(ctx).graphModel;
        ctx.check("one note (" + model.getStickyNoteModels().size() + ")", model.getStickyNoteModels().size() == 1);
        ctx.check("the note holds the page's text as written", model.getStickyNoteModels().getFirst().getContent().equals(source));
        ctx.check("only a root is drawn (" + model.getNodeModels().size() + ")", model.getNodeModels().size() == 1
                && graph(ctx).getNodes().getFirst() instanceof SpecialNodes.SpellRoot);
        ctx.check("the status says the page no longer reads", status(ctx).contains(LangText.before("logos.editor.unreadable")));
        ctx.check("the status names the missing rune", status(ctx).contains("scroll-recite"));
        ctx.check("nothing writable yet", !GraphCompiler.compile(graph(ctx)).ok());
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.step("open a page whose source no longer compiles", ctx -> ClientHooks.openTableEditor(BlockPos.ZERO,
                        SpellPages.inscribed(PageTier.BASIC, BROKEN, null)))
                .awaitModularUI()
                .ticks(10)
                .step("it opens as its text", ctx -> showsText(ctx, BROKEN))
                .screenshot("unreadable_page_text")
                .click("#load_template")
                .ticks(3)
                .step("a spell drawn over it can be written, the page's state still shown", ctx -> {
                    ctx.check("the template holds", GraphCompiler.compile(graph(ctx)).ok());
                    ctx.check("the page's state stays until written", status(ctx).contains(LangText.before("logos.editor.unreadable")));
                })
                .closeScreen()
                .ticks(3)
                .step("open a page whose drawing lost a node but whose source compiles", ctx -> ClientHooks.openTableEditor(BlockPos.ZERO,
                        withLostNode(SOUND)))
                .awaitModularUI()
                .ticks(10)
                .step("it is rebuilt whole from the source", ctx -> {
                    var g = graph(ctx);
                    ctx.check("no empty node shells", g.graphModel.getNodeModels().stream()
                            .noneMatch(m -> m instanceof ICustomNodeModel c && c.getNode() == null));
                    ctx.check("the damage rune is back", g.getNodes().stream().anyMatch(n -> n instanceof RuneNodes.Damage));
                    var r = GraphCompiler.compile(g);
                    ctx.check("it compiles to the page's spell", r.ok() && r.source().contains("damage"));
                    ctx.check("no unreadable state", !status(ctx).contains(LangText.before("logos.editor.unreadable")));
                })
                .screenshot("lossy_drawing_rebuilt")
                .closeScreen()
                .ticks(3)
                .step("open a page whose drawing lost a node and whose source no longer compiles", ctx -> ClientHooks.openTableEditor(BlockPos.ZERO,
                        withLostNode(BROKEN)))
                .awaitModularUI()
                .ticks(10)
                .step("it opens as its text too", ctx -> showsText(ctx, BROKEN))
                .closeScreen();
    }
}
