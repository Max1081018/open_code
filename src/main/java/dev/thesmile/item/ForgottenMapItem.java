package dev.thesmile.item;

import dev.thesmile.ai.SmileDirector;
import dev.thesmile.story.SmileStory;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.FilledMapItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.map.MapDecorationTypes;
import net.minecraft.item.map.MapState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * The map buried under the bell.
 * <p>
 * It is found folded. Unfolding it (using it) turns it into a real map of the
 * world: an ordinary filled map, drawn the way an explorer map is drawn, with a
 * red cross on the room it leads to. The room is real; it is built when the
 * bell chapter begins, so the cross always marks something that is there.
 */
public class ForgottenMapItem extends Item {
    private static final String TAG = "thesmile_forgotten_map";

    public ForgottenMapItem(Settings settings) {
        super(settings);
    }

    /** Is this the unfolded forgotten map (a vanilla filled map carrying our mark)? */
    public static boolean isUnfolded(ItemStack stack) {
        NbtComponent data = stack.get(DataComponentTypes.CUSTOM_DATA);
        return data != null && data.copyNbt().getBoolean(TAG);
    }

    /** Draws the real map for this player's story, or returns empty if there is nowhere to point. */
    public static ItemStack unfold(ServerWorld world, SmileStory story) {
        if (!story.hasCaveTarget()) {
            return ItemStack.EMPTY;
        }
        BlockPos cave = new BlockPos(story.caveX, story.caveY, story.caveZ);
        // Centred between the bell and the cave, so both are on the paper.
        int centerX = (story.caveX + story.bellX) / 2;
        int centerZ = (story.caveZ + story.bellZ) / 2;
        if (story.bellX == 0 && story.bellZ == 0) {
            centerX = story.caveX;
            centerZ = story.caveZ;
        }
        ItemStack map = FilledMapItem.createMap(world, centerX, centerZ, (byte) 2, true, true);
        FilledMapItem.fillExplorationMap(world, map);
        MapState.addDecorationsNbt(map, cave, "+", MapDecorationTypes.RED_X);
        map.set(DataComponentTypes.CUSTOM_NAME, Text.literal("The Forgotten Map").formatted(Formatting.GRAY));
        NbtCompound tag = new NbtCompound();
        tag.putBoolean(TAG, true);
        map.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(tag));
        return map;
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        if (world instanceof ServerWorld serverWorld && user instanceof ServerPlayerEntity player) {
            ItemStack map = unfold(serverWorld, SmileDirector.story(player));
            if (map.isEmpty()) {
                player.sendMessage(Text.literal("The paper is blank. Whatever was drawn on it has not happened yet.")
                        .formatted(Formatting.DARK_GRAY, Formatting.ITALIC), true);
                return TypedActionResult.fail(stack);
            }
            world.playSound(null, player.getBlockPos(), SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT,
                    SoundCategory.PLAYERS, 0.8f, 0.8f);
            player.sendMessage(Text.literal("You unfold it. The ink is still wet.")
                    .formatted(Formatting.DARK_GRAY, Formatting.ITALIC), true);
            return TypedActionResult.success(map, false);
        }
        return TypedActionResult.success(stack, world.isClient());
    }
}
