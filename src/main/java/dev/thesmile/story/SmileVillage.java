package dev.thesmile.story;

import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.dialogue.DialogueEngine;
import dev.thesmile.item.ModItems;
import dev.thesmile.registry.ModParticles;
import dev.thesmile.registry.ModSounds;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.village.VillagerProfession;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The village chapter, without a massacre.
 * <p>
 * White Smile marks two villagers (farmers first). A marked villager glows
 * faintly and sheds pale wisps. Using a Ritual Thread on one draws out what the
 * ritual needs (first the blood, then the heart) as a stylised offering, and
 * leaves the villager <i>Hollow</i>: slow, silent, renamed, for a few in-game
 * hours. Then they recover completely. Nobody has to die. Killing a marked
 * villager still works, because players will try it, and White Smile notices.
 */
public final class SmileVillage {
    /** Hollow villagers recover after this much world time: a quarter of a day. */
    private static final long HOLLOW_TIME = 6000L;

    /** Saved with the world. */
    public static final class Saved {
        public Map<String, Long> hollowUntil = new HashMap<>();
        public Map<String, String> originalNames = new HashMap<>();
    }

    private static Saved saved = new Saved();

    private SmileVillage() {
    }

    public static void init() {
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (world.isClient() || hand != Hand.MAIN_HAND || !(entity instanceof VillagerEntity villager)
                    || !(player instanceof ServerPlayerEntity serverPlayer)
                    || !(world instanceof ServerWorld serverWorld)) {
                return ActionResult.PASS;
            }
            if (!player.getStackInHand(hand).isOf(ModItems.RITUAL_THREAD)) {
                return ActionResult.PASS;
            }
            return useThread(serverWorld, serverPlayer, villager, hand) ? ActionResult.SUCCESS : ActionResult.PASS;
        });
    }

    public static Saved save() {
        return saved;
    }

    public static void load(@Nullable Saved stored) {
        saved = stored == null ? new Saved() : stored;
        if (saved.hollowUntil == null) {
            saved.hollowUntil = new HashMap<>();
        }
        if (saved.originalNames == null) {
            saved.originalNames = new HashMap<>();
        }
    }

    public static boolean isHollow(Entity entity) {
        return saved.hollowUntil.containsKey(entity.getUuidAsString());
    }

    // --------------------------------------------------------------- marking

    /** Called once a second for a player in the village chapter. */
    public static void tickPlayer(ServerWorld world, ServerPlayerEntity player, SmileStory story) {
        if (Chapter.byId(story.chapter) != Chapter.VILLAGE) {
            return;
        }
        // Forget marks on villagers that no longer exist anywhere we can see.
        if (story.marked.size() + story.villageParts < 2) {
            List<VillagerEntity> candidates = world.getEntitiesByClass(VillagerEntity.class,
                    player.getBoundingBox().expand(48.0),
                    villager -> villager.isAlive() && !villager.isBaby() && !isHollow(villager)
                            && !story.marked.contains(villager.getUuidAsString()));
            candidates.sort(Comparator.comparingInt((VillagerEntity villager) ->
                    villager.getVillagerData().getProfession() == VillagerProfession.FARMER ? 0 : 1)
                    .thenComparingDouble(villager -> villager.squaredDistanceTo(player)));
            for (VillagerEntity villager : candidates) {
                if (story.marked.size() + story.villageParts >= 2) {
                    break;
                }
                story.marked.add(villager.getUuidAsString());
                world.playSound(null, villager.getX(), villager.getY(), villager.getZ(), ModSounds.WHITE_WHISPER,
                        SoundCategory.NEUTRAL, 0.5f, 1.2f);
            }
            // No village anywhere near after a long time: two of them come looking.
            if (story.marked.isEmpty() && world.getTime() - story.sinceChapter > 20L * 60L * 25L) {
                for (int i = 0; i < 2; i++) {
                    VillagerEntity lost = EntityType.VILLAGER.create(world);
                    if (lost == null) {
                        continue;
                    }
                    BlockPos spot = dev.thesmile.ai.SmileSenses.findVisibleSpot(world, player, 8.0, 14.0);
                    if (spot == null) {
                        continue;
                    }
                    lost.refreshPositionAndAngles(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0.0f, 0.0f);
                    lost.initialize(world, world.getLocalDifficulty(spot), SpawnReason.EVENT, null);
                    lost.setVillagerData(lost.getVillagerData().withProfession(VillagerProfession.FARMER));
                    world.spawnEntity(lost);
                    story.marked.add(lost.getUuidAsString());
                }
                SmileDialogueManager.narrate(world, player,
                        "Two farmers walk out of the dark. They don't know why they came this way.", 20);
            }
        }
        // The marks are visible.
        for (String id : story.marked) {
            Entity entity = world.getEntity(UUID.fromString(id));
            if (entity instanceof VillagerEntity villager && villager.isAlive()) {
                villager.addStatusEffect(new StatusEffectInstance(StatusEffects.GLOWING, 60, 0, false, false));
                world.spawnParticles(ModParticles.SPECTRAL_WISP, villager.getX(), villager.getY() + 1.9,
                        villager.getZ(), 2, 0.2, 0.1, 0.2, 0.005);
            }
        }
    }

    // ------------------------------------------------------------- the thread

    private static boolean useThread(ServerWorld world, ServerPlayerEntity player, VillagerEntity villager, Hand hand) {
        SmileStory story = SmileDirector.story(player);
        if (Chapter.byId(story.chapter) != Chapter.VILLAGE) {
            return false;
        }
        String id = villager.getUuidAsString();
        if (!story.marked.contains(id)) {
            SmileDialogueManager.say(world, player, "Not that one.", 10);
            return true;
        }
        player.getStackInHand(hand).decrementUnlessCreative(1, player);
        story.marked.remove(id);
        Item part = take(world, player, story, villager.getBlockPos());
        hollow(world, villager);
        player.sendMessage(Text.literal("The thread pulls something pale out of them. They go quiet.")
                .formatted(Formatting.DARK_GRAY, Formatting.ITALIC), true);
        if (story.villageParts >= 2) {
            DialogueEngine.speak(world, player, "village_done", 30);
        } else {
            DialogueEngine.speak(world, player, "village_part", 30);
        }
        return part != null;
    }

    /** The villager was killed instead. It still counts. White Smile noticed. */
    public static void onKilled(ServerWorld world, ServerPlayerEntity player, VillagerEntity villager) {
        SmileStory story = SmileDirector.story(player);
        if (Chapter.byId(story.chapter) != Chapter.VILLAGE || !story.marked.remove(villager.getUuidAsString())) {
            return;
        }
        story.white.cruelty++;
        story.villagersKilled++;
        take(world, player, story, villager.getBlockPos());
        DialogueEngine.speak(world, player, "villager_killed", 40);
    }

    @Nullable
    private static Item take(ServerWorld world, ServerPlayerEntity player, SmileStory story, BlockPos at) {
        if (story.villageParts >= 2) {
            return null;
        }
        story.villageParts++;
        story.villageMarks++;
        Item part = story.villageParts == 1 ? ModItems.VILLAGER_BLOOD : ModItems.VILLAGER_HEART;
        ItemEntity drop = new ItemEntity(world, at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5, new ItemStack(part));
        drop.setPickupDelay(10);
        world.spawnEntity(drop);
        world.playSound(null, at, ModSounds.RITUAL_OFFER, SoundCategory.NEUTRAL, 0.8f, 0.8f);
        world.spawnParticles(ModParticles.RITUAL_GLYPH, at.getX() + 0.5, at.getY() + 1.2, at.getZ() + 0.5,
                16, 0.3, 0.5, 0.3, 0.02);
        return part;
    }

    private static void hollow(ServerWorld world, VillagerEntity villager) {
        String id = villager.getUuidAsString();
        saved.hollowUntil.put(id, world.getTime() + HOLLOW_TIME);
        Text name = villager.getCustomName();
        saved.originalNames.put(id, name == null ? "" : Text.Serialization.toJsonString(name, world.getRegistryManager()));
        villager.setCustomName(Text.literal("Hollow").formatted(Formatting.GRAY));
        int ticks = (int) HOLLOW_TIME;
        villager.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, ticks, 2, false, false));
        villager.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, ticks, 0, false, false));
        villager.setHeadRollingTimeLeft(40);
    }

    /** Every few seconds: hollow villagers that have had their time recover. */
    public static void tick(ServerWorld world) {
        if (saved.hollowUntil.isEmpty()) {
            return;
        }
        long now = world.getTime();
        Iterator<Map.Entry<String, Long>> iterator = saved.hollowUntil.entrySet().iterator();
        List<String> recovered = new ArrayList<>();
        while (iterator.hasNext()) {
            Map.Entry<String, Long> entry = iterator.next();
            Entity entity = world.getEntity(UUID.fromString(entry.getKey()));
            if (!(entity instanceof VillagerEntity villager)) {
                continue;
            }
            if (entry.getValue() > now) {
                if (world.getRandom().nextInt(4) == 0) {
                    world.spawnParticles(ModParticles.VOID_ASH, villager.getX(), villager.getY() + 1.6,
                            villager.getZ(), 1, 0.2, 0.2, 0.2, 0.0);
                }
                continue;
            }
            String original = saved.originalNames.remove(entry.getKey());
            villager.setCustomName(original == null || original.isEmpty() ? null
                    : Text.Serialization.fromJson(original, world.getRegistryManager()));
            villager.removeStatusEffect(StatusEffects.SLOWNESS);
            villager.removeStatusEffect(StatusEffects.WEAKNESS);
            world.playSound(null, villager.getBlockPos(), net.minecraft.sound.SoundEvents.ENTITY_VILLAGER_YES,
                    SoundCategory.NEUTRAL, 0.8f, 1.0f);
            recovered.add(entry.getKey());
        }
        for (String id : recovered) {
            saved.hollowUntil.remove(id);
        }
    }

    /** Hollows a villager right away; used by tests. */
    public static boolean useThreadForTest(ServerWorld world, ServerPlayerEntity player, VillagerEntity villager) {
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.RITUAL_THREAD));
        return useThread(world, player, villager, Hand.MAIN_HAND);
    }

    /** Ends every hollowing now; used by tests to check recovery. */
    public static void expireAllForTest() {
        saved.hollowUntil.replaceAll((id, until) -> 0L);
    }
}
