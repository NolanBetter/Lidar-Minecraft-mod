package io.github.nolanbetter.burrow.gametest;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.screens.Screen;
import java.util.ArrayList;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.nolanbetter.burrow.Burrow;
import io.github.nolanbetter.burrow.bot.Blueprint;
import io.github.nolanbetter.burrow.bot.Bot;
import io.github.nolanbetter.burrow.bot.BuildJob;
import io.github.nolanbetter.burrow.bot.Job;
import io.github.nolanbetter.burrow.bot.MineJob;
import io.github.nolanbetter.burrow.bot.Schematics;
import io.github.nolanbetter.burrow.bot.TravelJob;
import io.github.nolanbetter.burrow.core.Ore;
import io.github.nolanbetter.burrow.core.Pos;
import io.github.nolanbetter.burrow.core.Settings.Threats;
import io.github.nolanbetter.burrow.core.Settings;
import io.github.nolanbetter.burrow.core.Settings.Waypoint;
import io.github.nolanbetter.burrow.map.WorldMap;
import io.github.nolanbetter.burrow.ui.MapScreen;
import io.github.nolanbetter.burrow.core.Shapes;
import io.github.nolanbetter.burrow.ui.BurrowScreen;
import io.github.nolanbetter.burrow.ui.Preview;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;

/**
 * Plays small scenes in a real game and checks how they end. Run with {@code ./gradlew runClientGameTest}.
 * Set the environment variable BURROW_TESTS to a comma separated list of scene names to run only those.
 */
public final class InGameTest implements FabricClientGameTest {
    private interface Scene { void play(); }

    private static final int SPEED = Integer.parseInt(System.getenv().getOrDefault("BURROW_SPEED", "60"));
    /** Ticks between progress lines. */
    private static final int TRACE = Integer.parseInt(System.getenv().getOrDefault("BURROW_TRACE", "200"));
    private static final int G = -60; // first air block above the flat world

    private ClientGameTestContext game;
    private TestServerContext server;
    private float lowest;
    private final Map<String, String> results = new LinkedHashMap<>();

    @Override
    public void runTest(ClientGameTestContext context) {
        game = context;
        Map<String, Scene> scenes = new LinkedHashMap<>();
        scenes.put("travel", this::travel);
        scenes.put("bridge", this::bridge);
        scenes.put("mine", this::mine);
        scenes.put("lava", this::lava);
        scenes.put("zombies", this::zombies);
        scenes.put("swarm", this::swarm);
        scenes.put("cave", this::cave);
        scenes.put("pit", this::pit);
        scenes.put("cornered", this::cornered);
        scenes.put("skeletons", this::skeletons);
        scenes.put("creeper", this::creeper);
        scenes.put("tunnel", this::tunnel);
        scenes.put("noShield", this::noShield);
        scenes.put("hungry", this::hungry);
        scenes.put("eatAfterBlocking", this::eatAfterBlocking);
        scenes.put("hurt", this::hurt);
        scenes.put("room", this::room);
        scenes.put("stairs", this::stairs);
        scenes.put("schematic", this::schematic);
        scenes.put("litematica", this::litematica);
        scenes.put("big", this::big);
        scenes.put("full", this::full);
        scenes.put("water", this::water);
        scenes.put("keys", this::keys);
        scenes.put("clicks", this::clicks);
        scenes.put("pvp", this::pvp);
        scenes.put("fps", this::fps);
        scenes.put("waypoints", this::waypoints);
        scenes.put("menu", this::menu);
        scenes.put("leave", this::leave); // last, because it ends the connection
        String seed = System.getenv("BURROW_WILD");
        if (seed != null) {
            if ("map".equals(System.getenv("BURROW_PLACE"))) map(seed);
            else wild(seed);
            return;
        }
        String only = System.getenv("BURROW_TESTS");
        List<String> wanted = new ArrayList<>(only == null || only.isBlank() ? List.copyOf(scenes.keySet()) : List.of(only.split(",")));
        if (wanted.remove("title") || only == null || only.isBlank()) {
            try {
                title();
                results.put("title", "ok");
            } catch (AssertionError e) {
                game.takeScreenshot("failed-title");
                results.put("title", "FAILED: " + e.getMessage());
            }
            System.out.println("SCENE title " + results.get("title"));
        }
        if (System.getenv("BURROW_SERVER") != null) {
            try (TestDedicatedServerContext w = context.worldBuilder().createServer(); TestDedicatedServerConnection c = w.connect()) {
                server = w;
                c.waitForChunksRender();
                play(scenes, wanted);
            }
        } else {
            try (TestSingleplayerContext w = context.worldBuilder().create()) {
                server = w.getServer();
                w.getConnection().waitForChunksRender();
                play(scenes, wanted);
            } catch (IllegalStateException e) {
                if (!wanted.contains("leave")) throw e; // leaving early is the point of that scene
                context.setScreen(TitleScreen::new);
            }
        }
        if (results.values().stream().anyMatch(r -> r.startsWith("FAILED"))) throw new AssertionError(results.toString());
    }

    private void play(Map<String, Scene> scenes, List<String> wanted) {
        command("tick rate " + SPEED);
        for (String name : wanted) {
            try {
                reset();
                long t = System.currentTimeMillis();
                scenes.get(name).play();
                results.put(name, "ok, " + (System.currentTimeMillis() - t) / 1000 + " s, lowest health " + lowest);
            } catch (AssertionError e) {
                if (!name.equals("leave")) {
                    game.takeScreenshot("failed-" + name);
                    game.setScreen(() -> null);
                }
                results.put(name, "FAILED: " + e.getMessage());
            }
            System.out.println("SCENE " + name + " " + results.get(name));
        }
    }

    // ---- scenes ----

    private void travel() {
        fill(6, G, -20, 6, G + 6, 20, "stone_bricks"); // a wall it may not dig through
        fill(6, G, 12, 6, G + 1, 12, "air");
        fill(14, G - 1, -20, 16, G - 1, 20, "lava");
        fill(14, G - 1, 5, 16, G - 1, 5, "stone");
        run(new TravelJob("the far side", 24, G, 0), 900);
        check(at(24, G, 0, 2.5), "did not arrive: " + where());
        unhurt();
    }

    private void bridge() {
        fill(5, G - 3, -30, 12, G - 1, 30, "air");
        fill(5, G - 3, -30, 12, G - 3, 30, "magma_block");
        give("cobblestone", 64);
        run(new TravelJob("across", 18, G + 6, 0), 1500);
        check(at(18, G + 6, 0, 2.5), "did not arrive: " + where());
        unhurt();
    }

    private void mine() {
        rock();
        ore(9, G + 3, 0, "diamond_ore");
        ore(9, G + 4, 0, "diamond_ore");
        ore(10, G + 4, 1, "diamond_ore");
        ore(14, G + 8, 6, "deepslate_iron_ore");
        ore(13, G + 1, -7, "coal_ore");
        gear();
        settings(s -> s.tunnel.set(false));
        begin(new MineJob());
        game.waitTicks(60);
        game.takeScreenshot("mining");
        until(3000);
        check(count(Items.DIAMOND) == 3, "diamonds: " + count(Items.DIAMOND));
        check(count(Items.RAW_IRON) == 1, "iron: " + count(Items.RAW_IRON));
        check(count(Items.COAL) == 1, "coal: " + count(Items.COAL));
        unhurt();
    }

