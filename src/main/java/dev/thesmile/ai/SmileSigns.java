package dev.thesmile.ai;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SnowBlock;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Writing that was not there before.
 * <p>
 * Signs are only ever placed over solid floor, in empty air or where there was
 * nothing but a tuft of grass or a thin layer of snow, facing where the player
 * will come from. Every one of them is recorded in {@link SmileTraces} and
 * removed again after a while, and whatever was there comes back. What they
 * say is chosen by {@link SmileWriting}.
 */
public final class SmileSigns {
    /** Who wrote it. Black Smile: red, glowing capitals on dark wood. White Smile: small letters on birch. */
    public enum Voice {
        BLACK,
        WHITE
    }

    private static final long SIGN_LIFETIME = 24000L;
    private static String diagnostics = "";

    private SmileSigns() {
    }

    /** Why the last placement attempt failed, for tests. */
    public static String diagnostics() {
        return diagnostics;
    }

    /** Can a free-standing sign go exactly here (and be taken away again later)? */
    public static boolean fits(ServerWorld world, BlockPos sign) {
        BlockPos floor = sign.down();
        return world.isChunkLoaded(sign.getX() >> 4, sign.getZ() >> 4)
                && world.getBlockState(floor).isSolidBlock(world, floor)
                && clear(world.getBlockState(sign))
                && world.getBlockState(sign.up()).isAir()
                && world.getFluidState(sign).isEmpty()
                && SmileTraces.hasRoom(world) && !SmileTraces.isTraced(world, sign);
    }

    /** Empty, or only grass or a thin layer of snow, which is put back when the sign goes. */
    private static boolean clear(BlockState state) {
        return state.isAir() || state.isOf(Blocks.SHORT_GRASS) || state.isOf(Blocks.FERN)
                || state.isOf(Blocks.SNOW) && state.get(SnowBlock.LAYERS) <= 2;
    }

    /** Places one of Black Smile's signs facing a point. It is removed again after a day. */
    public static boolean place(ServerWorld world, BlockPos sign, Vec3d facing, String message) {
        return place(world, sign, facing, Voice.BLACK, message);
    }

    /** Places a sign facing a point, in one of their hands. It is removed again after a day. */
    public static boolean place(ServerWorld world, BlockPos sign, Vec3d facing, Voice voice, String message) {
        return place(world, sign, facing, voice, message, SIGN_LIFETIME, false);
    }

    /**
     * Places a sign facing a point, removed again after {@code lifetime} ticks.
     * Glowing text can be read in the dark.
     */
    public static boolean place(ServerWorld world, BlockPos sign, Vec3d facing, Voice voice, String message,
                                long lifetime, boolean glowing) {
        if (!fits(world, sign)) {
            return false;
        }
        BlockState before = world.getBlockState(sign);
        BlockState state = (voice == Voice.BLACK ? Blocks.DARK_OAK_SIGN : Blocks.BIRCH_SIGN).getDefaultState()
                .with(Properties.ROTATION, rotationToward(sign, facing));
        world.setBlockState(sign, state, Block.NOTIFY_ALL);
        if (!write(world, sign, voice, message, glowing) || !SmileTraces.noteSign(world, sign, before, lifetime)) {
            world.removeBlockEntity(sign);
            world.setBlockState(sign, before, Block.NOTIFY_ALL);
            return false;
        }
        // No sound: you only find it.
        diagnostics = "placed at " + sign.toShortString();
        return true;
    }

    /** A sign near the player that they cannot currently see, facing them. */
    @Nullable
    public static BlockPos placeHidden(ServerWorld world, ServerPlayerEntity player, Random random,
                                       int radius, String message) {
        return placeHidden(world, player, random, radius, Voice.BLACK, message);
    }

