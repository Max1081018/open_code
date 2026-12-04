package dev.thesmile.story;

import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileSenses;
import dev.thesmile.dialogue.DialogueEngine;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.item.ForgottenMapItem;
import dev.thesmile.item.ModItems;
import dev.thesmile.item.RitualBookItem;
import dev.thesmile.net.OpenBookBridge;
import dev.thesmile.registry.ModSounds;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.SkeletonEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The objectives of every chapter, read from the real world.
 * <p>
 * There is no checklist: an objective is a real item in the inventory, a
 * villager, a chest under a bell, a room at the end of a map, or White Smile
 * standing in the player's house. This class reads that truth once a second and
 * moves the story on when it is true, which is also what makes a lost item or a
 * missed chest recoverable instead of a soft lock.
 */
public final class SmileQuests {
    /** The first ritual: what the book asks for. */
    public static final Map<Item, Integer> FIRST_RITUAL = new LinkedHashMap<>();
    /** The second ritual: the village's part of it, and more of what binds. */
    public static final Map<Item, Integer> SECOND_RITUAL = new LinkedHashMap<>();
    /** The sealing: the pages that were torn out, and what holds them shut. */
    public static final Map<Item, Integer> SEALING = new LinkedHashMap<>();

    static {
        // The first one is meant to be easy: things any player has after ten
        // minutes with a stone pickaxe. The strange materials come later.
        FIRST_RITUAL.put(Items.COAL, 3);
        FIRST_RITUAL.put(Items.RAW_IRON, 2);
        FIRST_RITUAL.put(Items.RAW_COPPER, 2);
        FIRST_RITUAL.put(Items.COBBLESTONE, 4);

        SECOND_RITUAL.put(ModItems.VILLAGER_BLOOD, 1);
        SECOND_RITUAL.put(ModItems.VILLAGER_HEART, 1);
        SECOND_RITUAL.put(ModItems.BOUND_ESSENCE, 2);
        SECOND_RITUAL.put(ModItems.SEALED_ASH, 1);

        SEALING.put(ModItems.TORN_PAGE, 3);
        SEALING.put(ModItems.HOLLOW_RELIC, 1);
        SEALING.put(ModItems.SEALED_ASH, 2);
    }

    private SmileQuests() {
    }

    // --------------------------------------------------------------- progress

    /** Runs about once a second for one player, and only ever reads the truth. */
    public static void tick(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        Chapter chapter = Chapter.byId(story.chapter);

        if (!story.bookFound && count(player, ModItems.FORGOTTEN_RITUAL) > 0) {
            story.bookFound = true;
            SmileChapterManager.advance(world, player, Chapter.RITUAL);
            openBook(player);
        }

        switch (chapter) {
            case RITUAL -> {
                if (!story.ruinBuilt && SmileSenses.isUnderground(world, player.getBlockPos())
                        && world.getRandom().nextInt(600) == 0) {
                    story.ruinBuilt = SmileStructures.abandonedRitualSite(world, player);
                }
                if (has(player, FIRST_RITUAL) && !story.saidBefore("ritual_ready")) {
                    story.markSaid("ritual_ready");
                    SmileDialogueManager.narrate(world, player,
                            "You have everything the book asks for. It wants an altar inside a circle of four "
                                    + "ritual stones, and each thing laid on it by hand.", 20);
                }
            }
            case WHITE_HELP -> {
                if (story.whiteRequest == 1) {
                    leadHome(world, player, story);
                }
            }
            case VILLAGE -> {
                SmileVillage.tickPlayer(world, player, story);
                if (story.villageParts >= 2 && !story.villageDone && hasBoth(player)) {
                    story.villageDone = true;
                    SmileChapterManager.advance(world, player, Chapter.BELL);
                }
            }
            case BELL -> {
                if (!story.mapFound && hasMap(player)) {
                    story.mapFound = true;
                    story.bellFound = true;
                    SmileChapterManager.advance(world, player, Chapter.CAVE);
                }
            }
            case CAVE -> {
                if (story.hasCaveTarget() && !story.caveFound) {
                    double dx = story.caveX - player.getX();
                    double dy = story.caveY - player.getY();
                    double dz = story.caveZ - player.getZ();
                    if (dx * dx + dy * dy + dz * dz < 18.0 * 18.0) {
                        story.caveFound = true;
                        DialogueEngine.speak(world, player, "cave", 20);
                        world.playSound(null, player.getX(), player.getY(), player.getZ(), ModSounds.RITUAL_WHISPERS,
                                SoundCategory.AMBIENT, 0.7f, 0.8f);
                    }
                }
            }
            default -> {
            }
        }
    }

