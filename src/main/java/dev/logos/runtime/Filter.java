package dev.logos.runtime;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;

import dev.logos.lang.Status;
import dev.logos.lang.TargetKind;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A ⊙ filter value: which entities (or blocks) a selector or form admits. Written as an id or
 * {@code #tag} string, a {@code (kind …)}, or a combination of those.
 */
public interface Filter {
    boolean test(SpellInstance inst, Entity e);

    boolean testBlock(BlockState state);

    Filter ANY = new Filter() {
        @Override
        public boolean test(SpellInstance inst, Entity e) {
            return true;
        }

        @Override
        public boolean testBlock(BlockState state) {
            return true;
        }
    };

    /** {@code "minecraft:zombie"} / {@code "#minecraft:undead"}: an id or tag; blank admits everything. */
    static Filter idOrTag(String s) {
        if (s == null || s.isBlank()) return ANY;
        return new Filter() {
            @Override
            public boolean test(SpellInstance inst, Entity e) {
                // A dropped item also answers to the item it carries, so "#minecraft:logs" finds log drops.
                return Targeting.entityMatches(e, s) || (e instanceof ItemEntity ie && Targeting.itemMatches(ie, s));
            }

            @Override
            public boolean testBlock(BlockState state) {
                return Targeting.blockMatches(state, s);
            }
        };
    }

    static Filter of(TargetKind k) {
        return new Filter() {
            @Override
            public boolean test(SpellInstance inst, Entity e) {
                return switch (k) {
                    case ALL -> true;
                    case ENEMIES -> Targeting.isEnemy(inst, e);
                    case HOSTILE -> e instanceof net.minecraft.world.entity.monster.Enemy && Targeting.isEnemy(inst, e);
                    case PLAYERS -> e instanceof Player && e != inst.caster;
                    case LIVING -> e instanceof LivingEntity;
                    case ITEMS -> e instanceof ItemEntity;
                    case PROJECTILES -> e instanceof Projectile;
                    case NOT_CASTER -> e != inst.caster;
                    case ALLIES -> e != inst.caster && Targeting.touches(inst, e) && !Targeting.isEnemy(inst, e);
                    case FAMILIARS -> e instanceof LivingEntity && inst.caster.getUUID().equals(Familiars.masterOf(e));
                    case CASTER -> e == inst.caster;
                    case NONE -> false;
                };
            }

            @Override
            public boolean testBlock(BlockState state) {
                return k == TargetKind.ALL;
            }
        };
    }

    /** A species read from an entity: exact registry type, never a block or an item's contents. */
    static Filter entityType(net.minecraft.world.entity.EntityType<?> type) {
        return new Filter() {
            @Override
            public boolean test(SpellInstance inst, Entity e) {
                return e.getType() == type;
            }

            @Override
            public boolean testBlock(BlockState state) {
                return false;
            }
        };
    }

    /** {@code (marked-with …)}: bearing a status or mark, at least {@code atLeast} of it as {@code stacks} counts; never a block. */
    static Filter markedWith(Status status, double atLeast) {
        return entitiesOnly((inst, e) -> atLeast <= 1 ? StatusData.has(e, status) : StatusData.stacks(e, status) >= atLeast);
    }

    /**
     * {@code (among …)}: one of {@code group}, as it stood when the filter was made. Known by UUID, so a filter kept
     * past its spell (a construct's solid, a familiar's hunt) holds no entity and still knows one that reloads.
     */
    static Filter among(List<? extends Entity> group) {
        Set<UUID> ids = group.stream().map(Entity::getUUID).collect(Collectors.toUnmodifiableSet());
        return entitiesOnly((inst, e) -> ids.contains(e.getUUID()));
    }

    /** A filter that admits the entities {@code test} takes, and no block. */
    private static Filter entitiesOnly(BiPredicate<SpellInstance, Entity> test) {
        return new Filter() {
            @Override
            public boolean test(SpellInstance inst, Entity e) {
                return test.test(inst, e);
            }

            @Override
            public boolean testBlock(BlockState state) {
                return false;
            }
        };
    }

    static Filter anyOf(List<Filter> fs) {
        return new Filter() {
            @Override
            public boolean test(SpellInstance inst, Entity e) {
                return fs.stream().anyMatch(f -> f.test(inst, e));
            }

            @Override
            public boolean testBlock(BlockState state) {
                return fs.stream().anyMatch(f -> f.testBlock(state));
            }
        };
    }

    static Filter allOf(List<Filter> fs) {
        return new Filter() {
            @Override
            public boolean test(SpellInstance inst, Entity e) {
                return fs.stream().allMatch(f -> f.test(inst, e));
            }

            @Override
            public boolean testBlock(BlockState state) {
                return fs.stream().allMatch(f -> f.testBlock(state));
            }
        };
    }

    static Filter except(Filter base, Filter without) {
        return new Filter() {
            @Override
            public boolean test(SpellInstance inst, Entity e) {
                return base.test(inst, e) && !without.test(inst, e);
            }

            @Override
            public boolean testBlock(BlockState state) {
                return base.testBlock(state) && !without.testBlock(state);
            }
        };
    }
}
