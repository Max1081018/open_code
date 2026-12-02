package dev.hollowing.block;

import dev.hollowing.registry.ModSounds;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * A candle of black tallow. While it burns, the Hollowed will not come near it and
 * dread drains instead of building. It also burns down on its own, so you have to
 * keep an eye on it. Relight it with flint and steel.
 */
public class WardingCandleBlock extends Block {
    public static final BooleanProperty LIT = BooleanProperty.of("lit");

    private static final VoxelShape SHAPE = Block.createCuboidShape(6.0, 0.0, 6.0, 10.0, 7.0, 10.0);

    public WardingCandleBlock(Settings settings) {
        super(settings);
        this.setDefaultState(this.getDefaultState().with(LIT, true));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }

    @Override
    protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPE;
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (!state.get(LIT)
                && (player.getStackInHand(Hand.MAIN_HAND).isOf(Items.FLINT_AND_STEEL)
                || player.getStackInHand(Hand.MAIN_HAND).isOf(Items.FIRE_CHARGE))) {
            if (!world.isClient()) {
                world.setBlockState(pos, state.with(LIT, true), Block.NOTIFY_ALL);
                world.playSound(null, pos, ModSounds.CANDLE_SNuff, SoundCategory.BLOCKS, 0.8f, 0.55f);
            }
            return ActionResult.SUCCESS;
        }
        return ActionResult.PASS;
    }

    @Override
    protected void randomTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        if (!state.get(LIT)) {
            return;
        }
        if (random.nextInt(110) == 0) {
            world.setBlockState(pos, state.with(LIT, false), Block.NOTIFY_ALL);
            world.playSound(null, pos, ModSounds.CANDLE_SNuff, SoundCategory.BLOCKS, 0.7f, 1.35f);
        }
    }

    @Override
    public void randomDisplayTick(BlockState state, World world, BlockPos pos, Random random) {
        if (!state.get(LIT)) {
            return;
        }
        double x = pos.getX() + 0.5 + (random.nextDouble() - 0.5) * 0.25;
        double y = pos.getY() + 0.55;
        double z = pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * 0.25;
        world.addParticle(ParticleTypes.SMALL_FLAME, x, y, z, 0.0, 0.012, 0.0);
        if (random.nextInt(4) == 0) {
            world.addParticle(ParticleTypes.SOUL, x, y + 0.1, z, 0.0, 0.008, 0.0);
        }
        if (random.nextInt(6) == 0) {
            world.addParticle(ParticleTypes.SMOKE, x, y + 0.35, z, 0.0, 0.01, 0.0);
        }
    }
}
