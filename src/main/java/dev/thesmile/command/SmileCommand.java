package dev.thesmile.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileState;
import dev.thesmile.block.ModBlocks;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.item.ModItems;
import dev.thesmile.item.RitualBookItem;
import dev.thesmile.registry.ModEntities;
import dev.thesmile.story.SmileChapterManager;
import dev.thesmile.story.SmileQuests;
import dev.thesmile.story.SmileStory;
import net.minecraft.item.ItemStack;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.entity.Entity;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;

import java.util.List;

/**
 * Everything a person testing the mod needs, and nothing a normal player will
 * ever type. Permission level 2, so it stays out of survival hands.
 */
public final class SmileCommand {
    private SmileCommand() {
    }

    public static void init() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(CommandManager.literal("smile")
                        .requires(source -> source.hasPermissionLevel(2))
                        .then(CommandManager.literal("summon")
                                .executes(SmileCommand::summon))
                        .then(CommandManager.literal("ghost")
                                .executes(SmileCommand::ghost))
                        .then(CommandManager.literal("state")
                                .then(CommandManager.argument("state", StringArgumentType.word())
                                        .executes(SmileCommand::state)))
                        .then(CommandManager.literal("escalate")
                                .then(CommandManager.argument("percent", IntegerArgumentType.integer(0, 100))
                                        .executes(SmileCommand::escalate)))
                        .then(CommandManager.literal("quiet")
                                .then(CommandManager.argument("minutes", IntegerArgumentType.integer(0, 120))
                                        .executes(SmileCommand::quiet)))
                        .then(CommandManager.literal("glitch")
                                .executes(SmileCommand::glitch))
                        .then(CommandManager.literal("event")
                                .then(CommandManager.argument("name", StringArgumentType.word())
                                        .executes(SmileCommand::event)))
                        .then(CommandManager.literal("sign")
                                .executes(SmileCommand::sign))
                        .then(CommandManager.literal("places")
                                .executes(SmileCommand::places))
                        .then(CommandManager.literal("save")
                                .executes(SmileCommand::save))
                        .then(CommandManager.literal("info")
                                .executes(SmileCommand::info))
                        .then(CommandManager.literal("reset")
                                .executes(SmileCommand::reset))
                        .then(CommandManager.literal("clear")
                                .executes(SmileCommand::clear))
                        .then(CommandManager.literal("story")
                                .executes(SmileCommand::story))
                        .then(CommandManager.literal("quest")
                                .executes(SmileCommand::quest))
                        .then(CommandManager.literal("chapter")
                                .then(CommandManager.argument("name", StringArgumentType.word())
                                        .executes(SmileCommand::chapter)))
                        .then(CommandManager.literal("book")
                                .executes(SmileCommand::book))
                        .then(CommandManager.literal("materials")
                                .executes(SmileCommand::materials))
                        .then(CommandManager.literal("white")
                                .executes(context -> white(context, "SPECTRAL"))
                                .then(CommandManager.argument("phase", StringArgumentType.word())
                                        .executes(context -> white(context,
                                                StringArgumentType.getString(context, "phase")))))
                        .then(CommandManager.literal("altar")
                                .executes(SmileCommand::altar))
                        .then(CommandManager.literal("betray")
                                .executes(SmileCommand::betray))
                        .then(CommandManager.literal("ending")
                                .then(CommandManager.argument("number", IntegerArgumentType.integer(1, 4))
                                        .executes(SmileCommand::ending)))));
    }

    private static ServerPlayerEntity player(CommandContext<ServerCommandSource> context) {
        return context.getSource().getPlayer();
    }

    private static int summon(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            context.getSource().sendError(Text.literal("Run this as a player."));
            return 0;
        }
        List<SmileEntity> existing = player.getEntityWorld().getEntitiesByClass(SmileEntity.class,
                player.getBoundingBox().expand(96.0), Entity::isAlive);
        if (!existing.isEmpty()) {
            existing.get(0).refreshPositionAndAngles(
                    player.getX() + 2.0, player.getY(), player.getZ() + 2.0, 0.0f, 0.0f);
            context.getSource().sendFeedback(() -> Text.literal("Moved the one already here."), false);
            return 1;
        }
        boolean spawned = SmileDirector.spawnFor(player);
        context.getSource().sendFeedback(() -> Text.literal(spawned
                ? "It is somewhere you cannot see."
                : "No place to stand. Try in the open."), false);
        return spawned ? 1 : 0;
    }

    private static int ghost(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        SmileDirector.ghost(world, player, null);
        context.getSource().sendFeedback(() -> Text.literal("Something happened. Probably nothing."), false);
        return 1;
    }

    private static int state(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        String name = StringArgumentType.getString(context, "state").toUpperCase();
        SmileState state;
        try {
            state = SmileState.valueOf(name);
        } catch (IllegalArgumentException exception) {
            context.getSource().sendError(Text.literal("Unknown state: " + name));
            return 0;
        }
        SmileEntity smile = SmileDirector.nearestSmile(world, player, 96.0);
        if (smile == null) {
            context.getSource().sendError(Text.literal("There is nothing to command."));
            return 0;
        }
        smile.brain().forceState(world, state);
        context.getSource().sendFeedback(() -> Text.literal("State: " + state), false);
        return 1;
    }

    private static int escalate(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        int percent = IntegerArgumentType.getInteger(context, "percent");
        SmileDirector.setAttention(player, percent / 100.0f);
        context.getSource().sendFeedback(
                () -> Text.literal("Attention: " + percent + "%"), false);
        return 1;
    }

    private static int quiet(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        int minutes = IntegerArgumentType.getInteger(context, "minutes");
        SmileDirector.quietFor(player, minutes);
        context.getSource().sendFeedback(
                () -> Text.literal("Quiet for " + minutes + " minutes."), false);
        return 1;
    }

    private static int glitch(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        SmileDirector.glitch(player, 8);
        return 1;
    }

    private static int event(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        String name = StringArgumentType.getString(context, "name").toUpperCase();
        dev.thesmile.ai.SmileEvents.Kind kind;
        try {
            kind = dev.thesmile.ai.SmileEvents.Kind.valueOf(name);
        } catch (IllegalArgumentException exception) {
            context.getSource().sendError(Text.literal("Unknown event: " + name));
            return 0;
        }
        boolean done = dev.thesmile.ai.SmileEvents.force(world, player, kind);
        context.getSource().sendFeedback(
                () -> Text.literal(kind + (done ? " happened." : " had nowhere to happen.")), false);
        return done ? 1 : 0;
    }

    private static int sign(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        var pos = dev.thesmile.ai.SmileSigns.placeNear(world, player, world.getRandom());
        context.getSource().sendFeedback(() -> Text.literal(pos == null
                ? "No cave to write in from here."
                : "Left something at " + pos.toShortString() + "."), false);
        return pos == null ? 0 : 1;
    }

    private static int places(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        context.getSource().sendFeedback(
                () -> Text.literal("It knows: " + SmileDirector.places(player).summary()), false);
        return 1;
    }

    private static int save(CommandContext<ServerCommandSource> context) {
        SmileDirector.saveNow();
        context.getSource().sendFeedback(() -> Text.literal("Saved what it knows."), false);
        return 1;
    }

    private static int info(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        SmileEntity smile = SmileDirector.nearestSmile(world, player, 128.0);
        String director = SmileDirector.describe(player);
        String brain = smile == null ? "nothing alive nearby" : smile.brain().debugLine();
        context.getSource().sendFeedback(() -> Text.literal(director), false);
        context.getSource().sendFeedback(() -> Text.literal(brain), false);
        return 1;
    }

    private static int reset(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        SmileDirector.reset(player);
        context.getSource().sendFeedback(() -> Text.literal("Attention reset."), false);
        return 1;
    }

    private static int story(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId((byte) story.chapter);
        context.getSource().sendFeedback(() -> Text.literal("chapter=" + chapter
                + " book=" + story.bookFound
                + " helps=" + story.whiteHelps
                + " village=" + story.villageParts
                + " map=" + story.mapFound
                + " cave=" + story.caveFound
                + " betrayal=" + story.betrayal
                + " ending=" + story.ending), false);
        return 1;
    }

    private static int quest(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        SmileStory story = SmileDirector.story(player);
        Chapter chapter = Chapter.byId((byte) story.chapter);
        String line;
        if (chapter == Chapter.RITUAL) {
            line = "first ritual: " + SmileQuests.progress(player, SmileQuests.FIRST_RITUAL);
        } else if (chapter == Chapter.CAVE) {
            line = "second ritual: " + SmileQuests.progress(player, SmileQuests.SECOND_RITUAL);
        } else if (chapter == Chapter.WHITE_HELP) {
            line = "pale fragments given: " + story.whiteHelps + "/3";
        } else if (chapter == Chapter.VILLAGE) {
            line = "village ingredients: " + story.villageParts + "/2";
        } else {
            line = "chapter " + chapter;
        }
        context.getSource().sendFeedback(() -> Text.literal(line), false);
        return 1;
    }

    private static int chapter(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        String name = StringArgumentType.getString(context, "name").toUpperCase();
        Chapter next;
        try {
            next = Chapter.valueOf(name);
        } catch (IllegalArgumentException exception) {
            context.getSource().sendError(Text.literal("Unknown chapter: " + name));
            return 0;
        }
        SmileChapterManager.advance(world, player, next);
        context.getSource().sendFeedback(() -> Text.literal("Chapter: " + next), false);
        return 1;
    }

    private static int book(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        ItemStack stack = ((RitualBookItem) ModItems.FORGOTTEN_RITUAL).getDefaultStack();
        player.giveItemStack(stack);
        context.getSource().sendFeedback(() -> Text.literal("Handed over the book."), false);
        return 1;
    }

    private static int materials(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        for (var entry : SmileQuests.FIRST_RITUAL.entrySet()) {
            player.giveItemStack(new ItemStack(entry.getKey(), entry.getValue()));
        }
        for (var entry : SmileQuests.SECOND_RITUAL.entrySet()) {
            player.giveItemStack(new ItemStack(entry.getKey(), entry.getValue()));
        }
        player.giveItemStack(new ItemStack(ModItems.PALE_FRAGMENT, 5));
        player.giveItemStack(new ItemStack(ModItems.VILLAGER_BLOOD, 1));
        player.giveItemStack(new ItemStack(ModItems.VILLAGER_HEART, 1));
        context.getSource().sendFeedback(() -> Text.literal("Gave every material."), false);
        return 1;
    }

    private static int white(CommandContext<ServerCommandSource> context, String phaseName) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        WhitePhase phase;
        try {
            phase = WhitePhase.valueOf(phaseName.toUpperCase());
        } catch (IllegalArgumentException exception) {
            context.getSource().sendError(Text.literal("Unknown phase: " + phaseName));
            return 0;
        }
        WhiteSmileEntity white = ModEntities.WHITE_SMILE.create(world);
        if (white == null) {
            return 0;
        }
        double x = player.getX() + 3.5;
        double z = player.getZ() + 3.5;
        white.refreshPositionAndAngles(x, player.getY(), z, 180.0f, 0.0f);
        white.setPhase(phase);
        white.brain().setFocus(player);
        world.spawnEntity(white);
        context.getSource().sendFeedback(
                () -> Text.literal("White Smile: " + phase), false);
        return 1;
    }

    private static int altar(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        world.setBlockState(player.getBlockPos(), ModBlocks.RITUAL_ALTAR.getDefaultState(),
                3);
        context.getSource().sendFeedback(
                () -> Text.literal("Put an altar at your feet."), false);
        return 1;
    }

    private static int betray(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        SmileStory story = SmileDirector.story(player);
        story.betrayal = true;
        SmileChapterManager.advance(world, player, Chapter.BETRAYAL);
        SmileDirector.markBetrayal(player);
        context.getSource().sendFeedback(() -> Text.literal("It stopped asking."), false);
        return 1;
    }

    private static int ending(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        int number = IntegerArgumentType.getInteger(context, "number");
        SmileChapterManager.ending(world, player, number);
        context.getSource().sendFeedback(
                () -> Text.literal("Ending " + number), false);
        return 1;
    }

    private static int clear(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        List<SmileEntity> all = world.getEntitiesByClass(SmileEntity.class,
                player.getBoundingBox().expand(160.0), Entity::isAlive);
        for (SmileEntity smile : all) {
            smile.discard();
        }
        int count = all.size();
        context.getSource().sendFeedback(() -> Text.literal("Removed " + count + " of them."), false);
        return count;
    }
}
