package dev.thesmile.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.thesmile.ai.Chapter;
import dev.thesmile.ai.EncounterDirector;
import dev.thesmile.ai.HorrorStage;
import dev.thesmile.ai.SmileDirector;
import dev.thesmile.ai.SmileSenses;
import dev.thesmile.ai.SmileTraces;
import dev.thesmile.block.ModBlocks;
import dev.thesmile.dialogue.DialogueEngine;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.entity.WhitePhase;
import dev.thesmile.entity.WhiteSmileEntity;
import dev.thesmile.item.ModItems;
import dev.thesmile.story.SmileChapterManager;
import dev.thesmile.story.SmileRitualManager;
import dev.thesmile.story.SmileStory;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.Locale;
import java.util.Map;

/**
 * Tools for whoever is testing the mod. A normal player never needs any of it.
 * Permission level 2, so it stays out of survival hands.
 * <pre>
 * /smile status                   where the story is, and why
 * /smile chapter &lt;name&gt;           jump to a chapter (runs what entering it does)
 * /smile encounter [name]         run one encounter now, or list them with scores
 * /smile black | white [phase]    put one of them somewhere you can see
 * /smile ask &lt;text&gt;               what White Smile would answer, and why
 * /smile ritual [first|second|seal] build a circle here and give what it needs
 * /smile traces [undo]            the reversible changes they have made
 * /smile ending &lt;1-4&gt;             end the story
 * /smile book | save | purge | reset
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
                        .then(CommandManager.literal("chapter")
                                .then(CommandManager.argument("name", StringArgumentType.word())
                                        .executes(SmileCommand::chapter)))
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
                        .then(CommandManager.literal("ask")
                                .then(CommandManager.argument("text", StringArgumentType.greedyString())
                                        .executes(SmileCommand::ask)))
                        .then(CommandManager.literal("ritual")
                                .executes(context -> ritual(context, null))
                                .then(CommandManager.argument("kind", StringArgumentType.word())
                                        .executes(context -> ritual(context,
                                                StringArgumentType.getString(context, "kind")))))
                        .then(CommandManager.literal("traces")
                                .executes(SmileCommand::traces)
                                .then(CommandManager.literal("undo").executes(SmileCommand::undoTraces)))
                        .then(CommandManager.literal("ending")
                                .then(CommandManager.argument("number", IntegerArgumentType.integer(1, 4))
                                        .executes(SmileCommand::ending)))
                        .then(CommandManager.literal("book").executes(SmileCommand::book))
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
                + ", struck " + story.black.struck + ", trust " + String.format(Locale.ROOT, "%.2f", story.black.trust));
        reply(context, "white: helps " + story.white.helps + ", rapport "
                + String.format(Locale.ROOT, "%.2f", story.white.rapport) + ", cruelty " + story.white.cruelty
                + ", knows home " + story.white.knowsHome + ", talked " + story.white.conversations);
        reply(context, "village: parts " + story.villageParts + ", killed " + story.villagersKilled
                + "; pages " + story.pagesFound + "; ending " + story.ending
                + "; recent " + story.recentEncounters);
        return 1;
    }

    private static int chapter(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        String name = StringArgumentType.getString(context, "name").toUpperCase(Locale.ROOT);
        Chapter chapter;
        try {
            chapter = Chapter.valueOf(name);
        } catch (IllegalArgumentException e) {
            StringBuilder names = new StringBuilder();
            for (Chapter value : Chapter.values()) {
                names.append(value.name().toLowerCase(Locale.ROOT)).append(' ');
            }
            context.getSource().sendError(Text.literal("Chapters: " + names.toString().trim()));
            return 0;
        }
        SmileChapterManager.jump(world, player, chapter);
        reply(context, "Now in " + chapter + " (stage " + HorrorStage.of(SmileDirector.story(player)) + ").");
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
                context.getSource().sendError(Text.literal("Phases: spectral complete turning hostile"));
                return 0;
            }
        }
        BlockPos spot = SmileSenses.findVisibleSpot(world, player, 4, 9);
        WhiteSmileEntity white = spot == null ? null : EncounterDirector.spawnWhite(world, player, spot, phase);
        reply(context, white == null ? "No place for it to stand." : "It is here (" + phase + ").");
        return white == null ? 0 : 1;
    }

    private static int ask(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        String text = StringArgumentType.getString(context, "text");
        DialogueEngine.Reply result = DialogueEngine.onChat(world, player, text);
        reply(context, "intent " + result.intent() + ", line "
                + (result.line() == null ? "-" : result.line().id()) + ", " + result.outcome());
        return 1;
    }

    private static int ritual(CommandContext<ServerCommandSource> context, String kind) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        SmileStory story = SmileDirector.story(player);
        if (kind == null) {
            kind = SmileRitualManager.expected(story);
            if (kind == null) {
                context.getSource().sendError(Text.literal("No ritual is expected in this chapter."));
                return 0;
            }
        }
        Map<Item, Integer> needs = SmileRitualManager.needs(kind);
        if (needs.isEmpty()) {
            context.getSource().sendError(Text.literal("Rituals: first second seal"));
            return 0;
        }
        // A small circle in front of the player, on whatever they stand on.
        Direction facing = player.getHorizontalFacing();
        BlockPos altar = player.getBlockPos().offset(facing, 3);
        world.setBlockState(altar, ModBlocks.RITUAL_ALTAR.getDefaultState());
        for (Direction side : Direction.Type.HORIZONTAL) {
            BlockPos stone = altar.offset(side, 2);
            if (world.getBlockState(stone).isReplaceable() || world.getBlockState(stone).isAir()) {
                world.setBlockState(stone, ModBlocks.RITUAL_STONE.getDefaultState());
            }
        }
        for (Map.Entry<Item, Integer> entry : needs.entrySet()) {
            player.getInventory().offerOrDrop(new ItemStack(entry.getKey(), entry.getValue()));
        }
        reply(context, "A circle for the " + kind + " ritual is in front of you. Offer each item at the altar.");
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

    private static int ending(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return 0;
        }
        SmileChapterManager.ending(world, player, IntegerArgumentType.getInteger(context, "number"));
        return 1;
    }

    private static int book(CommandContext<ServerCommandSource> context) {
        ServerPlayerEntity player = player(context);
        if (player == null) {
            return 0;
        }
        player.getInventory().offerOrDrop(new ItemStack(ModItems.FORGOTTEN_RITUAL));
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
        reply(context, "The story starts over for you. The book will find you again.");
        return 1;
    }
}
