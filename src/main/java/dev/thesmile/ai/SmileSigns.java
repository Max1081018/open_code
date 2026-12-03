package dev.thesmile.ai;

import dev.thesmile.registry.ModSounds;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SignBlock;
import net.minecraft.block.entity.BlockEntity;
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
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Signs.
 * <p>
 * Not a hint system and not a quest marker. Somebody who lives underground
 * leaves writing underground, rarely, where a person walking through a cave would
 * genuinely walk past it - and never twice in the same tunnel, because the point
 * is that this tunnel is one that has already been noticed.
 */
public final class SmileSigns {
    private static final List<String> MESSAGES = List.of(
            "YOU ARE NOT ALONE.",
            "I SAW YOU.",
            "KEEP DIGGING.",
            "TURN AROUND.",
            "IT IS DARK DOWN HERE.",
            "YOU MISSED ME.",
            "I KNOW WHERE YOU ARE.",
            "STOP LOOKING.",
            "DON'T GO DEEPER.",
            "I WAS HERE FIRST.",
            "STILL HERE.",
            "DON'T TURN AROUND.",
            "YOU HEARD THAT TOO.",
            "WELCOME BACK."
    );

    private SmileSigns() {
    }

    /**
     * Leaves something to read in a cave near the player, facing them, in a place
     * that is not visible from where they are standing.
     */
    @Nullable
    private static String diagnostics = "";

    /** Why the last placement attempt failed, for the headless test only. */
    public static String diagnostics() {
        return diagnostics;
    }

    public static BlockPos placeNear(ServerWorld world, ServerPlayerEntity player, Random random) {
        if (!SmileSenses.isUnderground(world, player.getBlockPos())) {
            diagnostics = "not underground";
            return null;
        }
        // A cave is mostly stone, so a shell around the player is mostly stone too:
        // sample a box around them and keep the first pocket that is a real place to
        // stand, instead of hoping a random angle lands inside an air pocket.
        for (int attempt = 0; attempt < 400; attempt++) {
            int radius = attempt < 300 ? 18 : 26;
            int x = player.getBlockX() + random.nextInt(radius * 2 + 1) - radius;
            int y = player.getBlockY() + random.nextInt(13) - 6;
            int z = player.getBlockZ() + random.nextInt(radius * 2 + 1) - radius;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            BlockPos sign = new BlockPos(x, y, z);
            BlockPos floor = sign.down();
            if (!world.getBlockState(floor).isSolidBlock(world, floor)) {
                continue;
            }
            if (!world.getBlockState(sign).isAir() || !world.getBlockState(sign.up()).isAir()) {
                continue;
            }
            if (!world.getFluidState(sign).isEmpty()) {
                continue;
            }
            if (SmileSenses.clearLine(world, player.getEyePos(), Vec3d.ofCenter(sign), null)) {
                continue;
            }
            if (!SmileSenses.isUnderground(world, sign)) {
                continue;
            }

            diagnostics = "placed at " + sign.toShortString();
            BlockState state = Blocks.OAK_SIGN.getDefaultState()
                    .with(Properties.ROTATION, rotationFacing(player, sign, world));
            world.setBlockState(sign, state, Block.NOTIFY_ALL);
            write(world, sign, MESSAGES.get(random.nextInt(MESSAGES.size())));

            world.playSound(null, sign.getX() + 0.5, sign.getY() + 0.5, sign.getZ() + 0.5,
                    ModSounds.STEP, SoundCategory.BLOCKS, 0.22f, 0.7f);
            return sign;
        }
        diagnostics = "no standable, hidden pocket within 18 blocks";
        return null;
    }

    /** A sign in a cave with a chosen line, used by commands and tests. */
    public static boolean placeAt(ServerWorld world, BlockPos pos, String message) {
        if (!world.getBlockState(pos).isAir() && world.getBlockState(pos).getBlock() != Blocks.OAK_SIGN) {
            return false;
        }
        BlockState state = Blocks.OAK_SIGN.getDefaultState()
                .with(Properties.ROTATION, 0);
        world.setBlockState(pos, state, Block.NOTIFY_ALL);
        return write(world, pos, message);
    }

