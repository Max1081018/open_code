package dev.thesmile.story;

import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileSenses;
import dev.thesmile.item.ModItems;
import dev.thesmile.item.RitualBookItem;
import dev.thesmile.net.OpenBookBridge;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.SkeletonEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.village.VillagerProfession;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The quests.
 * <p>
 * There is no quest book with checkboxes: the objectives are real quantities in
 * the player's inventory, real villagers, a real chest under a real bell, and a
 * real place in the world. This class only ever reads the truth and advances
 * the story when it is actually true, which is also what lets a dropped item or
 * a missed chest be recovered instead of soft-locking the story.
 */
public final class SmileQuests {
    /** The first ritual. */
    public static final Map<Item, Integer> FIRST_RITUAL = new LinkedHashMap<>();
    /** The second ritual asks for less, because much of it is already in the cave. */
    public static final Map<Item, Integer> SECOND_RITUAL = new LinkedHashMap<>();

    static {
        FIRST_RITUAL.put(ModItems.SEALED_ASH, 2);
        FIRST_RITUAL.put(ModItems.FORGOTTEN_BONE, 2);
        FIRST_RITUAL.put(ModItems.PALE_FRAGMENT, 2);
        FIRST_RITUAL.put(ModItems.BOUND_ESSENCE, 1);
        FIRST_RITUAL.put(ModItems.RITUAL_THREAD, 1);
        FIRST_RITUAL.put(ModItems.HOLLOW_RELIC, 1);

        SECOND_RITUAL.put(ModItems.SEALED_ASH, 1);
        SECOND_RITUAL.put(ModItems.BOUND_ESSENCE, 2);
        SECOND_RITUAL.put(ModItems.RITUAL_THREAD, 2);
        SECOND_RITUAL.put(ModItems.VILLAGER_BLOOD, 1);
    }

    private SmileQuests() {
    }

    // --------------------------------------------------------------- progress

    /** Runs about once a second for one player, and only ever reads the truth. */
    public static void tick(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        Chapter chapter = Chapter.byId((byte) story.chapter);

        if (!story.bookFound && count(player, ModItems.FORGOTTEN_RITUAL) > 0) {
            story.bookFound = true;
            SmileChapterManager.advance(world, player, Chapter.RITUAL);
            openBook(player);
        } else if (story.bookFound && !story.bookOpened
                && count(player, ModItems.FORGOTTEN_RITUAL) > 0) {
            openBook(player);
        }

        if (chapter == Chapter.RITUAL) {
            if (!story.ruinBuilt && SmileSenses.isUnderground(world, player.getBlockPos())
                    && world.getRandom().nextInt(900) == 0) {
                story.ruinBuilt = SmileStructures.abandonedRitualSite(world, player);
            }
            if (has(player, FIRST_RITUAL) && !story.saidBefore("ritual_ready")) {
                story.markSaid("ritual_ready");
                SmileDialogueManager.narrate(world, player,
                        "The book is not lying. You have what it asks for. Build an altar somewhere it cannot see you.",
                        20);
            }
        }

        if (chapter == Chapter.WHITE_HELP && story.whiteHelps >= 3 && !story.whiteHelped) {
            story.whiteHelped = true;
            SmileChapterManager.advance(world, player, Chapter.VILLAGE);
        }

        if (chapter == Chapter.VILLAGE && story.villageParts >= 2 && !story.villageDone) {
            story.villageDone = true;
            story.bellBuilt = SmileStructures.bellChamber(world, player);
            SmileChapterManager.advance(world, player, Chapter.BELL);
        }

        if (chapter == Chapter.BELL && !story.mapFound
                && count(player, ModItems.FORGOTTEN_MAP) > 0) {
            story.mapFound = true;
            story.bellFound = true;
            story.caveBuilt = SmileStructures.ritualCave(world, player);
            SmileChapterManager.advance(world, player, Chapter.CAVE);
        }

        if (chapter == Chapter.CAVE && story.hasCaveTarget() && !story.caveFound) {
            double dx = story.caveX - player.getX();
            double dy = story.caveY - player.getY();
            double dz = story.caveZ - player.getZ();
            if (dx * dx + dy * dy + dz * dz < 18.0 * 18.0) {
                story.caveFound = true;
                SmileDialogueManager.narrate(world, player,
                        "The room the map drew is real. Somebody built it a long time ago and never came back.",
                        10);
                world.playSound(null, player.getX(), player.getY(), player.getZ(),
                        dev.thesmile.registry.ModSounds.RITUAL_HUM,
                        net.minecraft.sound.SoundCategory.AMBIENT, 0.7f, 0.7f);
            }
        }
    }

