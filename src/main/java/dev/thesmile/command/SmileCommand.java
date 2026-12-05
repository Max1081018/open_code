package dev.thesmile.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.thesmile.ai.EncounterDirector;
import dev.thesmile.ai.HorrorStage;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileSenses;
import dev.thesmile.ai.SmileTraces;
import dev.thesmile.ai.SmileWriting;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.story.SmileStory;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.Locale;
import java.util.Map;

/**
 * Tools for whoever is testing the mod. A normal player never needs any of it.
 * Permission level 2, so it stays out of survival hands.
 * <pre>
 * /smile status                   what day it is for you, and what they remember
 * /smile day &lt;n&gt;                  pretend you have lived n days here (skips the wait)
 * /smile encounter [name]         run one encounter now, or list them with scores
 * /smile black | white [phase]    put one of them somewhere you can see
 * /smile bedside                  what happens when you wake up, now
 * /smile answer &lt;text&gt;            the sign that would answer this, and who writes it
 * /smile traces [undo]            the reversible changes they have made
 * /smile save | purge | reset
 * </pre>
 */
public final class SmileCommand {
    private SmileCommand() {
    }

    public static void init() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) ->
                dispatcher.register(CommandManager.literal("smile")
                        .requires(source -> source.hasPermissionLevel(2))
                        .then(CommandManager.literal("status").executes(SmileCommand::status))
                        .then(CommandManager.literal("day")
                                .then(CommandManager.argument("n", IntegerArgumentType.integer(0, 1000))
                                        .executes(SmileCommand::day)))
                        .then(CommandManager.literal("encounter")
                                .executes(SmileCommand::encounters)
                                .then(CommandManager.argument("name", StringArgumentType.word())
                                        .executes(SmileCommand::encounter)))
                        .then(CommandManager.literal("black").executes(SmileCommand::black))
                        .then(CommandManager.literal("white")
                                .executes(context -> white(context, null))
                                .then(CommandManager.argument("phase", StringArgumentType.word())
                                        .executes(context -> white(context,
                                                StringArgumentType.getString(context, "phase")))))
                        .then(CommandManager.literal("bedside").executes(SmileCommand::bedside))
                        .then(CommandManager.literal("answer")
                                .then(CommandManager.argument("text", StringArgumentType.greedyString())
                                        .executes(SmileCommand::answer)))
                        .then(CommandManager.literal("traces")
                                .executes(SmileCommand::traces)
                                .then(CommandManager.literal("undo").executes(SmileCommand::undoTraces)))
                        .then(CommandManager.literal("save").executes(SmileCommand::save))
                        .then(CommandManager.literal("purge").executes(SmileCommand::purge))
                        .then(CommandManager.literal("reset").executes(SmileCommand::reset))));
    }

    private static ServerPlayerEntity player(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendError(Text.literal("Run this as a player."));
        }
        return player;
    }

    private static void reply(CommandContext<ServerCommandSource> context, String text) {
        context.getSource().sendFeedback(() -> Text.literal(text), false);
    }

    private static int status(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        SmileStory story = SmileDirector.story(player);
        reply(context, SmileDirector.describe(player));
        reply(context, "black: warnings " + story.black.warnings + ", ignored " + story.black.ignored
                + ", heeded " + story.black.heeded + ", struck " + story.black.struck
                + ", trust " + String.format(Locale.ROOT, "%.2f", story.black.trust));
        reply(context, "white: " + (story.whiteArrived ? "here since day " + story.whiteArrivedDay : "not yet")
                + ", seen " + story.white.sightings + ", struck " + story.white.struck
                + ", knows home " + story.white.knowsHome + ", hurt you " + story.white.strikes);
        reply(context, "knows: killed " + story.kills + (story.lastKilled.isEmpty() ? "" : " (last " + story.lastKilled + ")")
                + ", died " + story.deaths + ", slept " + story.sleeps + ", deepest y " + story.deepest
                + ", heard " + story.heard.size() + " lines");
        reply(context, "recent " + story.recentEncounters + (story.replyText.isEmpty() ? ""
                : "; will answer \"" + story.replyText + "\" (" + story.replyFrom + ")"));
        return 1;
    }

    private static int day(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        SmileDirector.setDay(player, IntegerArgumentType.getInteger(context, "n"));
        SmileStory story = SmileDirector.story(player);
        reply(context, "Day " + story.daysLived + ": stage " + HorrorStage.of(story)
                + (story.whiteArrived ? "" : ", the white one has not come yet"));
        return 1;
    }

    private static int encounters(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        EncounterDirector.Situation situation = EncounterDirector.read(world, player, SmileDirector.story(player));
        Map<EncounterDirector.Encounter, Float> scores = EncounterDirector.score(situation);
        StringBuilder text = new StringBuilder("Scores here: ");
        for (EncounterDirector.Encounter encounter : EncounterDirector.Encounter.values()) {
            text.append(encounter.name().toLowerCase(Locale.ROOT)).append('=')
                    .append(String.format(Locale.ROOT, "%.2f", scores.getOrDefault(encounter, 0.0f))).append(' ');
        }
        reply(context, text.toString().trim());
        return 1;
    }

    private static int encounter(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        String name = StringArgumentType.getString(context, "name").toUpperCase(Locale.ROOT);
        EncounterDirector.Encounter encounter;
        try {
            encounter = EncounterDirector.Encounter.valueOf(name);
        } catch (IllegalArgumentException e) {
            context.getSource().sendError(Text.literal("Unknown encounter. /smile encounter lists them."));
            return 0;
        }
        EncounterDirector.Situation situation = EncounterDirector.read(world, player, SmileDirector.story(player));
        boolean ran = EncounterDirector.force(situation, encounter);
        reply(context, ran ? "Ran " + name.toLowerCase(Locale.ROOT) + "."
                : "Could not run it here: " + EncounterDirector.lastFailure());
        return ran ? 1 : 0;
    }

    private static int black(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        BlockPos spot = SmileSenses.findVisibleSpot(world, player, 8, 16);
        SmileEntity black = spot == null ? null : EncounterDirector.spawnBlack(world, player, spot);
        reply(context, black == null ? "No place for it to stand where you can see." : "It is watching you.");
        return black == null ? 0 : 1;
    }

    private static int white(CommandContext<ServerCommandSource> context, String phaseName) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        WhitePhase phase = SmileDirector.whitePhaseFor(SmileDirector.story(player));
        if (phaseName != null) {
            try {
                phase = WhitePhase.valueOf(phaseName.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                context.getSource().sendError(Text.literal("Phases: spectral turning hostile"));
                return 0;
            }
        }
        BlockPos spot = SmileSenses.findVisibleSpot(world, player, 4, 9);
        WhiteSmileEntity white = spot == null ? null : EncounterDirector.spawnWhite(world, player, spot, phase);
        reply(context, white == null ? "No place for it to stand." : "It is here (" + phase + ").");
        return white == null ? 0 : 1;
    }

    private static int bedside(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        SmileStory story = SmileDirector.story(player);
        boolean done = SmileDirector.bedside(world, player, player.getBlockPos(), HorrorStage.of(story));
        reply(context, done ? "Turn round." : "Nothing came. Too early, or nowhere to stand.");
        return done ? 1 : 0;
    }

    private static int answer(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        String text = StringArgumentType.getString(context, "text");
        boolean white = SmileDirector.story(player).whiteArrived;
        reply(context, (white ? "white" : "black") + " would write: "
                + SmileWriting.answer(text, white, player.getName().getString(), world.getRandom()));
        return 1;
    }

    private static int traces(CommandContext<ServerCommandSource> context) {
        reply(context, SmileTraces.size() + " reversible changes are waiting to be undone.");
        for (SmileTraces.Trace trace : SmileTraces.all()) {
            reply(context, " " + trace.kind + " at " + trace.x + " " + trace.y + " " + trace.z
                    + " (" + trace.dimension + ")");
        }
        return 1;
    }

    private static int undoTraces(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        int before = SmileTraces.size();
        SmileTraces.tick(world, true);
        reply(context, "Undid " + (before - SmileTraces.size()) + " changes in this dimension.");
        return 1;
    }

    private static int save(CommandContext<ServerCommandSource> context) {
        SmileDirector.saveNow();
        reply(context, "Saved.");
        return 1;
    }

    private static int purge(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        int count = SmileDirector.purge(player);
        reply(context, "Removed " + count + ".");
        return 1;
    }

    private static int reset(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        SmileDirector.purge(player);
        SmileDirector.reset(player);
        reply(context, "Day 0 again. They will find you.");
        return 1;
    }
}
