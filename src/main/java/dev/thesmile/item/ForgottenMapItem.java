package dev.thesmile.item;

import dev.thesmile.ai.SmileDirector;
import dev.thesmile.story.SmileStory;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

/**
 * The Forgotten Map.
 * <p>
 * Not a decoration. The destination was chosen and actually built when the map
 * was found under the bell; using the map tells the player which way it is and
 * how far, and the story only advances when they actually arrive there.
 */
public class ForgottenMapItem extends Item {
    public ForgottenMapItem(Settings settings) {
        super(settings);
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        if (!world.isClient && user instanceof ServerPlayerEntity player) {
            SmileStory story = SmileDirector.story(player);
            if (!story.hasCaveTarget()) {
                player.sendMessage(Text.literal(
                                "The paper is blank. Whatever was on it is still buried under the bell.")
                        .formatted(Formatting.DARK_GRAY), false);
            } else {
                int dx = story.caveX - player.getBlockX();
                int dz = story.caveZ - player.getBlockZ();
                String direction;
                if (Math.abs(dx) > Math.abs(dz)) {
                    direction = dx > 0 ? "east" : "west";
                } else {
                    direction = dz > 0 ? "south" : "north";
                }
                int distance = (int) Math.round(Math.sqrt((double) dx * dx + (double) dz * dz));
                int depth = player.getBlockY() - story.caveY;

                player.sendMessage(Text.literal(
                                "The map points " + direction + ", " + distance
                                        + " blocks away, and " + Math.max(0, depth) + " blocks down.")
                        .formatted(Formatting.DARK_GRAY), false);
                player.sendMessage(Text.literal(
                                "The ink is still wet. That should not be possible.")
                        .formatted(Formatting.DARK_GRAY), false);
            }
        }
        return TypedActionResult.success(stack);
    }
}