    // -------------------------------------------------------------- the book

    /** Opens the book the player is holding, with pages for the current story. */
    public static void openBook(PlayerEntity user, Hand hand) {
        if (!(user instanceof ServerPlayerEntity player)) {
            return;
        }
        ItemStack stack = player.getStackInHand(hand);
        if (!(stack.getItem() instanceof RitualBookItem book)) {
            return;
        }
        SmileStory story = SmileDirector.story(player);
        ItemStack current = book.stackFor(story);
        if (current.get(net.minecraft.component.DataComponentTypes.WRITTEN_BOOK_CONTENT) != null) {
            stack.set(net.minecraft.component.DataComponentTypes.WRITTEN_BOOK_CONTENT,
                    current.get(net.minecraft.component.DataComponentTypes.WRITTEN_BOOK_CONTENT));
        }
        OpenBookBridge.open(player, hand);
    }

    /** Opens the book wherever it is in the inventory, moving it to a hand. */
    public static boolean openBook(ServerPlayerEntity player) {
        PlayerInventory inventory = player.getInventory();
        int slot = -1;
        for (int i = 0; i < inventory.size(); i++) {
            if (inventory.getStack(i).getItem() == ModItems.FORGOTTEN_RITUAL) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            return false;
        }
        SmileStory story = SmileDirector.story(player);
        ItemStack current = ((RitualBookItem) ModItems.FORGOTTEN_RITUAL).stackFor(story);
        if (slot < 9) {
            inventory.setStack(slot, current);
            inventory.selectedSlot = slot;
        } else {
            inventory.setStack(slot, ItemStack.EMPTY);
            player.setStackInHand(Hand.MAIN_HAND, current);
        }
        OpenBookBridge.open(player, Hand.MAIN_HAND);
        story.bookOpened = true;
        return true;
    }

    // --------------------------------------------------------- keeping it safe

    /**
     * The book is never lost.
     * <p>
     * It is taken out of the pile where the player died and put back into the
     * inventory, so dying costs the player anything except the book. If a copy is
     * already on the ground next to them it is picked up instead of a new one
     * being made, so exactly one book exists and a death never makes a second.
     */
    public static void recoverBook(ServerWorld world, ServerPlayerEntity player,
                                   @Nullable BlockPos deathPos) {
        if (deathPos != null) {
            Box pile = new Box(deathPos).expand(6.0);
            for (ItemEntity dropped : world.getEntitiesByClass(ItemEntity.class, pile,
                    entity -> entity.getStack().getItem() == ModItems.FORGOTTEN_RITUAL)) {
                dropped.discard();
            }
        }
        Box near = player.getBoundingBox().expand(10.0);
        for (ItemEntity dropped : world.getEntitiesByClass(ItemEntity.class, near,
                entity -> entity.getStack().getItem() == ModItems.FORGOTTEN_RITUAL)) {
            ItemStack stack = dropped.getStack().copy();
            player.getInventory().insertStack(stack);
            dropped.discard();
        }
        if (count(player, ModItems.FORGOTTEN_RITUAL) == 0) {
            player.getInventory().insertStack(
                    ((RitualBookItem) ModItems.FORGOTTEN_RITUAL).stackFor(SmileDirector.story(player)));
        }
    }

    // ------------------------------------------------------------------ drops

