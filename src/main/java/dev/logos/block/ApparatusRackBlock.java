package dev.logos.block;

import java.util.Map;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 扩展器皿组: a board of extra apparatus standing on the back edge of an alchemy table, one over each
 * half; each lets the table hold {@link AlchemyTableBlockEntity#RACK_CARDS} more process cards. It
 * takes the facing and the half of the table under it, so it fits that half and two read as one
 * board; anywhere else it faces its placer like the table would.
 */
public class ApparatusRackBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<ApparatusRackBlock> CODEC = simpleCodec(ApparatusRackBlock::new);
    /** Only the board along the back: through the rest one reaches the table below. */
    private static final Map<Direction, VoxelShape> SHAPES = Shapes.rotateHorizontal(Block.box(0, 0, 12, 16, 16, 16));

    public ApparatusRackBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(AlchemyTableBlock.PART, AlchemyTableBlock.Part.MAIN));
    }

    @Override
    protected MapCodec<ApparatusRackBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, AlchemyTableBlock.PART);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState below = context.getLevel().getBlockState(context.getClickedPos().below());
        return below.getBlock() instanceof AlchemyTableBlock ? fitted(defaultBlockState(), below)
                : defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    /** Fits itself again to a table that comes or turns below it. */
    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction toNeighbour,
            BlockPos neighbourPos, BlockState neighbour, RandomSource random) {
        return toNeighbour == Direction.DOWN && neighbour.getBlock() instanceof AlchemyTableBlock ? fitted(state, neighbour)
                : super.updateShape(state, level, ticks, pos, toNeighbour, neighbourPos, neighbour, random);
    }

    private static BlockState fitted(BlockState rack, BlockState table) {
        return rack.setValue(FACING, table.getValue(FACING)).setValue(AlchemyTableBlock.PART, table.getValue(AlchemyTableBlock.PART));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }
}
