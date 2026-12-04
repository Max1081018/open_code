package dev.thesmile.ai;

import dev.thesmile.SmileConfig;
import dev.thesmile.registry.ModSounds;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Writing that was not there before.
 * <p>
 * Signs are only ever placed on empty air over solid floor, facing where the
 * player will come from, and every one of them is recorded in
 * {@link SmileTraces} and removed again after a while. White Smile's signs are
 * long and friendly; Black Smile's have one or two words.
 */
public final class SmileSigns {
    /** Left by White Smile, or by nobody. Sorted from gentle to wrong. */
    public static final List<String> WHITE_LINES = List.of(
            "I WAS HERE.",
            "YOU LEFT.",
            "I WAITED.",
            "WELCOME BACK.",
            "I KNOW THIS PLACE NOW.",
            "IT IS NICE HERE.",
            "YOU MISSED ME.",
            "I CAN FIND IT AGAIN.",
            "STILL HERE.",
            "WHY DID YOU HIDE.");

    /** Black Smile only has a few words. */
    public static final List<String> BLACK_LINES = List.of(
            "NO.", "NOT HIM.", "HE LIES.", "STOP.", "BEHIND YOU.", "NOT SAFE.", "RUN.", "YOU HELPED HIM.");

    private static final long SIGN_LIFETIME = 24000L;
    private static String diagnostics = "";

    private SmileSigns() {
    }

    /** Why the last placement attempt failed, for tests. */
    public static String diagnostics() {
        return diagnostics;
    }

    /** Can a free-standing sign go exactly here? */
    public static boolean fits(ServerWorld world, BlockPos sign) {
        BlockPos floor = sign.down();
        return world.isChunkLoaded(sign.getX() >> 4, sign.getZ() >> 4)
                && world.getBlockState(floor).isSolidBlock(world, floor)
                && world.getBlockState(sign).isAir()
                && world.getBlockState(sign.up()).isAir()
                && world.getFluidState(sign).isEmpty();
    }

    /** Places a sign facing a point. It is removed again after a day. */
    public static boolean place(ServerWorld world, BlockPos sign, Vec3d facing, String message) {
        if (!fits(world, sign)) {
            return false;
        }
        BlockState before = world.getBlockState(sign);
        BlockState state = Blocks.DARK_OAK_SIGN.getDefaultState()
                .with(Properties.ROTATION, rotationToward(sign, facing));
        world.setBlockState(sign, state, Block.NOTIFY_ALL);
        if (!write(world, sign, message)) {
            world.setBlockState(sign, before, Block.NOTIFY_ALL);
            return false;
        }
        SmileTraces.noteSign(world, sign, before, SIGN_LIFETIME);
        world.playSound(null, sign.getX() + 0.5, sign.getY() + 0.5, sign.getZ() + 0.5,
                ModSounds.SIGN_APPEAR, SoundCategory.BLOCKS, 0.35f * SmileConfig.INSTANCE.volume, 0.9f);
        diagnostics = "placed at " + sign.toShortString();
        return true;
    }

    /** A sign near the player that they cannot currently see, facing them. */
    @Nullable
    public static BlockPos placeHidden(ServerWorld world, ServerPlayerEntity player, Random random,
                                       int radius, String message) {
        for (int attempt = 0; attempt < 300; attempt++) {
            int x = player.getBlockX() + random.nextInt(radius * 2 + 1) - radius;
            int y = player.getBlockY() + random.nextInt(9) - 4;
            int z = player.getBlockZ() + random.nextInt(radius * 2 + 1) - radius;
            BlockPos sign = new BlockPos(x, y, z);
            if (sign.getSquaredDistance(player.getBlockPos()) < 9 || !fits(world, sign)) {
                continue;
            }
            if (SmileSenses.clearLine(world, player.getEyePos(), Vec3d.ofCenter(sign), null)) {
                continue;
            }
            if (place(world, sign, player.getPos(), message)) {
                return sign;
            }
        }
        diagnostics = "no hidden, empty floor within " + radius + " blocks";
        return null;
    }

    /** A sign at a place the player knows, for them to find when they come back. */
    @Nullable
    public static BlockPos placeAtPlace(ServerWorld world, BlockPos place, Vec3d facing, Random random,
                                        String message) {
        for (int attempt = 0; attempt < 120; attempt++) {
            BlockPos sign = place.add(random.nextInt(7) - 3, random.nextInt(5) - 2, random.nextInt(7) - 3);
            if (place(world, sign, facing, message)) {
                return sign;
            }
        }
        diagnostics = "no empty floor at " + place.toShortString();
        return null;
    }

    /** A sign with a chosen line exactly at a position, used by commands and tests. */
    public static boolean placeAt(ServerWorld world, BlockPos pos, String message) {
        return place(world, pos, Vec3d.ofCenter(pos.south(4)), message);
    }

    private static boolean write(ServerWorld world, BlockPos pos, String message) {
        if (!(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return false;
        }
        SignText text = sign.getFrontText().withMessage(1, Text.literal(message));
        boolean written = sign.setText(text, true);
        sign.setWaxed(true);
        sign.markDirty();
        return written;
    }

    private static int rotationToward(BlockPos sign, Vec3d target) {
        double dx = target.x - (sign.getX() + 0.5);
        double dz = target.z - (sign.getZ() + 0.5);
        // The yaw of someone standing at the target and looking at the sign;
        // vanilla turns that half way round to get the rotation of a sign
        // whose text faces them.
        float lookYaw = (float) (MathHelper.atan2(-dz, -dx) * 180.0 / Math.PI) - 90.0f;
        return MathHelper.floor((lookYaw + 180.0f) * 16.0f / 360.0f + 0.5f) & 15;
    }

    /** The text currently written on a sign, for tests and commands. */
    @Nullable
    public static String read(ServerWorld world, BlockPos pos) {
        if (!(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return null;
        }
        return sign.getFrontText().getMessage(1, false).getString();
    }
}
