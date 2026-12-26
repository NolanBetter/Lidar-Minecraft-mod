package io.github.nolanbetter.burrow.gametest;

import io.github.nolanbetter.burrow.core.Pos;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Writes small schematics the way WorldEdit, Litematica and structure blocks do. */
final class SchematicFiles {
    private SchematicFiles() {}

    static void write(Map<Long, BlockState> cells, Path dir) throws IOException {
        int w = 0, h = 0, l = 0;
        for (long c : cells.keySet()) {
            w = Math.max(w, Pos.x(c) + 1);
            h = Math.max(h, Pos.y(c) + 1);
            l = Math.max(l, Pos.z(c) + 1);
        }
        List<BlockState> states = new ArrayList<>(List.of(Blocks.AIR.defaultBlockState()));
        for (BlockState s : cells.values()) if (!states.contains(s)) states.add(s);
        int[] ids = new int[w * h * l];
        for (var e : cells.entrySet()) ids[(Pos.y(e.getKey()) * l + Pos.z(e.getKey())) * w + Pos.x(e.getKey())] = states.indexOf(e.getValue());
        ListTag palette = new ListTag();
        for (BlockState s : states) {
            CompoundTag t = NbtUtils.writeBlockState(s), old = new CompoundTag();
            old.put("Name", t.get("id"));
            if (t.contains("properties")) old.put("Properties", t.get("properties"));
            palette.add(old); // Litematica and every structure file from before 26 use these names
        }

        CompoundTag nbt = new CompoundTag();
        ListTag blocks = new ListTag();
        for (var e : cells.entrySet()) {
            CompoundTag b = new CompoundTag();
            ListTag pos = new ListTag();
            for (int v : new int[]{Pos.x(e.getKey()), Pos.y(e.getKey()), Pos.z(e.getKey())}) pos.add(IntTag.valueOf(v));
            b.put("pos", pos);
            b.putInt("state", states.indexOf(e.getValue()));
            blocks.add(b);
        }
        nbt.put("palette", palette);
        nbt.put("blocks", blocks);
        NbtIo.writeCompressed(nbt, dir.resolve("hut.nbt"));

        CompoundTag sponge = new CompoundTag(), body = new CompoundTag(), names = new CompoundTag(), root = new CompoundTag();
        for (int i = 0; i < states.size(); i++) names.putInt(BlockStateParser.serialize(states.get(i)), i);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (int id : ids) {
            for (; id > 127; id >>>= 7) data.write(id & 127 | 128);
            data.write(id);
        }
        sponge.putInt("Version", 3);
        sponge.putShort("Width", (short) w);
        sponge.putShort("Height", (short) h);
        sponge.putShort("Length", (short) l);
        body.put("Palette", names);
        body.putByteArray("Data", data.toByteArray());
        sponge.put("Blocks", body);
        root.put("Schematic", sponge);
        NbtIo.writeCompressed(root, dir.resolve("hut.schem"));

        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(states.size() - 1));
        long[] packed = new long[(ids.length * bits + 63) / 64];
        for (int i = 0; i < ids.length; i++) {
            int at = i * bits, word = at / 64, shift = at % 64;
            packed[word] |= (long) ids[i] << shift;
            if (shift + bits > 64) packed[word + 1] |= (long) ids[i] >>> (64 - shift);
        }
        CompoundTag lite = new CompoundTag(), regions = new CompoundTag(), region = new CompoundTag();
        region.put("Position", xyz(0, 0, 0));
        region.put("Size", xyz(w, h, l));
        region.put("BlockStatePalette", palette.copy());
        region.putLongArray("BlockStates", packed);
        regions.put("hut", region);
        lite.put("Regions", regions);
        NbtIo.writeCompressed(lite, dir.resolve("hut.litematic"));
    }

    private static CompoundTag xyz(int x, int y, int z) {
        CompoundTag t = new CompoundTag();
        t.putInt("x", x);
        t.putInt("y", y);
        t.putInt("z", z);
        return t;
    }
}
