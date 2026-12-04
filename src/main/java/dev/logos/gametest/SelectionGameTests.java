package dev.logos.gametest;

import dev.logos.lang.Status;
import dev.logos.runtime.Casting;
import dev.logos.runtime.Familiars;
import dev.logos.runtime.PlayerMagic;
import dev.logos.runtime.SpellInstance;
import dev.logos.runtime.StatusData;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Choosing whom a spell takes: the filters and pickers a selector's group goes through. */
final class SelectionGameTests {
    private SelectionGameTests() {}

    private static ServerPlayer caster(GameTestHelper h) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(x, 1, z, Blocks.STONE);
        @SuppressWarnings("removal")
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        Vec3 pos = h.absoluteVec(new Vec3(4.5, 2, 4.5));
        p.snapTo(pos.x, pos.y, pos.z, 0, 0);
        PlayerMagic m = PlayerMagic.of(p);
        m.baseMaxMana = m.mana = 10000;
        m.trace = false;
        return p;
    }

    private static <T extends Mob> T mob(GameTestHelper h, EntityType<T> type, double x, double z) {
        T e = h.spawn(type, new Vec3(x, 2, z));
        e.setNoAi(true);
        return e;
    }

    private static SpellInstance cast(GameTestHelper h, ServerPlayer p, String src) {
        SpellInstance inst = Casting.cast(p, Casting.compile(src), null, null);
        h.assertTrue(inst != null, "cast was refused: " + src);
        return inst;
    }

    private static boolean has(Entity e, String mark) {
        return StatusData.has(e, new Status(mark));
    }

    /**
     * marked-with lets through whoever bears the mark, caster and pet alike, and only them; :stacks asks for more of it,
     * and except turns it round to those without.
     */
    static void markedWith(GameTestHelper h) {
        ServerPlayer p = caster(h);
        Status star = new Status("#star");
        var twice = mob(h, EntityType.HUSK, 2.5, 4.5);
        var once = mob(h, EntityType.HUSK, 6.5, 4.5);
        var bare = mob(h, EntityType.COW, 4.5, 2.5);
        var wolf = mob(h, EntityType.WOLF, 4.5, 6.5);
        wolf.tame(p);
        StatusData.mark(twice, star, 2);
        StatusData.mark(once, star, 1);
        StatusData.mark(wolf, star, 1);
        StatusData.mark(p, star, 1);

        cast(h, p, "(spell :mana 100 (each (entities :radius 8 :filter (marked-with #star)) (mark target #hit)))");
        h.assertTrue(has(twice, "#hit") && has(once, "#hit"), "both marked husks should be taken");
        h.assertTrue(has(wolf, "#hit") && has(p, "#hit"), "a marked pet and a marked caster are taken too: it reads the mark, not the side");
        h.assertFalse(has(bare, "#hit"), "the unmarked cow should be left out");

        cast(h, p, "(spell :mana 100 (each (entities :radius 8 :filter (marked-with #star :stacks 2)) (mark target #two)))");
        h.assertTrue(has(twice, "#two") && !has(once, "#two") && !has(p, "#two"), ":stacks 2 should take only the husk marked twice");

        cast(h, p, "(spell :mana 100 (each (entities :radius 8 :filter (except (kind all) (marked-with #star))) (mark target #bare)))");
        h.assertTrue(has(bare, "#bare"), "except should take the one without the mark");
        h.assertTrue(!has(twice, "#bare") && !has(wolf, "#bare") && !has(p, "#bare"), "except should leave every marked one out");
        h.succeed();
    }

    /** among lets a group into any filter: the marked enemies into entities' filter, and, with except, everyone but the one remembered. */
    static void among(GameTestHelper h) {
        ServerPlayer p = caster(h);
        var marked = mob(h, EntityType.HUSK, 2.5, 4.5);
        var near = mob(h, EntityType.HUSK, 4.5, 6.0);
        var far = mob(h, EntityType.HUSK, 7.5, 7.5);
        StatusData.mark(marked, new Status("#star"), 1);

        cast(h, p, "(spell :mana 100 (each (entities :radius 8 :filter (among (marked #star :radius 8))) (mark target #in)))");
        h.assertTrue(has(marked, "#in") && !has(near, "#in") && !has(far, "#in") && !has(p, "#in"), "only the marked husk is among the marked");

        cast(h, p, "(spell :mana 100 (let $first (nearest :radius 8) (each (enemies :radius 8 :filter (except (kind all) (among $first))) (mark target #rest))))");
        h.assertTrue(!has(near, "#rest") && has(marked, "#rest") && has(far, "#rest"), "everyone but the nearest husk should be taken");
        h.succeed();
    }

    /**
     * pick and take choose by distance, wounds, health or chance; most-hurt passes over the unhurt; take keeps its group's
     * radius, so a group effect over the few it took costs what one over the whole search does.
     */
    static void pickAndTake(GameTestHelper h) {
        ServerPlayer p = caster(h);
        var near = mob(h, EntityType.HUSK, 4.5, 6.0);
        var hurt = mob(h, EntityType.HUSK, 2.0, 4.5);
        var far = mob(h, EntityType.HUSK, 8.0, 1.0);
        hurt.setHealth(5);

        cast(h, p, "(spell :mana 100 (mark (pick (enemies :radius 8)) #near) (mark (pick (enemies :radius 8) :by farthest) #far)"
                + " (mark (pick (enemies :radius 8) :by most-hurt) #hurt) (mark (pick (enemies :radius 8) :by most-hp) #hale))");
        h.assertTrue(has(near, "#near") && !has(hurt, "#near") && !has(far, "#near"), "nearest should pick the closest husk");
        h.assertTrue(has(far, "#far") && !has(near, "#far"), "farthest should pick the farthest husk");
        h.assertTrue(has(hurt, "#hurt") && !has(near, "#hurt") && !has(far, "#hurt"), "most-hurt should pick the wounded husk");
        h.assertTrue(!has(hurt, "#hale"), "most-hp should not pick the wounded husk");

        cast(h, p, "(spell :mana 100 (each (take (enemies :radius 8) 2) (mark target #two)) (mark (take (enemies :radius 8) 2 :by random) #luck)"
                + " (mark (pick (entities :radius 8 :filter (kind caster)) :by most-hurt) #mended))");
        h.assertTrue(has(near, "#two") && has(hurt, "#two") && !has(far, "#two"), "take 2 should take the two nearest");
        h.assertTrue(java.util.stream.Stream.of(near, hurt, far).filter(e -> has(e, "#luck")).count() == 2, "take 2 at random should take two");
        h.assertTrue(!has(p, "#mended"), "most-hurt should pick nobody when nobody is hurt");

        SpellInstance whole = cast(h, p, "(spell :mana 100 (damage-all (enemies :radius 8) 1))");
        SpellInstance few = cast(h, p, "(spell :mana 100 (damage-all (take (enemies :radius 8) 1) 1))");
        h.assertTrue(Math.abs(whole.mana - few.mana) < 1e-6, "take should not make a group effect cheaper: " + whole.mana + " vs " + few.mana);
        h.succeed();
    }

    /** :in takes only what is inside a dome's room or a field's ball, whatever :radius says; entities takes the caster in too, enemies never. */
    static void inForm(GameTestHelper h) {
        ServerPlayer p = caster(h);
        var inside = mob(h, EntityType.HUSK, 6.5, 4.5);
        var outside = mob(h, EntityType.HUSK, 4.5, 8.5);

        cast(h, p, "(spell :mana 2000 (let $dome (construct :shape dome :radius 3 :at (above (pos-of caster) -1.4) :solid (kind none) :life 1)"
                + " (each (entities :in $dome :radius 1) (mark target #dome))))");
        h.assertTrue(has(inside, "#dome") && has(p, "#dome"), "the husk and the caster under the dome should be taken");
        h.assertFalse(has(outside, "#dome"), "the husk outside the dome should be left out");

        cast(h, p, "(spell :mana 500 (field :radius 3 :life 1 :every 0.25 (on-tick (each (enemies :in form) (mark target #field)))))");
        h.succeedWhen(() -> {
            h.assertTrue(has(inside, "#field"), "the husk in the field should be taken");
            h.assertTrue(!has(outside, "#field") && !has(p, "#field"), "the husk outside, and the caster, should not");
        });
    }

    /** where asks its condition of each candidate, it naming that one, while target and here keep their outer meaning. */
    static void where(GameTestHelper h) {
        ServerPlayer p = caster(h);
        var hurt = mob(h, EntityType.HUSK, 2.5, 4.5);
        var hale = mob(h, EntityType.HUSK, 6.5, 4.5);
        var far = mob(h, EntityType.HUSK, 4.5, 8.5);
        hurt.setHealth(5);

        cast(h, p, "(spell :mana 100 (each (enemies :radius 8 :filter (where (< (hp-ratio it) 0.5))) (mark target #low)))");
        h.assertTrue(has(hurt, "#low") && !has(hale, "#low") && !has(far, "#low"), "only the wounded husk is below half health");

        cast(h, p, "(spell :mana 100 (each (enemies :radius 8 :filter (where (> (distance (pos-of it) here) 3))) (mark target #far)))");
        h.assertTrue(has(far, "#far") && !has(hurt, "#far") && !has(hale, "#far"), "here is still the caster's place, so only the far husk is past 3");

        // Inside each, target is the wounded husk; the inner where keeps it, so everyone but it is taken.
        cast(h, p, "(spell :mana 100 (each (enemies :radius 8 :filter (where (< (hp-ratio it) 0.5)))"
                + " (each (enemies :radius 8 :filter (where (not (is it (among target))))) (mark target #other))))");
        h.assertTrue(has(hale, "#other") && has(far, "#other") && !has(hurt, "#other"), "target in the condition should be the outer one");
        h.succeed();
    }

    /** (kind allies) takes the caster's pet and familiar and nobody else; familiars only the familiar; caster only the caster. */
    static void kindSides(GameTestHelper h) {
        ServerPlayer p = caster(h);
        var wolf = mob(h, EntityType.WOLF, 2.5, 4.5);
        wolf.tame(p);
        var familiar = mob(h, EntityType.HUSK, 6.5, 4.5);
        Familiars.bindForTest(familiar, p);
        var cow = mob(h, EntityType.COW, 4.5, 2.5);
        var husk = mob(h, EntityType.HUSK, 4.5, 6.5);

        cast(h, p, "(spell :mana 100 (each (entities :radius 8 :filter (kind allies)) (mark target #ally)))");
        h.assertTrue(has(wolf, "#ally") && has(familiar, "#ally"), "the pet and the familiar are allies");
        h.assertTrue(!has(p, "#ally") && !has(cow, "#ally") && !has(husk, "#ally"), "the caster, the cow and the wild husk are not");

        cast(h, p, "(spell :mana 100 (each (entities :radius 8 :filter (kind familiars)) (mark target #familiar)))");
        h.assertTrue(has(familiar, "#familiar") && !has(wolf, "#familiar") && !has(p, "#familiar"), "only the familiar is a familiar");

        cast(h, p, "(spell :mana 100 (each (entities :radius 8 :filter (kind caster)) (mark target #self)))");
        h.assertTrue(has(p, "#self") && !has(wolf, "#self") && !has(familiar, "#self"), "only the caster is the caster");
        h.succeed();
    }
}