    private void lava() {
        rock();
        fill(9, G, -3, 11, G + 5, 3, "lava");
        ore(14, G + 2, 0, "diamond_ore"); // behind the lava
        ore(12, G + 2, 1, "diamond_ore"); // touching it, so it has to stay
        fill(16, G + 6, -2, 17, G + 6, 2, "gravel");
        ore(17, G + 5, 0, "diamond_ore");
        gear();
        settings(s -> s.tunnel.set(false));
        run(new MineJob(), 3000);
        check(count(Items.DIAMOND) == 2, "diamonds: " + count(Items.DIAMOND));
        unhurt();
    }

    private void zombies() {
        command("time set midnight");
        gear();
        summon("zombie", 7, G, 0);
        summon("zombie", 9, G, 3);
        summon("zombie", 8, G, -3);
        begin(new TravelJob("far off", 40, G, 0));
        game.waitTicks(25);
        game.takeScreenshot("zombies");
        until(1500);
        check(at(40, G, 0, 2.5), "did not arrive: " + where());
        check(lowest > 10, "health fell to " + lowest);
    }

    /** Zombies from all sides. */
    private void swarm() {
        command("time set midnight");
        command("difficulty hard");
        gear();
        settings(s -> s.leaveAt.set(0.0));
        for (int i = 0; i < 6; i++) summon("zombie", (int) Math.round(6 * Math.cos(i * Math.PI / 3)), G, (int) Math.round(6 * Math.sin(i * Math.PI / 3)));
        run(new TravelJob("far off", 40, G, 0), 1800);
        command("difficulty normal");
        check(at(40, G, 0, 2.5), "did not arrive: " + where() + ", lowest health " + lowest);
        check(lowest > 6, "health fell to " + lowest);
    }

    /** At the bottom of a hole one block wide, with zombies dropping in from a cave above. */
    private void pit() {
        command("time set midnight");
        command("difficulty hard");
        rock();
        fill(9, G + 6, -3, 15, G + 8, 3, "air");
        fill(12, G + 3, 0, 12, G + 6, 0, "air");
        ore(16, G + 1, 0, "diamond_ore");
        gear();
        settings(s -> {
            s.leaveAt.set(0.0);
            s.tunnel.set(false);
        });
        command("tp @a 12.5 " + (G + 3) + " 0.5");
        for (int[] at : new int[][]{{10, 0}, {14, 0}, {12, 2}, {12, -2}, {10, 2}, {14, -2}}) summon("zombie", at[0], G + 6, at[1]);
        run(new MineJob(), 1800);
        command("difficulty normal");
        check(count(Items.DIAMOND) == 1, "diamonds: " + count(Items.DIAMOND) + ", lowest health " + lowest);
        check(lowest > 6, "health fell to " + lowest);
    }

    /** Nearly dead in a narrow tunnel, with zombies coming after the player. */
    private void cornered() {
        command("time set midnight");
        command("difficulty hard");
        rock();
        fill(5, G + 1, 0, 18, G + 2, 0, "air");
        gear();
        settings(s -> s.leaveAt.set(0.0));
        command("tp @a 16.5 " + (G + 1) + " 0.5");
        for (int x = 6; x < 10; x++) summon("zombie", x, G + 1, 0);
        command("damage @p 13");
        game.waitTicks(3);
        begin(new TravelJob("the other side", 40, G, 0));
        boolean[] seen = new boolean[1];
        for (int i = 0; i < 1500 && game.computeOnClient(mc -> Burrow.bot().job() != null); i++) {
            game.waitTick();
            boolean closing = game.computeOnClient(mc -> {
                lowest = Math.min(lowest, mc.player.getHealth());
                return Burrow.bot().status().startsWith("Closing");
            });
            if (closing && !seen[0]) System.out.println("  closing after " + i + " ticks" + game.computeOnClient(mc -> mobs(mc)));
            seen[0] |= closing;
            if (i == 150) game.takeScreenshot("cornered");
            if (i % 40 == 0) System.out.println("  tick " + i + " " + game.computeOnClient(mc -> Burrow.bot().describe() + mobs(mc)));
        }
        command("difficulty normal");
        check(at(40, G, 0, 2.5), "did not arrive: " + where());
        check(seen[0], "never closed the tunnel");
        check(lowest > 4, "health fell to " + lowest);
    }

    /** Zombies in a small cave with nowhere to run. */
    private void cave() {
        command("time set midnight");
        command("difficulty hard");
        rock();
        fill(9, G + 1, -3, 15, G + 3, 3, "air");
        ore(12, G + 1, 6, "diamond_ore");
        gear();
        settings(s -> {
            s.leaveAt.set(0.0);
            s.tunnel.set(false);
        });
        command("tp @a 12.5 " + (G + 1) + " 0.5");
        for (int[] at : new int[][]{{9, -3}, {15, -3}, {9, 3}, {15, 3}}) summon("zombie", at[0], G + 1, at[1]);
        run(new MineJob(), 1800);
        command("difficulty normal");
        check(count(Items.DIAMOND) == 1, "diamonds: " + count(Items.DIAMOND) + ", lowest health " + lowest);
        check(lowest > 6, "health fell to " + lowest);
    }

    private void skeletons() {
        command("time set midnight");
        gear();
        summon("skeleton", 12, G, 4);
        summon("skeleton", 12, G, -4);
        run(new TravelJob("far off", 40, G, 0), 1800);
        check(at(40, G, 0, 2.5), "did not arrive: " + where());
        check(lowest > 6, "health fell to " + lowest);
    }

    private void creeper() {
        command("time set midnight");
        gear();
        summon("creeper", 6, G, 0);
        run(new TravelJob("far off", 30, G, 0), 1500);
        check(at(30, G, 0, 2.5), "did not arrive: " + where());
        check(lowest > 10, "health fell to " + lowest);
    }

    /** A narrow tunnel with nowhere to go, on hard. */
    private void tunnel() {
        corridor();
        summon("creeper", 13, G, 0);
        summon("zombie", 16, G, 0);
        summon("creeper", 19, G, 0);
        run(new TravelJob("the end", 26, G, 0), 2500);
        check(at(26, G, 0, 2.5), "did not arrive: " + where());
        check(lowest > 12, "health fell to " + lowest);
    }

    private void noShield() {
        corridor();
        command("clear @a shield");
        summon("creeper", 13, G, 0);
        run(new TravelJob("the end", 26, G, 0), 2500);
        check(at(26, G, 0, 2.5), "did not arrive: " + where());
        check(lowest > 8, "health fell to " + lowest);
    }

    private void corridor() {
        command("difficulty hard");
        command("time set midnight");
        fill(-5, G - 1, -1, 24, G + 2, 1, "bedrock"); // no way around and nothing to dig through
        fill(-4, G, 0, 28, G + 1, 0, "air");
        gear();
    }

    private void hungry() {
        gear();
        command("effect give @a hunger 6 200 true");
        game.waitFor(mc -> mc.player.getFoodData().getFoodLevel() <= 12, 400);
        command("effect clear @a");
        run(new TravelJob("far off", 30, G, 0), 900);
        int food = game.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
        check(food >= 18, "food is " + food);
    }

