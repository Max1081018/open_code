package dev.hollowing.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.hollowing.HollowingConfig;
import dev.hollowing.dread.DreadManager;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

public final class HollowingCommand {
    private HollowingCommand() {
    }

    public static void init() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("hollowing")
                        .requires(source -> source.hasPermissionLevel(2))
                        .then(CommandManager.literal("dread")
                                .executes(ctx -> query(ctx.getSource()))
                                .then(CommandManager.argument("value", IntegerArgumentType.integer(0, 100))
                                        .executes(ctx -> setDread(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "value")))))
                        .then(CommandManager.literal("summon")
                                .executes(ctx -> summon(ctx.getSource())))
                        .then(CommandManager.literal("reset")
                                .executes(ctx -> reset(ctx.getSource())))
                        .then(CommandManager.literal("reload")
                                .executes(ctx -> reload(ctx.getSource())))));
    }

    private static int query(ServerCommandSource source) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            source.sendError(Text.literal("Run this as a player."));
            return 0;
        }
        source.sendFeedback(() -> Text.literal("Dread: ")
                .append(Text.literal(String.format("%.1f", DreadManager.get(player)))
                        .formatted(Formatting.DARK_PURPLE))
                .append(Text.literal(" / 100").formatted(Formatting.DARK_GRAY)), false);
        return 1;
    }

    private static int setDread(ServerCommandSource source, int value) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            source.sendError(Text.literal("Run this as a player."));
            return 0;
        }
        DreadManager.set(player, value);
        source.sendFeedback(() -> Text.literal("Dread set to " + value + "."), true);
        return value;
    }

    private static int reset(ServerCommandSource source) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            source.sendError(Text.literal("Run this as a player."));
            return 0;
        }
        DreadManager.reset(player);
        source.sendFeedback(() -> Text.literal("Dread cleared."), true);
        return 1;
    }

    private static int summon(ServerCommandSource source) {
        ServerPlayerEntity player = source.getPlayer();
        if (player == null) {
            source.sendError(Text.literal("Run this as a player."));
            return 0;
        }
        boolean spawned = DreadManager.spawnStalker(player.getServerWorld(), player);
        if (spawned) {
            source.sendFeedback(() -> Text.literal("Something is walking toward you.").formatted(Formatting.DARK_PURPLE), false);
        } else {
            source.sendError(Text.literal("No dark place nearby to put it."));
        }
        return spawned ? 1 : 0;
    }

    private static int reload(ServerCommandSource source) {
        HollowingConfig.load();
        source.sendFeedback(() -> Text.literal("The Hollowing config reloaded."), false);
        return 1;
    }
}
