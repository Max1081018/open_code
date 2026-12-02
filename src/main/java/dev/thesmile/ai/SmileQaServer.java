package dev.thesmile.ai;

import dev.thesmile.TheSmile;
import dev.thesmile.entity.FaceState;
import dev.thesmile.entity.SmileEntity;
import dev.thesmile.net.QaShotPayload;
import dev.thesmile.registry.ModEntities;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Drives a fixed scenario inside a real client, then asks the client to capture
 * frames at exact moments.
 * <p>
 * Only ever active with -Dthesmile.qa=1 and only in a non-dedicated server (the
 * single-player server inside a real client). It touches nothing during normal
 * play: every step below is gated behind the property check.
 */
public final class SmileQaServer {
    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();

    private static boolean enabled;
    private static int index;
    private static int wait;

    @Nullable
    private static SmileEntity smile;

    private SmileQaServer() {
    }

    private record Step(String label, int delay, BiConsumer<ServerWorld, ServerPlayerEntity> action) {
    }

    static {
        STEPS.add(new Step("prepare", 90, SmileQaServer::prepare));
        STEPS.add(new Step("shot night", 25, (world, player) -> shot(player, "01_night_world")));

        STEPS.add(new Step("summon", 30, SmileQaServer::summon));
        STEPS.add(new Step("shot close", 25, (world, player) -> shot(player, "02_model_close")));

        STEPS.add(new Step("blank", 25, (world, player) -> face(player, FaceState.BLANK)));
        STEPS.add(new Step("shot blank", 20, (world, player) -> shot(player, "03_face_blank")));

        STEPS.add(new Step("white", 25, (world, player) -> face(player, FaceState.WHITE)));
        STEPS.add(new Step("shot white", 20, (world, player) -> shot(player, "04_face_white")));

        STEPS.add(new Step("red", 25, (world, player) -> face(player, FaceState.RED)));
        STEPS.add(new Step("shot red", 20, (world, player) -> shot(player, "05_face_red")));

        STEPS.add(new Step("distance", 35, SmileQaServer::distance));
        STEPS.add(new Step("shot distance", 25, (world, player) -> shot(player, "06_distance")));

        STEPS.add(new Step("stalk", 35, (world, player) -> state(world, player, SmileState.STALK)));
        STEPS.add(new Step("shot stalk", 30, (world, player) -> shot(player, "07_stalk")));

        STEPS.add(new Step("hunt", 35, SmileQaServer::hunt));
        STEPS.add(new Step("shot hunt", 25, (world, player) -> shot(player, "08_hunt")));

        STEPS.add(new Step("deceive", 40, SmileQaServer::deceive));
        STEPS.add(new Step("shot deceive", 25, (world, player) -> shot(player, "09_deceive")));

        STEPS.add(new Step("gone", 30, SmileQaServer::gone));
        STEPS.add(new Step("shot gone", 30, (world, player) -> shot(player, "10_gone")));

        STEPS.add(new Step("finish", 40, SmileQaServer::finish));
    }