    private static final List<String> WARNINGS = List.of(
            "NO.",
            "NOT HIM.",
            "STOP.",
            "WRONG.",
            "HE LIES.",
            "DON'T.",
            "BEHIND YOU.",
            "TOO LATE.",
            "RUN.",
            "DON'T TRUST IT.",
            "IT IS NOT WHAT IT SAYS."
    );

    /**
     * A warning from Black Smile, left within a few blocks of the player in a
     * place they do not already have in sight. It only ever has a few words.
     */
    @Nullable
    public static BlockPos placeWarning(ServerWorld world, ServerPlayerEntity player, Random random) {
        for (int attempt = 0; attempt < 200; attempt++) {
            int radius = 5 + random.nextInt(7);
            int x = player.getBlockX() + random.nextInt(radius * 2 + 1) - radius;
            int y = player.getBlockY() + random.nextInt(5) - 1;
            int z = player.getBlockZ() + random.nextInt(radius * 2 + 1) - radius;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            BlockPos sign = new BlockPos(x, y, z);
            BlockPos floor = sign.down();
            if (!world.getBlockState(floor).isSolidBlock(world, floor)) {
                continue;
            }
            if (!world.getBlockState(sign).isAir() || !world.getBlockState(sign.up()).isAir()) {
                continue;
            }
            if (!world.getFluidState(sign).isEmpty()) {
                continue;
            }
            if (SmileSenses.clearLine(world, player.getEyePos(), Vec3d.ofCenter(sign), null)) {
                continue;
            }
            world.setBlockState(sign, Blocks.OAK_SIGN.getDefaultState()
                    .with(Properties.ROTATION, rotationFacing(player, sign, world)), Block.NOTIFY_ALL);
            write(world, sign, WARNINGS.get(random.nextInt(WARNINGS.size())));
            world.playSound(null, sign.getX() + 0.5, sign.getY() + 0.5, sign.getZ() + 0.5,
                    ModSounds.BLACK_WARN, SoundCategory.BLOCKS, 0.45f, 0.8f);
            return sign;
        }
        diagnostics = "no standable, hidden pocket within 18 blocks";
        return null;
    }

    private static boolean write(ServerWorld world, BlockPos pos, String message) {
        BlockEntity blockEntity = world.getBlockEntity(pos);
        if (!(blockEntity instanceof SignBlockEntity sign)) {
            return false;
        }
        Text line = Text.literal(message);
        SignText text = sign.getFrontText().withMessage(1, line);
        boolean written = sign.setText(text, true);
        sign.markDirty();
        return written;
    }

    private static int rotationFacing(ServerPlayerEntity player, BlockPos sign, ServerWorld world) {
        Vec3d look = player.getRotationVec(1.0f);
        double angle = Math.atan2(look.z, look.x);
        return (MathHelper.floor((angle * 180.0 / Math.PI) / 22.5) + 4) & 15;
    }

    /** The text currently written on a sign, for tests and commands. */
    @Nullable
    public static String read(ServerWorld world, BlockPos pos) {
        if (!(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return null;
        }
        return sign.getFrontText().getMessage(1, false).getString();
    }

    /** A place a cave-dweller would find looking out of a wall. */
    @Nullable
    public static BlockPos findCaveWindow(ServerWorld world, ServerPlayerEntity player, Random random) {
        for (int attempt = 0; attempt < 24; attempt++) {
            int x = MathHelper.floor(player.getX()) + random.nextInt(24) - 12;
            int z = MathHelper.floor(player.getZ()) + random.nextInt(24) - 12;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            for (int dy = -20; dy <= 20; dy++) {
                BlockPos pos = new BlockPos(x, y + dy, z);
                if (!SmileSenses.isUnderground(world, pos)) {
                    continue;
                }
                if (!world.getBlockState(pos).isAir()) {
                    continue;
                }
                BlockPos floor = pos.down();
                if (!world.getBlockState(floor).isSolidBlock(world, floor)) {
                    continue;
                }
                if (world.getLightLevel(LightType.SKY, pos) > 0) {
                    continue;
                }
                return pos;
            }
        }
        diagnostics = "no standable, hidden pocket within 18 blocks";
        return null;
    }
}
