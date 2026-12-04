package dev.logos.block;

import java.util.Map;

import javax.annotation.Nullable;

import com.lowdragmc.lowdraglib2.gui.factory.BlockUIMenuType;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 赫尔墨斯之匣 set down: a case lying open, its lid standing at the back. Right-click opens it; broken,
 * even by an explosion (as a shulker box), it drops itself with everything it holds
 * ({@link HermesCaseBlockEntity}). Beside an alchemy table, the table takes designated materials from it
 * and puts its products into it.
 */
public class HermesCaseBlock extends HorizontalDirectionalBlock implements EntityBlock, BlockUIMenuType.BlockUI {
    public static final MapCodec<HermesCaseBlock> CODEC = simpleCodec(HermesCaseBlock::new);
    /** The case's body, and its open lid leaning back, for a case facing north. */
    private static final Map<Direction, VoxelShape> SHAPES = dev.logos.port.ShapeRotations.rotateHorizontal(Shapes.or(
            Block.box(1, 0, 3, 15, 4, 12), Block.box(1, 4, 12, 15, 12.5, 16)));

    public HermesCaseBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<HermesCaseBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(FACING));
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HermesCaseBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) {
            BlockUIMenuType.openUI(sp, pos);
            playOpened(level, pos);
        }
        return InteractionResult.SUCCESS;
    }

    /** The latches springing and the lid swinging up, wherever a case is opened. */
    static void playOpened(Level level, BlockPos pos) {
        level.playSound(null, pos, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS, 0.5f, 1.3f);
    }

    /** In creative, breaking a case that holds something still drops it with its contents, as a shulker box does. */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && player.isCreative() && level.getBlockEntity(pos) instanceof HermesCaseBlockEntity box
                && !box.contents().isEmpty()) {
            ItemStack stack = new ItemStack(this);
            stack.applyComponents(box.collectComponents());
            ItemEntity dropped = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack);
            dropped.setDefaultPickUpDelay();
            level.addFreshEntity(dropped);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    /** The compartments on the case's lid, the general slots in its body, and one's inventory: see {@link HermesCaseUI}. */
    @Override
    public ModularUI createUI(BlockUIMenuType.BlockUIHolder holder) {
        return HermesCaseUI.placed(holder);
    }
}
