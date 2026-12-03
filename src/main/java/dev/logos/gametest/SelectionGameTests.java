package dev.logos.gametest;

import dev.logos.lang.Status;
import dev.logos.runtime.Casting;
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

    private static void cast(GameTestHelper h, ServerPlayer p, String src) {
        SpellInstance inst = Casting.cast(p, Casting.compile(src), null, null);
        h.assertTrue(inst != null, "cast was refused: " + src);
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
}
