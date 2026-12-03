package dev.thesmile.block;

import dev.thesmile.story.SmileRitualManager;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * The altar.
 * <p>
 * It does nothing at all unless the story is at the right point and the player is
 * carrying exactly the materials the book asked for, and then it consumes them,
 * plays the summoning and hands the moment over to {@link SmileRitualManager}.
 */
public class RitualAltarBlock extends Block {
    public RitualAltarBlock(Settings settings) {
        super(settings);
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos,
                                 PlayerEntity player, BlockHitResult hit) {
        if (world.isClient) {
            return ActionResult.SUCCESS;
        }
        if (player instanceof ServerPlayerEntity serverPlayer && world instanceof ServerWorld serverWorld) {
            return SmileRitualManager.useAltar(serverWorld, serverPlayer, pos)
                    ? ActionResult.SUCCESS
                    : ActionResult.CONSUME;
        }
        return ActionResult.PASS;
    }
}
