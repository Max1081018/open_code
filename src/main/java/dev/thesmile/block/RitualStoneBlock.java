package dev.thesmile.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;
import org.joml.Vector3f;

/** A ritual stone. The red in its cracks is warm, and now and then an ember lifts off it. */
public class RitualStoneBlock extends Block {
    private static final DustParticleEffect EMBER = new DustParticleEffect(new Vector3f(0.9f, 0.06f, 0.03f), 0.6f);

    public RitualStoneBlock(Settings settings) {
        super(settings);
    }

    @Override
    public void randomDisplayTick(BlockState state, World world, BlockPos pos, Random random) {
        if (random.nextInt(4) == 0) {
            world.addParticle(EMBER, pos.getX() + random.nextDouble(), pos.getY() + 1.02,
                    pos.getZ() + random.nextDouble(), 0.0, 0.03, 0.0);
        }
    }
}