    @Nullable
    public static BlockPos placeHidden(ServerWorld world, ServerPlayerEntity player, Random random,
                                       int radius, Voice voice, String message) {
        for (int attempt = 0; attempt < 300; attempt++) {
            int x = player.getBlockX() + random.nextInt(radius * 2 + 1) - radius;
            int y = player.getBlockY() + random.nextInt(9) - 4;
            int z = player.getBlockZ() + random.nextInt(radius * 2 + 1) - radius;
            BlockPos sign = new BlockPos(x, y, z);
            if (sign.getSquaredDistance(player.getBlockPos()) < 9 || !fits(world, sign)) {
                continue;
            }
            // Behind something first; failing that (open ground), behind the player.
            boolean hidden = !SmileSenses.clearLine(world, player.getEyePos(), Vec3d.ofCenter(sign), null);
            if (!hidden && (attempt < 200 || SmileSenses.inViewCone(player, Vec3d.ofCenter(sign), -0.2))) {
                continue;
            }
            if (place(world, sign, player.getPos(), voice, message)) {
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
        return placeAtPlace(world, place, facing, random, Voice.BLACK, message);
    }

    @Nullable
    public static BlockPos placeAtPlace(ServerWorld world, BlockPos place, Vec3d facing, Random random,
                                        Voice voice, String message) {
        for (int attempt = 0; attempt < 120; attempt++) {
            BlockPos sign = place.add(random.nextInt(7) - 3, random.nextInt(5) - 2, random.nextInt(7) - 3);
            if (place(world, sign, facing, voice, message)) {
                return sign;
            }
        }
        diagnostics = "no empty floor at " + place.toShortString();
        return null;
    }

    /** A sign with a chosen line exactly at a position, used by the tests. */
    public static boolean placeAt(ServerWorld world, BlockPos pos, String message) {
        return place(world, pos, Vec3d.ofCenter(pos.south(4)), message);
    }

    private static boolean write(ServerWorld world, BlockPos pos, Voice voice, String message, boolean glowing) {
        if (!(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return false;
        }
        List<String> lines = wrap(voice == Voice.BLACK ? message.toUpperCase(java.util.Locale.ROOT)
                : message.toLowerCase(java.util.Locale.ROOT));
        // Short messages sit in the middle of the sign, as if written in one stroke.
        int first = lines.size() >= 3 ? 0 : 1;
        SignText text = sign.getFrontText();
        for (int i = 0; i < lines.size() && first + i < 4; i++) {
            text = text.withMessage(first + i, Text.literal(lines.get(i)));
        }
        if (voice == Voice.BLACK) {
            text = text.withColor(DyeColor.RED).withGlowing(true);
        } else {
            // Glowing black is drawn with a pale outline: readable by day and at night.
            text = text.withColor(glowing ? DyeColor.BLACK : DyeColor.GRAY).withGlowing(glowing);
        }
        boolean written = sign.setText(text, true);
        sign.setWaxed(true);
        sign.markDirty();
        return written;
    }

    /**
     * Is the sign here one of theirs? Their signs are always waxed, so if the player
     * took one down and put up their own in the same place, that one is left alone.
     */
    public static boolean theirs(ServerWorld world, BlockPos pos) {
        return SmileTraces.isTraced(world, pos)
                && world.getBlockEntity(pos) instanceof SignBlockEntity sign && sign.isWaxed();
    }

    /**
     * Writes new words on a sign one of them put up (and only on one of theirs:
     * a sign that is not in {@link SmileTraces} is never touched).
     */
    public static boolean rewrite(ServerWorld world, BlockPos pos, Voice voice, String message, boolean glowing) {
        if (!theirs(world, pos) || !(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return false;
        }
        sign.setText(new SignText(), true);
        return write(world, pos, voice, message, glowing);
    }

    /**
     * Breaks a message into sign lines of at most 15 characters, on spaces. A
     * {@code |} forces a new line.
     */
    public static List<String> wrap(String message) {
        List<String> lines = new java.util.ArrayList<>();
        if (message.contains("|")) {
            for (String part : message.split("\\|")) {
                if (!part.isBlank()) {
                    lines.addAll(wrap(part));
                }
            }
            return lines.size() > 4 ? lines.subList(0, 4) : lines;
        }
        StringBuilder line = new StringBuilder();
        for (String word : message.trim().split("\\s+")) {
            if (word.length() > 15) {
                word = word.substring(0, 15);
            }
            if (line.length() > 0 && line.length() + 1 + word.length() > 15) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append(word);
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines.size() > 4 ? lines.subList(0, 4) : lines;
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

    /** The text currently written on a sign, for the tests. */
    @Nullable
    public static String read(ServerWorld world, BlockPos pos) {
        if (!(world.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            String line = sign.getFrontText().getMessage(i, false).getString();
            if (!line.isEmpty()) {
                if (text.length() > 0) {
                    text.append(' ');
                }
                text.append(line);
            }
        }
        return text.toString();
    }
}
