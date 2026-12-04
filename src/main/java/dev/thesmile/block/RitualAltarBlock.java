package dev.thesmile.block;

import dev.thesmile.story.SmileRitualManager;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.random.Random;
import org.joml.Vector3f;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.jetbrains.annotations.Nullable;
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

    /** Put down by hand, it shows where its four stones go, as the book does. */
    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (world instanceof ServerWorld serverWorld && placer instanceof ServerPlayerEntity player
                && SmileRitualManager.circle(serverWorld, pos) < 4) {
            SmileRitualManager.showSpots(serverWorld, pos);
            player.sendMessage(Text.literal("Four ritual stones go where the marks are.")
                    .formatted(Formatting.DARK_GRAY, Formatting.ITALIC), true);
        }
    }

    private static final DustParticleEffect BLOOD = new DustParticleEffect(new Vector3f(0.5f, 0.0f, 0.02f), 0.8f);

    /** It weeps: now and then a bead of blood runs off an edge and falls. */
    @Override
    public void randomDisplayTick(BlockState state, World world, BlockPos pos, Random random) {
        if (random.nextInt(3) == 0) {
            double x = pos.getX() + (random.nextBoolean() ? -0.02 : 1.02);
            double z = pos.getZ() + random.nextDouble();
            if (random.nextBoolean()) {
                double swap = x - pos.getX() + pos.getZ();
                x = pos.getX() + (z - pos.getZ());
                z = swap;
            }
            world.addParticle(BLOOD, x, pos.getY() + 0.9 - random.nextDouble() * 0.6, z, 0.0, -0.02, 0.0);
        }
        if (random.nextInt(6) == 0) {
            world.addParticle(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 1.05, pos.getZ() + 0.5, 0.0, 0.015, 0.0);
        }
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos,
                                 PlayerEntity player, BlockHitResult hit) {
        if (world.isClient) {
            return ActionResult.SUCCESS;
        }
        if (player instanceof ServerPlayerEntity serverPlayer && world instanceof ServerWorld serverWorld) {
            SmileRitualManager.useAltar(serverWorld, serverPlayer, pos);
            return ActionResult.SUCCESS;
        }
        return ActionResult.PASS;
    }
}
