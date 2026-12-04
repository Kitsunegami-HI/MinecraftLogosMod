package dev.logos.client.uitest;

import java.util.List;

import com.lowdragmc.lowdraglib2.registry.RegistrationEnvironment;
import com.lowdragmc.lowdraglib2.registry.annotation.LDLRegisterClient;
import com.lowdragmc.lowdraglib2.uitest.ScenarioBuilder;
import com.lowdragmc.lowdraglib2.uitest.ScenarioOptions;
import com.lowdragmc.lowdraglib2.uitest.UIScenario;

import dev.logos.LogosMod;
import dev.logos.block.AlchemyTableBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Real-client look at apparatus racks on alchemy tables in all four facings: in the back row each
 * table has a rack over both halves, in the front row one rack (over the main half facing north and
 * south, over the side half facing east and west). The racks are set down before their tables, so
 * they must turn to fit the table that comes under them. Each two-rack table is seen from its front,
 * its back and its side end, each one-rack table from its front; last, the rack as an item: in a
 * frame, on the ground and held by an armour stand.
 * Run: {@code gradlew runClient -PldTest=logos_apparatus_rack}.
 */
@LDLRegisterClient(name = "logos_apparatus_rack", group = "logos", registry = UIScenario.REGISTRY,
        environment = RegistrationEnvironment.DEV_ONLY)
public class ApparatusRackScenario implements UIScenario {
    private static final BlockPos ORIGIN = new BlockPos(0, 100, 0);
    private static final Direction[] FACINGS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    /** How far the camera stands from a table's centre, and the eye's height above its floor. */
    private static final double DISTANCE = 3.4, EYE = 1.75;

    @Override
    public void configure(ScenarioOptions o) {
        o.tags("logos", "alchemy").guiScale(2);
    }

    /** The main half of the table in row {@code row} (0: two racks, 1: one), column {@code i}. */
    private static BlockPos main(int row, int i) {
        return ORIGIN.offset(i * 8, 1, row * 9);
    }

    private static BlockState table(int i) {
        return LogosMod.ALCHEMY_TABLE.get().defaultBlockState().setValue(AlchemyTableBlock.FACING, FACINGS[i]);
    }

    /** The middle of the table's top, between its halves. */
    private static Vec3 centre(int row, int i) {
        BlockPos main = main(row, i);
        return Vec3.atBottomCenterOf(main).add(Vec3.atBottomCenterOf(AlchemyTableBlock.otherHalf(main, table(i)))).scale(0.5);
    }

    /** Stands the camera {@code DISTANCE} from the table's centre along {@code away}, looking back at it. */
    private static ScenarioBuilder look(ScenarioBuilder s, int row, int i, Direction away, String shot) {
        Vec3 eye = centre(row, i).add(away.getStepX() * DISTANCE, EYE, away.getStepZ() * DISTANCE);
        return s.teleportPlayer(eye.x, eye.y - 1.62, eye.z, away.getOpposite().toYRot(), 18).ticks(10).screenshot(shot);
    }

    @Override
    public void define(ScenarioBuilder s) {
        s.setGameMode(GameType.CREATIVE)
                .runCommand("time set noon")
                .runCommand("weather clear")
                .clearArea(ORIGIN.offset(12, 8, 6), 20)
                .fill(ORIGIN.offset(-5, 0, -5), ORIGIN.offset(30, 0, 15), Blocks.SMOOTH_STONE.defaultBlockState())
                .server("racks first, then the tables under them", sc -> {
                    var level = sc.player().level();
                    BlockState rack = LogosMod.APPARATUS_RACK.get().defaultBlockState();
                    for (int i = 0; i < FACINGS.length; i++) {
                        BlockState main = table(i);
                        for (int row = 0; row < 2; row++) {
                            BlockPos at = main(row, i), side = AlchemyTableBlock.otherHalf(at, main);
                            if (row == 0 || i % 2 == 0) level.setBlock(at.above(), rack, 3);
                            if (row == 0 || i % 2 == 1) level.setBlock(side.above(), rack, 3);
                            level.setBlock(at, main, 3);
                            level.setBlock(side, main.setValue(AlchemyTableBlock.PART, AlchemyTableBlock.Part.SIDE), 3);
                        }
                    }
                })
                .checkServer("the racks turned to fit their tables", sc -> {
                    var level = sc.player().level();
                    for (int i = 0; i < FACINGS.length; i++) {
                        for (BlockPos half : List.of(main(0, i), AlchemyTableBlock.otherHalf(main(0, i), table(i)))) {
                            BlockState under = level.getBlockState(half), over = level.getBlockState(half.above());
                            if (over.getValue(AlchemyTableBlock.FACING) != under.getValue(AlchemyTableBlock.FACING)
                                    || over.getValue(AlchemyTableBlock.PART) != under.getValue(AlchemyTableBlock.PART)) return false;
                        }
                    }
                    return true;
                })
                // Up in the air first: flying stops as soon as one stands on the ground.
                .teleportPlayer(ORIGIN.getX() + 12.5, ORIGIN.getY() + 12, ORIGIN.getZ() + 5.0, 0, 90)
                .server("fly, so the camera stays where it is put", sc -> {
                    sc.player().getAbilities().flying = true;
                    sc.player().onUpdateAbilities();
                })
                .ticks(30)
                .screenshot("racks_from_above");
        for (int i = 0; i < FACINGS.length; i++) {
            String name = FACINGS[i].getSerializedName();
            // The side half lies this way from the main half.
            Direction toSide = FACINGS[i].getCounterClockWise();
            look(s, 0, i, FACINGS[i], name + "_two_racks_front");
            look(s, 0, i, FACINGS[i].getOpposite(), name + "_two_racks_back");
            look(s, 0, i, toSide, name + "_two_racks_side_end");
            look(s, 1, i, FACINGS[i], name + "_one_rack_front");
        }
        BlockPos wall = ORIGIN.offset(12, 1, 3);
        s.server("a rack in an item frame, one on the ground and one held by an armour stand", sc -> {
                    var level = sc.player().level();
                    level.setBlock(wall, Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                    level.setBlock(wall.above(), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
                    ItemFrame frame = new ItemFrame(level, wall.above().south(), Direction.SOUTH);
                    frame.setItem(new ItemStack(LogosMod.APPARATUS_RACK_ITEM.get()));
                    level.addFreshEntity(frame);
                    ItemEntity dropped = new ItemEntity(level, wall.getX() + 2.5, wall.getY(), wall.getZ() + 1.5, new ItemStack(LogosMod.APPARATUS_RACK_ITEM.get()));
                    dropped.setNeverPickUp();
                    level.addFreshEntity(dropped);
                    ArmorStand stand = new ArmorStand(level, wall.getX() - 0.5, wall.getY(), wall.getZ() + 1.5);
                    stand.setShowArms(true);
                    stand.setYRot(20);
                    stand.setYBodyRot(20);
                    stand.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(LogosMod.APPARATUS_RACK_ITEM.get()));
                    level.addFreshEntity(stand);
                })
                .teleportPlayer(wall.getX() + 1.5, wall.getY(), wall.getZ() + 3.6, 180, 12)
                .ticks(20)
                .screenshot("rack_as_an_item");
    }
}