    public static void init() {
        String property = System.getProperty("thesmile.qa", "");
        enabled = property.equals("1") || property.equalsIgnoreCase("true")
                || "1".equals(System.getenv("THESMILE_QA"));
        if (!enabled) {
            return;
        }

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (server.isDedicated()) {
                enabled = false;
                return;
            }
            index = 0;
            wait = STEPS.isEmpty() ? 0 : STEPS.get(0).delay();
            TheSmile.LOGGER.info("[THE SMILE QA] client scenario armed with {} steps", STEPS.size());
        });

        ServerTickEvents.END_SERVER_TICK.register(SmileQaServer::onTick);
    }

    private static void onTick(MinecraftServer server) {
        if (!enabled) {
            return;
        }
        ServerPlayerEntity player = null;
        for (ServerPlayerEntity candidate : server.getPlayerManager().getPlayerList()) {
            player = candidate;
            break;
        }
        if (player == null || !(player.getEntityWorld() instanceof ServerWorld world)) {
            return;
        }
        if (--wait > 0) {
            return;
        }
        if (index >= STEPS.size()) {
            enabled = false;
            return;
        }

        Step step = STEPS.get(index);
        try {
            step.action().accept(world, player);
            report(step.label() + " -> state=" + (smile == null ? "none" : smile.smileState())
                    + ", " + SmileDirector.describe(player));
        } catch (RuntimeException exception) {
            TheSmile.LOGGER.error("[THE SMILE QA] step {} failed", step.label(), exception);
            report(step.label() + " FAILED: " + exception);
        }

        index++;
        if (index < STEPS.size()) {
            wait = STEPS.get(index).delay();
        }
    }

    // ------------------------------------------------------------------ steps

    private static void prepare(ServerWorld world, ServerPlayerEntity player) {
        world.setTimeOfDay(18000);
        world.setWeather(12000, 0, false, false);
        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, player.getBlockPos());
        player.teleport(world, top.getX() + 0.5, top.getY(), top.getZ() + 0.5, 0.0f, 0.0f);
        report("prepared at " + top.toShortString() + ", night=" + !world.isDay());
    }

    private static void summon(ServerWorld world, ServerPlayerEntity player) {
        smile = ModEntities.SMILE.create(world);
        if (smile == null) {
            report("could not create the entity");
            return;
        }
        place(world, player, 6.0);
        smile.brain().setFocus(player);
        smile.brain().forceState(world, SmileState.DECEIVE);
        world.spawnEntity(smile);
        report("summoned at " + smile.getBlockPos().toShortString());
    }

    private static void face(ServerPlayerEntity player, FaceState faceState) {
        if (smile != null) {
            smile.setFaceState(faceState);
            report("face " + faceState + " (tracked=" + smile.faceState() + ")");
        }
    }

    private static void distance(ServerWorld world, ServerPlayerEntity player) {
        place(world, player, 22.0);
        if (smile != null) {
            smile.brain().forceState(world, SmileState.DECEIVE);
        }
    }

    private static void state(ServerWorld world, ServerPlayerEntity player, SmileState smileState) {
        if (smile != null) {
            smile.brain().forceState(world, smileState);
        }
    }

    private static void hunt(ServerWorld world, ServerPlayerEntity player) {
        place(world, player, 4.5);
        if (smile != null) {
            smile.brain().forceState(world, SmileState.HUNT);
        }
    }

    private static void deceive(ServerWorld world, ServerPlayerEntity player) {
        place(world, player, 16.0);
        if (smile != null) {
            smile.brain().forceState(world, SmileState.DECEIVE);
        }
        SmileDirector.ghost(world, player, null);
    }

    private static void gone(ServerWorld world, ServerPlayerEntity player) {
        if (smile != null) {
            smile.brain().forceState(world, SmileState.RETREAT);
            smile.vanish(world);
            smile = null;
        }
        report("entity removed, alive=" + (smile != null));
    }

    private static void finish(ServerWorld world, ServerPlayerEntity player) {
        StringBuilder builder = new StringBuilder();
        for (String line : REPORT) {
            builder.append(line).append('\n');
        }
        try {
            Path path = Path.of("thesmile_qa.txt");
            Files.writeString(path, builder.toString());
            TheSmile.LOGGER.info("[THE SMILE QA] report written to {}", path.toAbsolutePath());
        } catch (Exception exception) {
            TheSmile.LOGGER.warn("[THE SMILE QA] could not write the report", exception);
        }
        shot(player, "done");
    }

    // ---------------------------------------------------------------- helpers

    private static void place(ServerWorld world, ServerPlayerEntity player, double distance) {
        if (smile == null || !smile.isAlive()) {
            return;
        }
        double x = player.getX();
        double z = player.getZ() + distance;
        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                BlockPos.ofFloored(x, player.getY(), z));
        smile.refreshPositionAndAngles(x, top.getY(), z, 180.0f, 0.0f);
        smile.setVelocity(0.0, 0.0, 0.0);
        smile.getNavigation().stop();
    }

    private static void shot(ServerPlayerEntity player, String name) {
        ServerPlayNetworking.send(player, new QaShotPayload(name));
        report("shot " + name);
    }

    private static void report(String line) {
        REPORT.add(line);
        TheSmile.LOGGER.info("[THE SMILE QA] {}", line);
    }
}