    /** Called from the block-break event; the world gives the player materials. */
    public static void onBlockBroken(ServerWorld world, ServerPlayerEntity player,
                                     BlockPos pos, BlockState state) {
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId((byte) story.chapter);
        if (!chapter.atLeast(Chapter.RITUAL) || chapter == Chapter.FINAL) {
            return;
        }
        if (!SmileSenses.isUnderground(world, pos)) {
            return;
        }
        Block block = state.getBlock();
        float roll = world.getRandom().nextFloat();
        if (block == Blocks.DEEPSLATE && roll < 0.02f) {
            drop(world, pos, ModItems.HOLLOW_RELIC, 1);
        } else if ((block == Blocks.STONE || block == Blocks.DEEPSLATE) && roll < 0.08f) {
            drop(world, pos, ModItems.SEALED_ASH, 1);
        } else if ((block == Blocks.GRAVEL || block == Blocks.ANDESITE
                || block == Blocks.TUFF) && roll < 0.10f) {
            drop(world, pos, ModItems.PALE_FRAGMENT, 1);
        } else if ((block == Blocks.OBSIDIAN || block == Blocks.CRYING_OBSIDIAN) && roll < 0.30f) {
            drop(world, pos, ModItems.HOLLOW_RELIC, 1);
        }
    }

    /** Called from the death event; skeletons and zombies carry part of it. */
    public static void onMobKilled(ServerWorld world, ServerPlayerEntity player,
                                   LivingEntity dead) {
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId((byte) story.chapter);
        BlockPos pos = dead.getBlockPos();

        if (dead instanceof VillagerEntity villager) {
            if (chapter != Chapter.VILLAGE) {
                return;
            }
            boolean marked = villager.getVillagerData().getProfession()
                    == VillagerProfession.FARMER;
            if (!marked) {
                SmileDialogueManager.say(world, player, "Not that one.", 20);
                return;
            }
            story.villageMarks++;
            story.villageParts = Math.min(2, story.villageParts + 1);
            if (story.villageParts == 1) {
                drop(world, pos, ModItems.VILLAGER_BLOOD, 1);
                SmileDialogueManager.say(world, player, "That is one.", 20);
            } else if (story.villageParts == 2) {
                drop(world, pos, ModItems.VILLAGER_HEART, 1);
                SmileDialogueManager.say(world, player, "One more. Not this one. The next.", 20);
            }
            return;
        }

        if (!chapter.atLeast(Chapter.RITUAL) || chapter == Chapter.FINAL) {
            return;
        }
        float roll = world.getRandom().nextFloat();
        if (dead instanceof SkeletonEntity && roll < 0.30f) {
            drop(world, pos, ModItems.FORGOTTEN_BONE, 1);
        } else if (dead instanceof ZombieEntity && roll < 0.24f) {
            drop(world, pos, ModItems.BOUND_ESSENCE, 1);
        }
    }

    private static void drop(ServerWorld world, BlockPos pos, Item item, int count) {
        ItemStack stack = new ItemStack(item, count);
        world.spawnEntity(new ItemEntity(world, pos.getX() + 0.5, pos.getY() + 0.6,
                pos.getZ() + 0.5, stack));
        world.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                net.minecraft.sound.SoundEvents.ENTITY_ITEM_PICKUP,
                net.minecraft.sound.SoundCategory.BLOCKS, 0.25f, 1.4f);
    }

    // ---------------------------------------------------------------- helpers

    public static int count(PlayerEntity player, Item item) {
        return player.getInventory().count(item);
    }

    public static boolean has(PlayerEntity player, Map<Item, Integer> needed) {
        for (Map.Entry<Item, Integer> entry : needed.entrySet()) {
            if (count(player, entry.getKey()) < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    /** Takes the materials out of the inventory, one stack at a time. */
    public static void consume(PlayerEntity player, Map<Item, Integer> needed) {
        for (Map.Entry<Item, Integer> entry : needed.entrySet()) {
            int left = entry.getValue();
            PlayerInventory inventory = player.getInventory();
            for (int i = 0; i < inventory.size() && left > 0; i++) {
                ItemStack stack = inventory.getStack(i);
                if (stack.getItem() != entry.getKey()) {
                    continue;
                }
                int take = Math.min(left, stack.getCount());
                stack.decrement(take);
                left -= take;
                if (stack.isEmpty()) {
                    inventory.setStack(i, ItemStack.EMPTY);
                }
            }
        }
    }

    /** A short, readable line for the quest state, used by commands. */
    public static String progress(ServerPlayerEntity player, Map<Item, Integer> needed) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<Item, Integer> entry : needed.entrySet()) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(entry.getKey().getName().getString())
                    .append(' ')
                    .append(Math.min(entry.getValue(), count(player, entry.getKey())))
                    .append('/')
                    .append(entry.getValue());
        }
        return builder.toString();
    }

}