    /** Has to put the shield down before it can eat. */
    private void eatAfterBlocking() {
        gear();
        command("effect give @a hunger 6 200 true");
        game.waitFor(mc -> mc.player.getFoodData().getFoodLevel() <= 14, 400);
        command("effect clear @a");
        command("time set midnight");
        summon("creeper", 6, G, 0);
        run(new TravelJob("far off", 40, G, 0), 1500);
        int food = game.computeOnClient(mc -> mc.player.getFoodData().getFoodLevel());
        check(food >= 18, "food is " + food);
        check(lowest > 10, "health fell to " + lowest);
    }

    private void hurt() {
        gear();
        command("damage @p 13");
        game.waitTicks(15);
        summon("zombie", 9, G, 0);
        run(new TravelJob("far off", 40, G, 0), 3000);
        check(at(40, G, 0, 2.5), "did not arrive: " + where());
        float hp = game.computeOnClient(mc -> mc.player.getHealth());
        check(hp >= 14, "health is " + hp);
    }

    private void room() {
        give("oak_planks", 64);
        give("oak_planks", 64);
        give("cobblestone", 32);
        Blueprint print = Blueprint.shape(Shapes.ROOM, 5, 4, 5, Blocks.OAK_PLANKS);
        begin(new BuildJob(print, new BlockPos(4, G, 0), Direction.EAST));
        game.waitTicks(120);
        game.takeScreenshot("building");
        until(1500); // a support block may end up walled in, and that must not hold it up
        game.takeScreenshot("built");
        int missing = missing(print, new BlockPos(4, G, 0), Direction.EAST);
        check(missing == 0, missing + " blocks missing of " + print.cells().size());
        unhurt();
    }

    private void stairs() {
        give("stone_bricks", 100);
        give("cobblestone", 32);
        Blueprint print = Blueprint.shape(Shapes.PYRAMID, 7, 4, 7, Blocks.STONE_BRICKS);
        run(new BuildJob(print, new BlockPos(4, G, 0), Direction.EAST), 4000);
        int missing = missing(print, new BlockPos(4, G, 0), Direction.EAST);
        check(missing == 0, missing + " blocks missing of " + print.cells().size());
        unhurt();
    }

