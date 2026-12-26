package io.github.nolanbetter.burrow.bot;

import com.mojang.serialization.Dynamic;
import io.github.nolanbetter.burrow.core.Pos;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Reads .schem (WorldEdit), .litematic (Litematica) and .nbt (structure block) files. */
public final class Schematics {
    private static final int MAX_BLOCKS = 200_000;

    /** The game version the file was saved in, or 0 if it doesn't say. */
    private final int version;
    private final Map<Long, BlockState> cells = new LinkedHashMap<>();
    private final Set<String> unknown = new LinkedHashSet<>();

    private Schematics(int version) { this.version = version; }

    /** @param unknown names of blocks that were left out because this game doesn't have them */
    public record Loaded(Blueprint blueprint, Set<String> unknown) {}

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

    public static Loaded load(Path file) throws IOException {
        String name = file.getFileName().toString(), kind = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.create(256L << 20));
        if (root.contains("Schematic")) root = root.getCompoundOrEmpty("Schematic");
        Schematics in = new Schematics(root.getIntOr(kind.equals("litematic") ? "MinecraftDataVersion" : "DataVersion", 0));
        try {
            switch (kind) {
                case "litematic" -> in.litematic(root);
                case "nbt" -> in.structure(root);
                default -> in.sponge(root);
            }
        } catch (RuntimeException e) {
            throw new IOException("Damaged or unknown format", e);
        }
        Map<Long, BlockState> cells = in.cells;
        if (!in.unknown.isEmpty()) Bot.LOG.warn("{} has blocks this game doesn't know: {}", name, in.unknown);
        if (cells.isEmpty()) throw new IOException(in.unknown.isEmpty() ? "No blocks in it" : "This game has none of its blocks");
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
        return new Loaded(new Blueprint(name.substring(0, name.lastIndexOf('.')), moved, true, x1 - x0 + 1), in.unknown);
    }

    private void put(int x, int y, int z, BlockState s) throws IOException {
        if (s.isAir() || s.is(Blocks.STRUCTURE_VOID)) return;
        cells.put(Pos.pack(x, y, z), s);
        if (cells.size() > MAX_BLOCKS) throw new IOException("Too big, the limit is " + MAX_BLOCKS + " blocks");
    }

    private void sponge(CompoundTag root) throws IOException {
        int w = root.getIntOr("Width", 0) & 0xFFFF, l = root.getIntOr("Length", 0) & 0xFFFF;
        CompoundTag blocks = root.contains("Blocks") ? root.getCompoundOrEmpty("Blocks") : root;
        CompoundTag palette = blocks.getCompoundOrEmpty("Palette");
        byte[] data = blocks.getByteArray(blocks == root ? "BlockData" : "Data").orElseThrow(() -> new IOException("No block data"));
        BlockState[] states = new BlockState[palette.keySet().stream().mapToInt(k -> palette.getIntOr(k, 0)).max().orElse(-1) + 1];
        for (String key : palette.keySet()) states[palette.getIntOr(key, 0)] = state(tag(key));
        for (int i = 0, n = 0; i < data.length; n++) {
            int id = 0, shift = 0;
            byte b;
            do {
                b = data[i++];
                id |= (b & 127) << shift;
                shift += 7;
            } while ((b & 128) != 0 && i < data.length);
            put(n % w, n / (w * l), n / w % l, states[id]);
        }
    }

    /** Turns {@code minecraft:oak_log[axis=y]} into the form the other formats use. */
    private static CompoundTag tag(String text) {
        CompoundTag t = new CompoundTag();
        int open = text.indexOf('[');
        t.putString("Name", open < 0 ? text : text.substring(0, open));
        if (open < 0) return t;
        CompoundTag properties = new CompoundTag();
        for (String p : text.substring(open + 1, text.lastIndexOf(']')).split(",")) {
            int is = p.indexOf('=');
            if (is > 0) properties.putString(p.substring(0, is).trim(), p.substring(is + 1).trim());
        }
        t.put("Properties", properties);
        return t;
    }

    private void structure(CompoundTag root) throws IOException {
        ListTag palette = root.contains("palettes") ? root.getListOrEmpty("palettes").getListOrEmpty(0) : root.getListOrEmpty("palette");
        BlockState[] states = palette(palette);
        ListTag blocks = root.getListOrEmpty("blocks");
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag b = blocks.getCompoundOrEmpty(i);
            ListTag p = b.getListOrEmpty("pos");
            put(p.getIntOr(0, 0), p.getIntOr(1, 0), p.getIntOr(2, 0), states[b.getIntOr("state", 0)]);
        }
    }

    private void litematic(CompoundTag root) throws IOException {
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
                put(x0 + i % sx, y0 + i / (sx * sz), z0 + i / sx % sz, states[(int) (v & mask)]);
            }
        }
    }

    private BlockState[] palette(ListTag list) {
        BlockState[] out = new BlockState[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = state(list.getCompoundOrEmpty(i));
        return out;
    }

    /**
     * Reads a block from any game version. Blocks get renamed now and then, and 26.x also renamed the fields around
     * them from Name and Properties to id and properties, while programs like Litematica still write the old ones.
     */
    private BlockState state(CompoundTag saved) {
        CompoundTag t = saved;
        int now = SharedConstants.getCurrentVersion().dataVersion().version();
        if (version > 0 && version < now) t = (CompoundTag) DataFixers.getDataFixer().update(References.BLOCK_STATE, new Dynamic<>(NbtOps.INSTANCE, t), version, now).getValue();
        t = t.copy();
        rename(t, "Name", "id");
        rename(t, "Properties", "properties");
        BlockState s = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, t);
        String name = t.getStringOr("id", "?");
        if (s.isAir() && !name.matches("(minecraft:)?(cave_|void_)?air")) unknown.add(name);
        return s;
    }

    private static void rename(CompoundTag t, String from, String to) {
        if (t.contains(from) && !t.contains(to)) t.put(to, t.get(from));
    }
}
