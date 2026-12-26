package io.github.nolanbetter.burrow.bot;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.nolanbetter.burrow.core.Pos;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Reads .schem (WorldEdit), .litematic (Litematica) and .nbt (structure block) files. */
public final class Schematics {
    private static final int MAX_BLOCKS = 200_000;

    private Schematics() {}

    public static List<Path> list(Path folder) {
        try {
            Files.createDirectories(folder);
            try (Stream<Path> s = Files.list(folder)) {
                return s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).matches(".*\\.(schem|litematic|nbt)")).sorted().toList();
            }
        } catch (IOException e) {
            Bot.LOG.warn("Can't read {}", folder, e);
            return List.of();
        }
    }

    public static Blueprint load(Path file) throws IOException {
        String name = file.getFileName().toString();
        CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.create(256L << 20));
        Map<Long, BlockState> cells;
        try {
            if (name.toLowerCase(Locale.ROOT).endsWith(".litematic")) cells = litematic(root);
            else if (name.toLowerCase(Locale.ROOT).endsWith(".nbt")) cells = structure(root);
            else cells = sponge(root);
        } catch (RuntimeException e) {
            throw new IOException("Damaged or unknown format", e);
        }
        if (cells.isEmpty()) throw new IOException("No blocks in it");
        // Start at 0,0,0 whatever the file's own offsets were.
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE;
        for (long c : cells.keySet()) {
            x0 = Math.min(x0, Pos.x(c));
            y0 = Math.min(y0, Pos.y(c));
            z0 = Math.min(z0, Pos.z(c));
            x1 = Math.max(x1, Pos.x(c));
        }
        Map<Long, BlockState> moved = new LinkedHashMap<>();
        for (var e : cells.entrySet()) moved.put(Pos.offset(e.getKey(), -x0, -y0, -z0), e.getValue());
        return new Blueprint(name.substring(0, name.lastIndexOf('.')), moved, true, x1 - x0 + 1);
    }

    private static void put(Map<Long, BlockState> out, int x, int y, int z, BlockState s) throws IOException {
        if (s.isAir() || s.is(Blocks.STRUCTURE_VOID)) return;
        out.put(Pos.pack(x, y, z), s);
        if (out.size() > MAX_BLOCKS) throw new IOException("Too big, the limit is " + MAX_BLOCKS + " blocks");
    }

    private static Map<Long, BlockState> sponge(CompoundTag root) throws IOException {
        CompoundTag s = root.contains("Schematic") ? root.getCompoundOrEmpty("Schematic") : root;
        int w = s.getIntOr("Width", 0) & 0xFFFF, l = s.getIntOr("Length", 0) & 0xFFFF;
        CompoundTag blocks = s.contains("Blocks") ? s.getCompoundOrEmpty("Blocks") : s;
        CompoundTag palette = blocks.getCompoundOrEmpty("Palette");
        byte[] data = blocks.getByteArray(blocks == s ? "BlockData" : "Data").orElseThrow(() -> new IOException("No block data"));
        BlockState[] states = new BlockState[palette.keySet().stream().mapToInt(k -> palette.getIntOr(k, 0)).max().orElse(-1) + 1];
        for (String key : palette.keySet()) states[palette.getIntOr(key, 0)] = parse(key);
        Map<Long, BlockState> out = new LinkedHashMap<>();
        for (int i = 0, n = 0; i < data.length; n++) {
            int id = 0, shift = 0;
            byte b;
            do {
                b = data[i++];
                id |= (b & 127) << shift;
                shift += 7;
            } while ((b & 128) != 0 && i < data.length);
            put(out, n % w, n / (w * l), n / w % l, states[id]);
        }
        return out;
    }

    private static BlockState parse(String text) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, text, false).blockState();
        } catch (CommandSyntaxException unknownBlock) {
            Bot.LOG.warn("Skipping unknown block {}", text);
            return Blocks.AIR.defaultBlockState();
        }
    }

    private static Map<Long, BlockState> structure(CompoundTag root) throws IOException {
        ListTag palette = root.contains("palettes") ? root.getListOrEmpty("palettes").getListOrEmpty(0) : root.getListOrEmpty("palette");
        BlockState[] states = palette(palette);
        Map<Long, BlockState> out = new LinkedHashMap<>();
        ListTag blocks = root.getListOrEmpty("blocks");
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag b = blocks.getCompoundOrEmpty(i);
            ListTag p = b.getListOrEmpty("pos");
            put(out, p.getIntOr(0, 0), p.getIntOr(1, 0), p.getIntOr(2, 0), states[b.getIntOr("state", 0)]);
        }
        return out;
    }

    private static Map<Long, BlockState> litematic(CompoundTag root) throws IOException {
        Map<Long, BlockState> out = new LinkedHashMap<>();
        CompoundTag regions = root.getCompoundOrEmpty("Regions");
        for (String name : regions.keySet()) {
            CompoundTag r = regions.getCompoundOrEmpty(name), pos = r.getCompoundOrEmpty("Position"), size = r.getCompoundOrEmpty("Size");
            int sx = size.getIntOr("x", 0), sy = size.getIntOr("y", 0), sz = size.getIntOr("z", 0);
            int x0 = pos.getIntOr("x", 0) + Math.min(0, sx + 1), y0 = pos.getIntOr("y", 0) + Math.min(0, sy + 1), z0 = pos.getIntOr("z", 0) + Math.min(0, sz + 1);
            sx = Math.abs(sx);
            sy = Math.abs(sy);
            sz = Math.abs(sz);
            BlockState[] states = palette(r.getListOrEmpty("BlockStatePalette"));
            long[] data = r.getLongArray("BlockStates").orElseThrow(() -> new IOException("No block data"));
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(states.length - 1));
            long mask = (1L << bits) - 1;
            for (int i = 0; i < (long) sx * sy * sz; i++) {
                long at = (long) i * bits;
                int word = (int) (at >> 6), shift = (int) (at & 63);
                long v = data[word] >>> shift;
                if (shift + bits > 64) v |= data[word + 1] << (64 - shift);
                put(out, x0 + i % sx, y0 + i / (sx * sz), z0 + i / sx % sz, states[(int) (v & mask)]);
            }
        }
        return out;
    }

    private static BlockState[] palette(ListTag list) {
        BlockState[] out = new BlockState[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, list.getCompoundOrEmpty(i));
        return out;
    }
}