    /** Writes the same hut in all three formats, checks they read back alike, then builds it. */
    private void schematic() {
        Map<Long, BlockState> hut = hut();
        Blueprint print = game.computeOnClient(mc -> {
            try {
                Path dir = Burrow.schematics();
                Files.createDirectories(dir);
                SchematicFiles.write(hut, dir);
                Blueprint first = null;
                for (String f : List.of("hut.nbt", "hut.schem", "hut.litematic")) {
                    Blueprint b = Schematics.load(dir.resolve(f)).blueprint();
                    check(b.cells().equals(hut), f + " reads back differently: " + b.cells().size() + " of " + hut.size() + " blocks");
                    if (first == null) first = b;
                }
                return first;
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
        for (String i : List.of("cobblestone 64", "oak_log 32", "oak_stairs 32", "iron_pickaxe", "iron_axe", "oak_door 2", "stone_slab 16", "glass 8", "torch 8", "ladder 4", "dirt 32")) command("give @a " + i);
        BlockPos at = new BlockPos(5, G, 0);
        command("gamerule random_tick_speed 300"); // grass spreads onto dirt the bot stands on, and it has to clean that up too
        run(new BuildJob(print, at, Direction.EAST), 4000);
        command("gamerule random_tick_speed 3");
        game.takeScreenshot("hut");
        String wrong = game.computeOnClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (var e : print.at(at, Direction.EAST).entrySet()) {
                BlockState have = mc.level.getBlockState(BlockPos.of(e.getKey()));
                if (!Blueprint.satisfied(e.getValue(), have, true)) out.append(e.getValue()).append(" is ").append(have).append("; ");
            }
            return out.toString();
        });
        check(wrong.isEmpty(), wrong);
        String left = game.computeOnClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (BlockPos p : BlockPos.betweenClosed(-6, G, -10, 20, G + 9, 10))
                if (!mc.level.getBlockState(p).isAir() && !print.at(at, Direction.EAST).containsKey(p.asLong())) out.append(p.toShortString()).append(' ').append(mc.level.getBlockState(p)).append("; ");
            return out.toString();
        });
        check(left.isEmpty(), "support blocks left standing: " + left);
        unhurt();
    }

    private static Map<Long, BlockState> hut() {
        Map<Long, BlockState> m = new LinkedHashMap<>();
        BlockState log = Blocks.OAK_LOG.defaultBlockState(), stone = Blocks.COBBLESTONE.defaultBlockState();
        for (int y = 0; y < 5; y++)
            for (int z = 0; z < 5; z++)
                for (int x = 0; x < 5; x++) {
                    boolean ex = x == 0 || x == 4, ez = z == 0 || z == 4;
                    BlockState b = null;
                    if (y == 0) b = stone;
                    else if (y < 4 && ex && ez) b = log;
                    else if (y == 4 && z == 0) b = Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
                    else if (y == 4 && z == 4) b = Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
                    else if (y == 4 && ex) b = log.setValue(BlockStateProperties.AXIS, Direction.Axis.Z);
                    else if (y == 4) b = Blocks.STONE_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP);
                    else if (z == 0 && x == 2 && y < 3) b = Blocks.OAK_DOOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
                            .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, y == 1 ? DoubleBlockHalf.LOWER : DoubleBlockHalf.UPPER);
                    else if ((ex || ez) && y == 2 && (x == 2 || z == 2)) b = Blocks.GLASS.defaultBlockState();
                    else if (ex || ez) b = stone;
                    else if (y == 1 && x == 1 && z == 3) b = Blocks.TORCH.defaultBlockState();
                    if (b != null) m.put(Pos.pack(x, y, z), b);
                }
        return m;
    }

    /** A file from another program that writes the real format, saved for Minecraft 1.20.1. */
    private void litematica() {
        Blueprint b = game.computeOnClient(mc -> {
            try (InputStream in = InGameTest.class.getResourceAsStream("/schematics/cabin.litematic")) {
                Path file = Burrow.schematics().resolve("cabin.litematic");
                Files.createDirectories(file.getParent());
                Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
                Schematics.Loaded l = Schematics.load(file);
                check(l.unknown().isEmpty(), "unknown: " + l.unknown());
                return l.blueprint();
            } catch (IOException e) {
                throw new AssertionError(e.getMessage(), e);
            }
        });
        check(b.cells().size() == 25 + 25 + 32 + 1 + 3, "blocks: " + b.cells().size());
        check(b.cells().get(Pos.pack(0, 1, 0)) == Blocks.OAK_LOG.defaultBlockState(), "log is " + b.cells().get(Pos.pack(0, 1, 0)));
        check(b.cells().get(Pos.pack(2, 1, 0)).getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.NORTH, "the stairs lost their direction");
        check(b.cells().get(Pos.pack(2, 2, 2)).is(Blocks.IRON_CHAIN), "renamed chain is " + b.cells().get(Pos.pack(2, 2, 2)));
        check(b.cells().get(Pos.pack(7, 1, 2)).is(Blocks.SHORT_GRASS), "renamed grass is " + b.cells().get(Pos.pack(7, 1, 2)));
        check(b.cells().get(Pos.pack(8, 0, 3)).is(Blocks.GRASS_BLOCK), "the second part is in the wrong place");
    }

    /** A schematic of 100,000 blocks may not make the game stutter. */
    private void big() {
        Map<Long, BlockState> cells = new LinkedHashMap<>();
        for (int y = 0; y < 40; y++) for (int z = 0; z < 50; z++) for (int x = 0; x < 50; x++) cells.put(Pos.pack(x, y, z), Blocks.STONE_BRICKS.defaultBlockState());
        Blueprint print = new Blueprint("Castle", cells, true, 50);
        give("stone_bricks", 64);
        game.runOnClient(mc -> Burrow.preview(new Preview(print, 0)));
        double[] worst = new double[3];
        for (int i = 0; i < 40; i++) {
            game.getInput().lookAt(-90 + i % 20 * 2, 20);
            game.waitTick();
            game.runOnClient(mc -> {
                Preview fresh = new Preview(print, 0);
                long t = System.nanoTime();
                fresh.tick(mc);
                worst[0] = Math.max(worst[0], (System.nanoTime() - t) / 1e6);
                worst[2] += mc.getFrameTimeNs() / 1e6 / 40;
            });
        }
        game.takeScreenshot("big-preview");
        BuildJob job = game.computeOnClient(mc -> Burrow.preview().confirm());
        game.runOnClient(mc -> Burrow.preview(null));
        begin(job);
        for (int i = 0; i < 300; i++) {
            game.waitTick();
            game.runOnClient(mc -> {
                long t = System.nanoTime();
                Burrow.bot().tick();
                worst[1] = Math.max(worst[1], (System.nanoTime() - t) / 1e6);
            });
        }
        game.takeScreenshot("big-build");
        int placed = 64 - count(Items.STONE_BRICKS);
        game.runOnClient(mc -> Burrow.bot().stop("Stopped"));
        System.out.printf("  big: preview tick %.1f ms, bot tick %.1f ms at worst, frame %.1f ms, %d placed%n", worst[0], worst[1], worst[2], placed);
        check(placed > 10, "placed only " + placed);
        check(worst[0] < 15 && worst[1] < 40, "too slow");
    }

    private void full() {
        rock();
        ore(9, G + 1, 0, "diamond_ore");
        gear();
        command("item replace entity @a hotbar.6 with dirt 64");
        for (int i = 0; i < 27; i++) if (i != 3) command("item replace entity @a inventory." + i + " with " + (i < 20 ? "cobblestone 64" : "granite 64"));
        command("item replace entity @a hotbar.7 with granite 64");
        command("item replace entity @a hotbar.8 with granite 64");
        settings(s -> s.tunnel.set(false));
        run(new MineJob(), 2500);
        check(count(Items.DIAMOND) == 1, "diamonds: " + count(Items.DIAMOND));
        check(count(Items.COBBLESTONE) >= 64, "threw out all the cobblestone");
        unhurt();
    }

    private void water() {
        fill(6, G - 4, -31, 20, G - 1, 31, "water");
        gear();
        run(new TravelJob("over the lake", 26, G, 0), 1500);
        check(at(26, G, 0, 2.5), "did not arrive: " + where());
        unhurt();
    }

    private void keys() {
        rock();
        ore(20, G + 3, 0, "diamond_ore");
        gear();
        game.getInput().pressKey(Burrow.menuKey);
        game.waitTicks(3);
        check(game.computeOnClient(mc -> mc.gui.screen() instanceof BurrowScreen), "the menu did not open");
        game.getInput().pressKey(Burrow.menuKey);
        game.waitTicks(3);
        check(game.computeOnClient(mc -> mc.gui.screen() == null), "the menu did not close");
        game.getInput().pressKey(Burrow.toggleKey);
        game.waitTicks(20);
        check(game.computeOnClient(mc -> Burrow.bot().working()), "did not start");
        game.getInput().holdKeyFor(o -> o.keyDown, 5);
        game.waitTicks(3);
        check(game.computeOnClient(mc -> Burrow.bot().paused()), "did not pause when the player moved");
        double x = game.computeOnClient(mc -> mc.player.getX());
        game.getInput().holdKeyFor(o -> o.keyDown, 10);
        check(game.computeOnClient(mc -> mc.player.getX()) < x - 0.3, "the player has no control while paused");
        game.getInput().pressKey(Burrow.toggleKey);
        game.waitTicks(10);
        check(game.computeOnClient(mc -> Burrow.bot().working()), "did not carry on");
        game.getInput().pressKey(Burrow.stopKey);
        game.waitTicks(3);
        check(game.computeOnClient(mc -> Burrow.bot().job() == null), "did not stop");
        double z = game.computeOnClient(mc -> mc.player.getX());
        game.getInput().holdKeyFor(o -> o.keyDown, 10);
        check(game.computeOnClient(mc -> mc.player.getX()) < z - 0.3, "the player has no control after stopping");
    }

    /** The helpers that used to be a mod of their own. */
    private void pvp() {
        command("item replace entity @a hotbar.0 with respawn_anchor 4");
        command("item replace entity @a hotbar.1 with glowstone 4");
        command("item replace entity @a hotbar.2 with diamond_sword");
        command("item replace entity @a hotbar.3 with cooked_beef 4");
        command("item replace entity @a hotbar.4 with totem_of_undying");
        command("item replace entity @a hotbar.5 with end_crystal");
        command("item replace entity @a hotbar.6 with shield");
        command("item replace entity @a weapon.offhand with totem_of_undying");
        game.waitTicks(5);

        hold(0);
        game.getInput().lookAt(new BlockPos(2, G - 1, 0));
        game.waitTicks(2);
        game.getInput().holdKeyFor(o -> o.keyUse, 2);
        game.waitTicks(5);
        check(held() == 1, "slot after placing an anchor: " + held());
        game.getInput().holdKeyFor(o -> o.keyUse, 2);
        game.waitTicks(5);
        check(held() == 0, "slot after charging it: " + held());
        server.runOnServer(s -> check(s.overworld().getBlockState(new BlockPos(2, G, 0)).getValue(RespawnAnchorBlock.CHARGE) == 1, "the anchor has no charge"));
        fill(2, G, 0, 2, G, 0, "air");

        hold(5);
        game.runOnClient(mc -> {
            mc.gameMode.attack(mc.player, friend(mc));
            check(mc.player.getInventory().getSelectedSlot() == 2, "no sword after the first hit");
        });
        game.waitTicks(3);
        game.runOnClient(mc -> mc.gameMode.attack(mc.player, friend(mc)));
        check(held() == 5, "slot after the second hit: " + held());

        // Popping the totem leaves one heart or so, which asks for food first and for the next totem a second later.
        game.waitTicks(3);
        command("damage @p 40");
        game.waitTicks(5);
        check(held() == 3, "no food in hand after getting hurt: " + held());
        game.waitTicks(30);
        check(held() == 4, "the next totem was not picked: " + held());
        game.getInput().lookAt(0, -60);
        game.waitTicks(2);
        game.getInput().holdKeyFor(o -> o.keyUse, 2);
        game.waitTicks(8);
        check(game.computeOnClient(mc -> mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)), "right-clicking the totem did not equip it");
        check(held() == 5, "the old slot did not come back: " + held());

        // In the inventory: the left button picks the totem up, the right one equips it.
        command("item replace entity @a weapon.offhand with air");
        command("item replace entity @a inventory.4 with totem_of_undying");
        command("effect give @a instant_health 1 5");
        game.waitTicks(30);
        game.getInput().pressKey(o -> o.keyInventory);
        game.waitTicks(5);
        clickTotem(InputConstants.MOUSE_BUTTON_LEFT);
        check(game.computeOnClient(mc -> mc.player.containerMenu.getCarried().is(Items.TOTEM_OF_UNDYING)), "a left click should pick the totem up as usual");
        clickTotem(InputConstants.MOUSE_BUTTON_LEFT);
        clickTotem(InputConstants.MOUSE_BUTTON_RIGHT);
        game.waitTicks(5);
        check(game.computeOnClient(mc -> mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)), "a right click did not equip the totem");
        game.setScreen(() -> null);
        lowest = 20;
    }

    /** Another player that only this client knows about. */
    private static RemotePlayer friend(Minecraft mc) {
        RemotePlayer p = new RemotePlayer(mc.level, new GameProfile(UUID.randomUUID(), "Friend"));
        p.setId(1_000_000);
        return p;
    }

    private int held() { return game.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot()); }

    private void hold(int slot) {
        game.getInput().pressKey(o -> o.keyHotbarSlots[slot]);
        game.waitTicks(3);
    }

    /** Clicks the fifth slot of the main inventory. */
    private void clickTotem(int button) {
        double[] at = game.computeOnClient(mc -> {
            double scale = mc.getWindow().getGuiScale();
            int left = (mc.gui.screen().width - 176) / 2, top = (mc.gui.screen().height - 166) / 2;
            return new double[]{(left + 8 + 4 * 18 + 8) * scale, (top + 84 + 8) * scale};
        });
        game.getInput().setCursorPos(at[0], at[1]);
        game.waitTicks(2);
        game.getInput().pressMouse(button);
        game.waitTicks(30); // or the next one counts as a double click
    }

    /** Changes settings with the real mouse, so it notices when the game numbers its buttons differently. */
    private void clicks() {
        Settings all = Burrow.settings();
        game.setScreen(() -> new BurrowScreen("Movement"));
        game.waitTicks(15);
        mouse(all.sprint, InputConstants.MOUSE_BUTTON_LEFT);
        check(!all.sprint.on(), "a left click did not switch it off");
        mouse(all.sprint, InputConstants.MOUSE_BUTTON_LEFT);
        check(all.sprint.on(), "a left click did not switch it on");
        mouse(all.parkour, InputConstants.MOUSE_BUTTON_LEFT);
        mouse(all.parkour, InputConstants.MOUSE_BUTTON_RIGHT);
        check(all.parkour.on(), "a right click did not reset it");
        game.setScreen(() -> new BurrowScreen("Safety"));
        game.waitTicks(15);
        mouse(all.lavaCare, InputConstants.MOUSE_BUTTON_LEFT);
        check(all.lavaCare.num() > 30, "the slider is at " + all.lavaCare.num());
        mouse(all.lavaCare, InputConstants.MOUSE_BUTTON_RIGHT);
        check(all.lavaCare.num() == all.lavaCare.initial, "a right click did not reset the slider");
        game.setScreen(() -> new BurrowScreen("Mobs"));
        game.waitTicks(15);
        mouse(all.threats, InputConstants.MOUSE_BUTTON_LEFT);
        check(all.threats.get() == Threats.HUNT, "a left click did not change the choice");
        mouse(all.threats, InputConstants.MOUSE_BUTTON_RIGHT);
        game.setScreen(() -> null);
        lowest = 20;
    }

    /** Clicks near the right end of a setting on the open page. */
    private void mouse(Settings.Setting<?> setting, int button) { click(game.computeOnClient(mc -> ((BurrowScreen) mc.gui.screen()).find(setting)), button); }

    private void click(int[] at, int button) {
        check(at != null, "it is not in view");
        clickAt(new double[]{at[0], at[1]}, button);
    }

    private void clickAt(double[] at, int button) {
        double scale = game.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        game.getInput().setCursorPos(at[0] * scale, at[1] * scale);
        game.waitTick();
        game.getInput().pressMouse(button);
        game.waitTicks(2);
    }

    private void leave() {
        gear();
        begin(new TravelJob("far off", 40, G, 0));
        game.waitTicks(10);
        command("damage @p 17");
        game.waitFor(mc -> mc.level == null, 100);
        game.waitTicks(5);
        game.takeScreenshot("left");
        check(game.computeOnClient(mc -> mc.gui.screen() instanceof DisconnectedScreen), "no explanation on screen");
        System.out.println("SCENE leave got out");
    }

    /** Before any world is loaded: opens the settings the way Mod Menu does, or directly if it isn't there. */
    private void title() {
        Settings all = Burrow.settings();
        game.setScreen(() -> new BurrowScreen("Mine")); // the last page used while playing is remembered
        game.waitTicks(2);
        boolean list = FabricLoader.getInstance().isModLoaded("modmenu");
        game.setScreen(() -> list ? modList() : new TitleScreen());
        game.waitTicks(20);
        Screen before = game.computeOnClient(mc -> mc.gui.screen());
        if (list) {
            game.getInput().setCursorPos(60, 130);
            game.waitTicks(3);
            game.takeScreenshot("mod-menu");
            game.runOnClient(mc -> {
                try {
                    check((boolean) before.getClass().getMethod("getModHasConfigScreen", String.class).invoke(before, "burrow"), "Mod Menu offers no settings for Burrow");
                    before.getClass().getMethod("safelyOpenConfigScreen", String.class).invoke(before, "burrow");
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        } else {
            game.setScreen(() -> new BurrowScreen(before));
        }
        game.waitTicks(12);
        check(game.computeOnClient(mc -> mc.gui.screen() instanceof BurrowScreen && mc.player == null), "the settings did not open");
        game.takeScreenshot("title-mining");
        mouse(all.xray, InputConstants.MOUSE_BUTTON_LEFT);
        check(!all.xray.on(), "a click did not switch it off");
        game.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        for (int i = 0; i < 9; i++) game.takeScreenshot("switch-" + i); // on its way back on
        check(all.xray.on(), "a click did not switch it on");
        mouse(all.xray, InputConstants.MOUSE_BUTTON_LEFT);
        for (String page : all.groups.keySet()) {
            game.runOnClient(mc -> {
                BurrowScreen b = (BurrowScreen) mc.gui.screen();
                int[] at = b.tab(page);
                b.mouseClicked(new MouseButtonEvent(at[0], at[1], new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
            });
            game.waitTicks(6);
            if (page.equals("Display") || page.equals("Updates")) game.takeScreenshot("title-" + page.toLowerCase());
        }
        game.getInput().pressKey(InputConstants.KEY_ESCAPE);
        game.waitTicks(3);
        check(game.computeOnClient(mc -> mc.gui.screen() == before), "Escape did not go back");
        Settings saved = new Settings();
        try {
            saved.load(FabricLoader.getInstance().getConfigDir().resolve("burrow.json"));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        check(!saved.xray.on(), "the change was not saved");
        all.xray.reset();
        game.setScreen(TitleScreen::new);
        game.waitTicks(5);
    }

    private static Screen modList() {
        try {
            return (Screen) Class.forName("com.terraformersmc.modmenu.gui.ModsScreen").getConstructor(Screen.class).newInstance(new TitleScreen());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private Waypoint saved(String name) { return Burrow.settings().waypoints.stream().filter(p -> p.name().equals(name)).findFirst().orElse(null); }

    private void clickMap(int x, int z) { clickAt(game.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).find(x, z)), InputConstants.MOUSE_BUTTON_LEFT); }

    private void clickMap(String button) {
        int[] at = game.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).find(button));
        check(at != null, "the map has no button " + button);
        click(at, InputConstants.MOUSE_BUTTON_LEFT);
    }

    private void clickPlace(String name, String button) {
        int[] at = null;
        for (int i = 0; i < 6 && at == null; i++) {
            at = game.computeOnClient(mc -> ((BurrowScreen) mc.gui.screen()).find(name, button));
            if (at == null) game.getInput().scroll(-1);
            game.waitTicks(at == null ? 6 : 0);
        }
        check(at != null, "no " + button + " for " + name);
        click(at, InputConstants.MOUSE_BUTTON_LEFT);
    }

    private void clickButton(String text) {
        int[] at = game.computeOnClient(mc -> ((BurrowScreen) mc.gui.screen()).button(text));
        check(at != null, "no button " + text);
        click(at, InputConstants.MOUSE_BUTTON_LEFT);
    }

    private void type(String text, int delete) {
        for (int i = 0; i < delete; i++) game.getInput().pressKey(InputConstants.KEY_BACKSPACE);
        game.getInput().typeChars(text);
        game.waitTicks(2);
    }

    private boolean onMap() { return game.computeOnClient(mc -> mc.gui.screen() instanceof MapScreen); }

    /** Everything about waypoints, only with left clicks and the keyboard. */
    private void waypoints() {
        Settings all = Burrow.settings();
        all.waypoints.clear();
        fill(30, G, 20, 34, G + 8, 24, "red_concrete");
        fill(-30, G - 1, -30, -10, G - 1, -10, "water");
        game.waitTicks(80);
        game.getInput().pressKey(InputConstants.KEY_U);
        game.waitTicks(10);
        check(onMap(), "the key did not open the map");

        clickMap(20, 30);
        game.takeScreenshot("wp-spot");
        clickMap("Save waypoint");
        game.waitTicks(5);
        type("Home", 0);
        game.takeScreenshot("wp-new");
        game.getInput().pressKey(InputConstants.KEY_RETURN);
        game.waitTicks(5);
        check(onMap(), "saving did not go back to the map");
        Waypoint home = saved("Home");
        check(home != null && home.x() == 20 && home.y() == G && home.z() == 30, "saved " + home);
        check(home.map() && home.marker(), "a new one should be shown everywhere");

        clickMap(20, 30);
        game.takeScreenshot("wp-card");
        clickMap("Edit");
        game.waitTicks(3);
        type("Base", 4);
        clickButton("Here");
        clickButton("Save");
        game.waitTicks(3);
        check(saved("Home") == null && saved("Base") != null && saved("Base").x() == 0, "changed to " + all.waypoints);
        check(all.waypoints.size() == 1, "changing it made another one");

        clickMap(0, 0);
        clickMap("Hide");
        check(!saved("Base").map() && saved("Base").marker(), "Hide should only hide it on the map");
        clickMap("Waypoints");
        game.waitTicks(3);
        clickButton("Type in the coordinates");
        game.waitTicks(3);
        type("Tower", 0);
        for (String v : List.of("32", String.valueOf(G + 9), "22")) {
            game.getInput().pressKey(InputConstants.KEY_TAB);
            game.waitTick();
            type(v, 6);
        }
        clickButton("Save");
        game.waitTicks(3);
        check(onMap(), "saving did not go back to the map");
        check(saved("Tower") != null && saved("Tower").x() == 32 && saved("Tower").y() == G + 9 && saved("Tower").z() == 22, "typed in " + all.waypoints);

        // One from before 1.3, and one in another dimension.
        String level = game.computeOnClient(mc -> mc.getSingleplayerServer() == null ? "" : mc.getSingleplayerServer().getWorldData().getLevelName());
        String old = level.isEmpty() ? Burrow.bot().worldId() : "world:" + level;
        all.waypoints.add(new Waypoint("Old mine", old, "minecraft:overworld", 18, G, 0));
        all.waypoints.add(new Waypoint("Fortress", Burrow.bot().worldId(), "minecraft:the_nether", 120, 64, -80));
        all.waypoints.add(new Waypoint("Elsewhere", "server:example", "minecraft:overworld", 1, 64, 1));
        clickMap("Waypoints");
        game.waitTicks(10);
        game.takeScreenshot("wp-list");
        check(game.computeOnClient(mc -> Burrow.bot().waypoints().size()) == 4, "the list shows the wrong ones");
        clickPlace("Base", "Map");
        check(saved("Base").map(), "Map did not show it again");
        clickPlace("Base", "World");
        check(!saved("Base").marker(), "World did not switch the marker off");
        clickPlace("Old mine", "x");
        check(saved("Old mine") != null, "one click already deleted it");
        clickPlace("Old mine", "x");
        check(saved("Old mine") == null, "it was not deleted");
        game.getInput().pressKey(InputConstants.KEY_ESCAPE);
        game.waitTicks(10);
        check(onMap(), "Escape did not go back to the map");
        game.getInput().setCursorPos(700, 200);
        game.waitTicks(3);
        game.takeScreenshot("wp-map");
        Settings disk = new Settings();
        try {
            disk.load(FabricLoader.getInstance().getConfigDir().resolve("burrow.json"));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        check(disk.waypoints.equals(all.waypoints), "the file has " + disk.waypoints);

        // Dragging moves the map and doesn't pick anything, scrolling zooms.
        double[] was = game.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).find(0, 0));
        game.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        game.getInput().moveCursor(-90, 60);
        game.waitTicks(2);
        game.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        game.waitTicks(4);
        double[] now = game.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).find(0, 0));
        double scale = game.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        check(Math.abs(now[0] - was[0] + 90 / scale) <= 2 && Math.abs(now[1] - was[1] - 60 / scale) <= 2, "dragged from " + was[0] + " " + was[1] + " to " + now[0] + " " + now[1]);
        check(game.computeOnClient(mc -> ((MapScreen) mc.gui.screen()).find("Go")) == null, "dragging picked a spot");
        game.getInput().scroll(4);
        game.waitTicks(20);
        game.takeScreenshot("wp-close");
        clickMap("Find me");
        game.waitTicks(20);

        clickMap(8, 0);
        clickMap("Go");
        check(game.computeOnClient(mc -> mc.gui.screen() == null && Burrow.bot().job() instanceof TravelJob), "Go did not start");
        until(600);
        check(at(8, G, 0, 1.5), "did not arrive: " + where());

        // Signs in the world: Tower is marked, Base isn't.
        game.runOnClient(mc -> mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new Vec3(32.5, G + 9, 22.5)));
        game.waitTicks(5);
        game.takeScreenshot("wp-world");
        all.markers.set(false);
        game.waitTicks(3);
        game.takeScreenshot("wp-world-off");
        all.waypoints.clear();
        lowest = 20;
    }

    /** The map of a normal world: near, far, in the Nether, and after coming back. */
    private void map(String seed) {
        net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave save;
        try (TestSingleplayerContext w = game.worldBuilder().setUseConsistentSettings(false).adjustSettings(ui -> {
            ui.setSeed(seed);
            ui.setAllowCommands(true);
        }).create()) {
            save = w.getWorldSave();
            server = w.getServer();
            command("gamemode spectator @a");
            command("time set 1000");
            BlockPos from = game.computeOnClient(mc -> mc.player.blockPosition());
            for (int i = 0; i < 4; i++) {
                command("tp @a " + (from.getX() + i * 110) + " 130 " + (from.getZ() + i % 2 * 120));
                w.getConnection().waitForChunksRender();
                game.waitTicks(20);
            }
            game.runOnClient(mc -> Burrow.settings().waypoints.addAll(List.of(
                    new Waypoint("Home", Burrow.bot().worldId(), "minecraft:overworld", from.getX(), 80, from.getZ(), Settings.COLORS[0], true, true),
                    new Waypoint("Village", Burrow.bot().worldId(), "minecraft:overworld", from.getX() + 230, 70, from.getZ() + 60, Settings.COLORS[4], true, true),
                    new Waypoint("Cave", Burrow.bot().worldId(), "minecraft:overworld", from.getX() + 330, 20, from.getZ() + 150, Settings.COLORS[6], true, true))));
            game.runOnClient(mc -> mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, new Vec3(from.getX(), 60, from.getZ())));
            game.waitTicks(5);
            game.takeScreenshot("map-world");
            game.getInput().pressKey(InputConstants.KEY_U);
            game.waitTicks(20);
            game.takeScreenshot("map-near");
            for (int i = 0; i < 3; i++) game.getInput().scroll(-2);
            game.waitTicks(30);
            game.takeScreenshot("map-far");
            for (int i = 0; i < 6; i++) game.getInput().scroll(2);
            game.waitTicks(30);
            game.takeScreenshot("map-close");
            for (int i = 0; i < 3; i++) game.getInput().scroll(-2);
            game.setScreen(() -> null);
            command("execute in minecraft:the_nether run tp @a 0 90 0");
            game.waitTicks(20);
            w.getConnection().waitForChunksRender();
            game.waitTicks(40);
            game.getInput().pressKey(InputConstants.KEY_U);
            game.waitTicks(20);
            game.takeScreenshot("map-nether");
            game.setScreen(() -> null);
            command("execute in minecraft:overworld run tp @a " + (from.getX() + 330) + " 130 " + from.getZ());
            game.waitTicks(40);
        }
        try (TestSingleplayerContext w = save.open()) {
            game.waitTicks(40);
            game.getInput().pressKey(InputConstants.KEY_U);
            game.waitTicks(20);
            game.takeScreenshot("map-again");
            int seen = game.computeOnClient(mc -> {
                int n = 0;
                for (int x = 0; x < 500; x += 4) for (int z = -100; z < 220; z += 4) if (WorldMap.current().height(mc.player.getBlockX() - 330 + x, mc.player.getBlockZ() + z) != null) n++;
                return n;
            });
            System.out.println("SCENE map " + (seen > 3000 ? "ok" : "FAILED") + ", " + seen + " of 10000 looked at are known after coming back");
        }
    }

    /** Puts the counter in every spot by clicking, once alone and once with everything else that can be in the way. */
    private void fps() {
        Settings all = Burrow.settings();
        for (boolean busy : new boolean[]{false, true}) {
            if (busy) {
                for (String e : List.of("speed", "strength", "poison")) command("effect give @a " + e + " 60 0");
                for (int i = 1; i < 3; i++) {
                    command("bossbar add burrow:test" + i + " \"Boss " + i + "\"");
                    command("bossbar set burrow:test" + i + " players @a");
                }
                begin(new TravelJob("far off", 400, G, 0));
            }
            for (Settings.Spot spot : Settings.Spot.values()) {
                game.setScreen(() -> new BurrowScreen("Display"));
                game.waitTicks(4);
                click(game.computeOnClient(mc -> ((BurrowScreen) mc.gui.screen()).find(spot)), InputConstants.MOUSE_BUTTON_LEFT);
                check(all.fpsSpot.get() == spot, "clicked " + spot + " but got " + all.fpsSpot.get());
                if (!busy && spot == Settings.Spot.BOTTOM_LEFT) {
                    game.waitTicks(15);
                    game.takeScreenshot("fps-menu");
                }
                game.setScreen(() -> null);
                if (spot.row != 1 && busy) all.hudCorner.set(Settings.Corner.values()[(spot.row == 0 ? 0 : 2) + (spot.col == 2 ? 1 : 0)]);
                game.waitTicks(4);
                game.takeScreenshot("fps-" + (busy ? "busy-" : "") + spot.name().toLowerCase().replace('_', '-'));
            }
        }
        for (int i = 1; i < 3; i++) command("bossbar remove burrow:test" + i);
        Burrow.bot().stop("done");
        all.fpsSpot.reset();
        all.hudCorner.reset();
        lowest = 20;
    }

    private void menu() {
        rock();
        ore(9, G + 3, 0, "diamond_ore");
        ore(12, G + 5, 3, "iron_ore");
        ore(13, G + 1, -7, "coal_ore");
        gear();
        give("oak_planks", 64);
        give("stone_bricks", 40);
        game.waitTicks(40);
        for (String page : List.of("Mine", "Go to", "Build", "Waypoints", "Mining", "Movement", "Safety", "Mobs", "Food & tools", "Building", "PvP", "Display", "Updates")) {
            game.setScreen(() -> new BurrowScreen(page));
            game.runOnClient(mc -> mc.gui.toastManager().clear());
            game.waitTicks(12);
            game.takeScreenshot("menu-" + page.toLowerCase().replaceAll("[^a-z]+", "-"));
        }
        game.setScreen(() -> null);
        lowest = 20;
    }

    /**
     * Leaves it mining by itself in a normal world, monsters and all. BURROW_WILD is the seed, BURROW_TICKS how long,
     * and BURROW_PLACE where: surface, deep, nether, or trip for a long walk instead of mining.
     */
    private void wild(String seed) {
        int ticks = Integer.parseInt(System.getenv().getOrDefault("BURROW_TICKS", "6000"));
        try (TestSingleplayerContext w = game.worldBuilder().setUseConsistentSettings(false).adjustSettings(ui -> {
            ui.setSeed(seed);
            ui.setAllowCommands(true);
        }).create()) {
            server = w.getServer();
            w.getConnection().waitForChunksRender();
            command("tick rate " + SPEED);
            command("difficulty hard");
            command("time set 12000");
            gear();
            String place = System.getenv().getOrDefault("BURROW_PLACE", "surface");
            if (place.equals("deep") || place.equals("nether")) {
                boolean nether = place.equals("nether");
                String in = "execute in minecraft:" + (nether ? "the_nether" : "overworld") + " run ";
                int y = nether ? 40 : -45;
                command(in + "forceload add 0 0");
                command(in + "fill -1 " + (y - 1) + " -1 2 " + (y - 1) + " 2 " + (nether ? "netherrack" : "deepslate"));
                command(in + "fill -1 " + y + " -1 2 " + (y + 2) + " 2 air");
                command("gamemode creative @a"); // nothing may happen before the bot is in charge
                command(in + "tp @a 0.5 " + y + " 0.5");
                game.waitTicks(100);
                command("gamemode survival @a");
                settings(s -> {
                    s.ores.clear();
                    s.ores.addAll(nether ? List.of(Ore.DEBRIS, Ore.QUARTZ, Ore.NETHER_GOLD) : List.of(Ore.DIAMOND, Ore.GOLD, Ore.REDSTONE));
                });
            }
            lowest = 20;
            if (place.equals("trip")) {
                command("time set 1000");
                BlockPos from = game.computeOnClient(mc -> mc.player.blockPosition());
                begin(new TravelJob("a far place", from.getX() + 300, null, from.getZ() + 120));
            } else {
                begin(new MineJob());
            }
            String last = "";
            for (int i = 1; i <= ticks; i++) {
                game.waitTick();
                String now = game.computeOnClient(mc -> {
                    if (mc.player == null) return "gone";
                    lowest = Math.min(lowest, mc.player.getHealth());
                    Bot b = Burrow.bot();
                    return b.job() == null ? "ended" : b.paused() ? "paused" : b.status();
                });
                if (i % 400 == 0) {
                    System.out.println("  wild " + i + " " + where() + " " + game.computeOnClient(mc -> Burrow.bot().job() == null ? "" : Burrow.bot().job().counts().toString()));
                    game.takeScreenshot("wild-" + i);
                }
                if (i % TRACE == 0) System.out.println("  tick " + i + " " + game.computeOnClient(mc -> Burrow.bot().describe() + mobs(mc)));
                last = now;
                if (now.equals("gone") || now.equals("ended") || now.equals("paused")) {
                    game.takeScreenshot("wild-end");
                    break;
                }
            }
            System.out.println("SCENE wild " + place + " " + seed + ": " + last + ", lowest health " + lowest + ", " + where());
        }
    }

    // ---- helpers ----

    /** The hostile mobs next to the player and how far off they are in each direction. */
    private static String mobs(Minecraft mc) {
        if (mc.player == null) return "";
        StringBuilder out = new StringBuilder(" | shield " + mc.player.isBlocking() + " strength " + Math.round(mc.player.getAttackStrengthScale(0.5F) * 100) + " |");
        for (var e : Burrow.bot().guardian.hostiles())
            if (e.distanceTo(mc.player) < 6) out.append(String.format(java.util.Locale.ROOT, " %s%s %.1f %.1f %.1f %s,", e == Burrow.bot().guardian.target() ? "*" : "", e.getName().getString(),
                    e.getX() - mc.player.getX(), e.getY() - mc.player.getY(), e.getZ() - mc.player.getZ(), mc.player.hasLineOfSight(e) ? Math.round(e.getHealth()) + "hp" : "hidden"));
        return out.toString();
    }

    private void reset() {
        game.runOnClient(mc -> {
            Burrow.bot().stop("Next scene");
            for (var list : Burrow.settings().groups.values()) for (var s : list) s.reset();
            Burrow.settings().threats.set(Threats.AVOID);
            Burrow.settings().ores.clear();
            Burrow.settings().ores.addAll(List.of(Ore.DIAMOND, Ore.IRON, Ore.GOLD, Ore.COAL));
        });
        command("kill @e[type=!player]");
        command("effect clear @a");
        command("clear @a");
        command("gamerule show_advancement_messages false");
        command("gamemode survival @a");
        command("time set noon");
        command("difficulty normal");
        for (int x = -32; x < 64; x += 32) {
            fill(x, G, -32, x + 31, G + 15, -1, "air");
            fill(x, G, 0, x + 31, G + 15, 31, "air");
            fill(x, G - 4, -32, x + 31, G - 2, 31, "dirt");
            fill(x, G - 1, -32, x + 31, G - 1, 31, "grass_block");
        }
        command("kill @e[type=!player]");
        command("tp @a 0.5 " + G + " 0.5 -90 10");
        command("effect give @a instant_health 1 10 true");
        command("effect give @a saturation 1 10 true");
        game.waitTicks(15);
        lowest = 20;
    }

    private void rock() { fill(4, G, -12, 24, G + 12, 12, "stone"); }

    private void gear() {
        command("item replace entity @a hotbar.0 with diamond_pickaxe");
        command("item replace entity @a hotbar.1 with diamond_sword");
        command("item replace entity @a hotbar.2 with cooked_beef 32");
        command("item replace entity @a hotbar.3 with cobblestone 64");
        command("item replace entity @a hotbar.4 with torch 32");
        command("item replace entity @a hotbar.5 with diamond_shovel");
        command("item replace entity @a inventory.3 with shield");
        for (String[] a : new String[][]{{"head", "helmet"}, {"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}})
            command("item replace entity @a armor." + a[0] + " with iron_" + a[1]);
        game.waitTicks(3);
    }

    private void settings(java.util.function.Consumer<Settings> change) { game.runOnClient(mc -> change.accept(Burrow.settings())); }

    private void run(Job job, int ticks) {
        begin(job);
        until(ticks);
    }

    private void begin(Job job) { game.runOnClient(mc -> Burrow.bot().start(job)); }

    /** Waits for the job to end and keeps track of the lowest health on the way. */
    private void until(int ticks) {
        for (int i = 0; i < ticks; i++) {
            game.waitTick();
            boolean busy = game.computeOnClient(mc -> {
                if (mc.player == null) return false;
                lowest = Math.min(lowest, mc.player.getHealth());
                Bot b = Burrow.bot();
                return b.job() != null && !b.paused();
            });
            if (!busy) return;
            if (i % TRACE == TRACE - 1) System.out.println("  tick " + i + " " + game.computeOnClient(mc -> Burrow.bot().describe()));
        }
        throw new AssertionError("still going after " + ticks + " ticks: " + where());
    }

    private String where() {
        return game.computeOnClient(mc -> mc.player == null ? "no player" : mc.player.position() + ", " + Burrow.bot().status() + ", health "
                + mc.player.getHealth() + ", last: " + (Burrow.bot().events().isEmpty() ? "" : Burrow.bot().events().getFirst().text()));
    }

    private boolean at(double x, double y, double z, double within) {
        return game.computeOnClient(mc -> mc.player.position().distanceTo(new Vec3(x + 0.5, y, z + 0.5)) <= within);
    }

    private int count(Item item) { return game.computeOnClient(mc -> mc.player.getInventory().countItem(item)); }

    private int missing(Blueprint print, BlockPos at, Direction facing) {
        return game.computeOnClient((Minecraft mc) -> {
            int n = 0;
            for (var e : print.at(at, facing).entrySet())
                if (mc.level.getBlockState(BlockPos.of(e.getKey())).getBlock() != e.getValue().getBlock()) n++;
            return n;
        });
    }

    private void unhurt() { check(lowest >= 20, "health fell to " + lowest); }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

    private void command(String c) { server.runCommand(c); }

    private void give(String item, int n) { command("give @a " + item + " " + n); }

    private void summon(String mob, int x, int y, int z) { command("summon " + mob + " " + x + " " + y + " " + z + " {PersistenceRequired:1b}"); }

    private void ore(int x, int y, int z, String block) { command("setblock " + x + " " + y + " " + z + " " + block); }

    private void fill(int x, int y, int z, int x2, int y2, int z2, String block) {
        command("fill " + x + " " + y + " " + z + " " + x2 + " " + y2 + " " + z2 + " " + block);
    }
}
