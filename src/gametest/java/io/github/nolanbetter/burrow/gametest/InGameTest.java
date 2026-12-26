package io.github.nolanbetter.burrow.gametest;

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
import io.github.nolanbetter.burrow.core.Shapes;
import io.github.nolanbetter.burrow.ui.BurrowScreen;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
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
        scenes.put("full", this::full);
        scenes.put("water", this::water);
        scenes.put("keys", this::keys);
        scenes.put("menu", this::menu);
        scenes.put("leave", this::leave); // last, because it ends the connection
        String seed = System.getenv("BURROW_WILD");
        if (seed != null) {
            wild(seed);
            return;
        }
        String only = System.getenv("BURROW_TESTS");
        List<String> wanted = only == null || only.isBlank() ? List.copyOf(scenes.keySet()) : List.of(only.split(","));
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
                if (!name.equals("leave")) game.takeScreenshot("failed-" + name);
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
        game.waitFor(mc -> mc.player.getFoodData().getFoodLevel() <= 15, 400);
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
        until(4000);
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
                    Blueprint b = Schematics.load(dir.resolve(f));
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
        run(new BuildJob(print, at, Direction.EAST), 4000);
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
        int left = game.computeOnClient(mc -> {
            int n = 0;
            for (BlockPos p : BlockPos.betweenClosed(-6, G, -10, 20, G + 9, 10))
                if (!mc.level.getBlockState(p).isAir() && !print.at(at, Direction.EAST).containsKey(p.asLong())) n++;
            return n;
        });
        check(left == 0, left + " support blocks left standing");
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

    private void menu() {
        rock();
        ore(9, G + 3, 0, "diamond_ore");
        ore(12, G + 5, 3, "iron_ore");
        ore(13, G + 1, -7, "coal_ore");
        gear();
        give("oak_planks", 64);
        give("stone_bricks", 40);
        game.waitTicks(40);
        for (String page : List.of("Mine", "Go to", "Build", "Mining", "Movement", "Safety", "Mobs", "Food & tools", "Building", "Display")) {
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
                command(in + "tp @a 0.5 " + y + " 0.5");
                game.waitTicks(100);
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
                if (i % TRACE == 0) System.out.println("  tick " + i + " " + game.computeOnClient(mc -> Burrow.bot().describe()));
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