    /** White Smile's second request: be shown the player's home. */
    private static void leadHome(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        BlockPos home = SmileDirector.homeOf(player);
        if (home == null || home.getSquaredDistance(player.getBlockPos()) > 7.0 * 7.0) {
            return;
        }
        WhiteSmileEntity white = DialogueEngine.nearestWhite(world, player);
        if (white == null || white.distanceTo(player) > 14.0) {
            return;
        }
        story.white.knowsHome = true;
        story.white.homeX = home.getX();
        story.white.homeY = home.getY();
        story.white.homeZ = home.getZ();
        story.whiteRequest = 2;
        story.whiteHelped = true;
        white.setMaterialized(white.materialized() + 0.2f);
        DialogueEngine.speak(world, player, "home_arrived", 20);
        SmileChapterManager.advance(world, player, Chapter.VILLAGE);
    }

    private static boolean hasBoth(PlayerEntity player) {
        return count(player, ModItems.VILLAGER_BLOOD) > 0 && count(player, ModItems.VILLAGER_HEART) > 0;
    }

    /** The forgotten map, in either its sealed or its unfolded form. */
    public static boolean hasMap(PlayerEntity player) {
        PlayerInventory inventory = player.getInventory();
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack stack = inventory.getStack(i);
            if (stack.isOf(ModItems.FORGOTTEN_MAP) || ForgottenMapItem.isUnfolded(stack)) {
                return true;
            }
        }
        return false;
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
        ItemStack current = book.stackFor(SmileDirector.story(player));
        stack.set(DataComponentTypes.WRITTEN_BOOK_CONTENT, current.get(DataComponentTypes.WRITTEN_BOOK_CONTENT));
        OpenBookBridge.open(player, hand);
        SmileDirector.story(player).bookOpened = true;
    }

    /** Opens the book wherever it is in the inventory, moving it to a hand. */
    public static boolean openBook(ServerPlayerEntity player) {
        PlayerInventory inventory = player.getInventory();
        int slot = -1;
        for (int i = 0; i < inventory.size(); i++) {
            if (inventory.getStack(i).isOf(ModItems.FORGOTTEN_RITUAL)) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            return false;
        }
        ItemStack current = ((RitualBookItem) ModItems.FORGOTTEN_RITUAL).stackFor(SmileDirector.story(player));
        if (slot < 9) {
            inventory.setStack(slot, current);
            inventory.selectedSlot = slot;
        } else {
            ItemStack held = player.getMainHandStack().copy();
            inventory.setStack(slot, held);
            player.setStackInHand(Hand.MAIN_HAND, current);
        }
        if (player.networkHandler != null) {
            OpenBookBridge.open(player, Hand.MAIN_HAND);
        }
        SmileDirector.story(player).bookOpened = true;
        player.getWorld().playSound(null, player.getBlockPos(), ModSounds.BOOK_OPEN, SoundCategory.PLAYERS, 0.8f, 1.0f);
        return true;
    }

    /**
     * The book is never lost. The copy dropped where the player died is removed
     * and the book is put back in the inventory, so exactly one exists. After
     * the joined ending the book belongs to White Smile and is not returned.
     */
    public static void recoverBook(ServerWorld world, ServerPlayerEntity player, @Nullable BlockPos deathPos) {
        SmileStory story = SmileDirector.story(player);
        if (!story.bookFound || story.ending == SmileChapterManager.ENDING_JOINED) {
            return;
        }
        if (deathPos != null) {
            for (ItemEntity dropped : world.getEntitiesByClass(ItemEntity.class, new Box(deathPos).expand(6.0),
                    entity -> entity.getStack().isOf(ModItems.FORGOTTEN_RITUAL))) {
                dropped.discard();
            }
        }
        if (count(player, ModItems.FORGOTTEN_RITUAL) == 0) {
            player.getInventory().insertStack(((RitualBookItem) ModItems.FORGOTTEN_RITUAL).stackFor(story));
        }
    }

    // ------------------------------------------------------------------ drops

    /** The world gives up materials while the story needs them. */
    public static void onBlockBroken(ServerWorld world, ServerPlayerEntity player, BlockPos pos, BlockState state) {
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId(story.chapter);
        if (!chapter.atLeast(Chapter.RITUAL) || chapter == Chapter.FINAL || pos.getY() > 62) {
            return;
        }
        Block block = state.getBlock();
        float roll = world.getRandom().nextFloat();
        boolean deep = block == Blocks.DEEPSLATE || block == Blocks.TUFF;
        if (deep && roll < 0.025f) {
            drop(world, pos, ModItems.HOLLOW_RELIC);
        } else if ((block == Blocks.STONE || deep) && roll < 0.07f) {
            drop(world, pos, ModItems.SEALED_ASH);
        } else if ((block == Blocks.GRAVEL || block == Blocks.ANDESITE || block == Blocks.DIORITE
                || block == Blocks.CALCITE || block == Blocks.TUFF) && roll < 0.12f) {
            drop(world, pos, ModItems.PALE_FRAGMENT);
        } else if ((block == Blocks.OBSIDIAN || block == Blocks.CRYING_OBSIDIAN) && roll < 0.3f) {
            drop(world, pos, ModItems.HOLLOW_RELIC);
        }
    }

    /** Skeletons and zombies carry part of it. Villagers are SmileVillage's business. */
    public static void onMobKilled(ServerWorld world, ServerPlayerEntity player, LivingEntity dead) {
        if (dead instanceof VillagerEntity villager) {
            SmileVillage.onKilled(world, player, villager);
            return;
        }
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId(story.chapter);
        if (!chapter.atLeast(Chapter.RITUAL) || chapter == Chapter.FINAL) {
            return;
        }
        float roll = world.getRandom().nextFloat();
        if (dead instanceof SkeletonEntity && roll < 0.33f) {
            drop(world, dead.getBlockPos(), ModItems.FORGOTTEN_BONE);
        } else if (dead instanceof ZombieEntity && roll < 0.25f) {
            drop(world, dead.getBlockPos(), ModItems.BOUND_ESSENCE);
        }
    }

    private static void drop(ServerWorld world, BlockPos pos, Item item) {
        world.spawnEntity(new ItemEntity(world, pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5,
                new ItemStack(item)));
        world.playSound(null, pos, SoundEvents.ENTITY_ITEM_PICKUP, SoundCategory.BLOCKS, 0.25f, 0.6f);
    }

    // ---------------------------------------------------------------- helpers

    public static int count(PlayerEntity player, Item item) {
        int total = player.getInventory().count(item);
        for (Map.Entry<Item, Item> alias : ALIASES.entrySet()) {
            if (alias.getValue() == item) {
                total += player.getInventory().count(alias.getKey());
            }
        }
        return total;
    }

    /** Things the altar accepts in place of what the book names. */
    public static final Map<Item, Item> ALIASES = Map.of(
            Items.CHARCOAL, Items.COAL,
            Items.COBBLED_DEEPSLATE, Items.COBBLESTONE);

    /** The item the altar counts this as. */
    public static Item canonical(Item item) {
        return ALIASES.getOrDefault(item, item);
    }

    public static boolean has(PlayerEntity player, Map<Item, Integer> needed) {
        for (Map.Entry<Item, Integer> entry : needed.entrySet()) {
            if (count(player, entry.getKey()) < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    /** A short readable line for a list of materials and what is already done. */
    public static String progress(Map<Item, Integer> needed, Map<String, Integer> offered) {
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<Item, Integer> entry : needed.entrySet()) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            String id = net.minecraft.registry.Registries.ITEM.getId(entry.getKey()).toString();
            builder.append(entry.getKey().getName().getString()).append(' ')
                    .append(Math.min(entry.getValue(), offered.getOrDefault(id, 0))).append('/')
                    .append(entry.getValue());
        }
        return builder.toString();
    }
}
