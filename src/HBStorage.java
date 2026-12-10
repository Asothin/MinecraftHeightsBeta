import java.io.*;
import java.util.*;

/**
 * Saving and loading of the upper half (y 128-255) of Overworld chunks.
 *
 * Records live in <world>/HeightsBeta/region/r.X.Z.mcr and use the vanilla chunk tag
 * names, offset by 128 in y. Only chunks whose upper half contains a non-air block get
 * a record; a record is removed when its upper half becomes empty again.
 *
 * The vanilla chunk written to <world>/region/ stays a valid vanilla chunk:
 *  - TileEntities with y >= 128 are moved to the HeightsBeta record;
 *  - Entities with y >= 128 are moved to the HeightsBeta record (if one is written);
 *  - HeightMap holds lower-only heights;
 *  - SkyLight is written as vanilla would see it without the blocks above y=127.
 *    The real (shadowed) lower sky light is kept in the HeightsBeta record and restored
 *    on load, as long as the blocks below y=128 haven't changed since (checked with a CRC32
 *    of the vanilla Blocks array); otherwise the shade under the upper blocks is rebuilt.
 */
public final class HBStorage {
    private static final Map<File, HBRegionFile> regions = new HashMap<File, HBRegionFile>();

    private HBStorage() {}

    static File regionFile(File dimDir, int cx, int cz) {
        return new File(new File(new File(dimDir, "HeightsBeta"), "region"), "r." + (cx >> 5) + "." + (cz >> 5) + ".mcr");
    }

    static HBRegionFile region(File dimDir, int cx, int cz) throws IOException {
        File f = regionFile(dimDir, cx, cz).getCanonicalFile();
        synchronized (regions) {
            HBRegionFile r = regions.get(f);
            if (r == null) {
                r = new HBRegionFile(f);
                regions.put(f, r);
            }
            return r;
        }
    }

    /** Called when vanilla closes its region files; ours are closed with them. */
    public static void closeAll() {
        synchronized (regions) {
            for (HBRegionFile r : regions.values()) {
                try { r.close(); } catch (IOException e) { HB.warn("closing " + r.file() + ": " + e); }
            }
            regions.clear();
        }
    }

    // ------------------------------------------------------------------ save

    /** Hook in McRegionChunkLoader.saveChunk, after vanilla has filled the Level tag and before it is written. */
    public static void beforeWrite(File dimDir, fd w, lm c, nu level) {
        try {
            if (!HBChunk.tall(c)) return;
            if (c.hbErr) {
                // The upper record failed to load; never overwrite or delete it, but keep the vanilla file vanilla.
                stripUpper(level, null, null);
                return;
            }
            HBUpper u = c.hbU;
            boolean keep = u != null && !u.isEmpty();
            if (!keep) {
                stripUpper(level, null, null);
                HBRegionFile r = region(dimDir, c.j, c.k);
                if (r.has(c.j, c.k)) {
                    if (r.delete(c.j, c.k)) {
                        synchronized (regions) {
                            regions.remove(r.file());
                            r.deleteFile();
                        }
                    }
                }
                return;
            }
            sp tiles = new sp(), ents = new sp();
            stripUpper(level, tiles, ents);
            if (u.heldTiles != null) for (int i = 0; i < u.heldTiles.c(); i++) tiles.a(u.heldTiles.a(i));
            if (u.heldEntities != null) for (int i = 0; i < u.heldEntities.c(); i++) ents.a(u.heldEntities.a(i));

            nu up = new nu();
            up.a("xPos", c.j);
            up.a("zPos", c.k);
            up.a("Blocks", u.blocks);
            up.a("Data", u.meta.a);
            up.a("SkyLight", u.sky.a);
            up.a("BlockLight", u.light.a);
            up.a("LowerSkyLight", (byte[]) c.f.a.clone());
            up.a("LowerBlocksCRC", blocksCrc(c.b));
            up.a("TileEntities", tiles);
            up.a("Entities", ents);
            nu root = new nu();
            root.a("Level", up);

            ByteArrayOutputStream raw = new ByteArrayOutputStream(70000);
            DataOutputStream out = new DataOutputStream(raw);
            as.a(root, (DataOutput) out);
            out.close();
            region(dimDir, c.j, c.k).write(c.j, c.k, HBRegionFile.compress(raw.toByteArray()));

            level.a("SkyLight", vanillaSkyLight(c));
        } catch (Throwable t) {
            HB.warn("could not save upper half of chunk " + c.j + "," + c.k + ": " + t);
            if (HB.debug) t.printStackTrace();
        }
    }

    /**
     * Remove TileEntities at y >= 128 from the vanilla tag (always: vanilla can't hold them)
     * and, when an upper record is being written, Entities at y >= 128 as well.
     */
    static void stripUpper(nu level, sp tilesOut, sp entsOut) {
        if (level.b("TileEntities")) {
            sp in = level.l("TileEntities");
            sp keep = new sp();
            boolean changed = false;
            for (int i = 0; i < in.c(); i++) {
                nu t = (nu) in.a(i);
                if (t.e("y") >= 128) {
                    changed = true;
                    if (tilesOut != null) tilesOut.a(t);
                } else keep.a(t);
            }
            if (changed) level.a("TileEntities", keep);
        }
        if (entsOut != null && level.b("Entities")) {
            sp in = level.l("Entities");
            sp keep = new sp();
            boolean changed = false;
            for (int i = 0; i < in.c(); i++) {
                nu e = (nu) in.a(i);
                if (entityY(e) >= 128.0) {
                    changed = true;
                    entsOut.a(e);
                } else keep.a(e);
            }
            if (changed) level.a("Entities", keep);
        }
    }

    static double entityY(nu e) {
        if (!e.b("Pos")) return 0;
        sp pos = e.l("Pos");
        if (pos.c() < 2) return 0;
        ij t = pos.a(1);
        return t instanceof sz ? ((sz) t).a : 0;
    }

    /** Lower sky light as vanilla would see it: columns covered from above get their open-sky light back. */
    static byte[] vanillaSkyLight(lm c) {
        byte[] copy = (byte[]) c.f.a.clone();
        wi sky = new wi(copy);
        HBUpper u = c.hbU;
        for (int x = 0; x < 16; x++)
            for (int z = 0; z < 16; z++) {
                if (u.height[z << 4 | x] == 0) continue;
                int base = x << 11 | z << 7;
                int light = 15;
                for (int y = 127; y >= 0 && light > 0; y--) {
                    light -= uu.q[c.b[base + y] & 255];
                    if (light < 0) light = 0;
                    if (light > sky.a(x, y, z)) sky.a(x, y, z, light);
                }
            }
        return copy;
    }

    static int blocksCrc(byte[] blocks) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(blocks, 0, blocks.length);
        return (int) crc.getValue();
    }

    // ------------------------------------------------------------------ load

    /** Hook at the end of McRegionChunkLoader.loadChunk. */
    public static void afterLoad(File dimDir, fd w, lm c, nu root) {
        if (c == null) return;
        try {
            if (!HBChunk.tall(c)) return;
            HBRegionFile r = region(dimDir, c.j, c.k);
            DataInputStream in = r.read(c.j, c.k);
            if (in == null) return;
            nu up;
            try {
                up = as.a((DataInput) in);
            } finally {
                in.close();
            }
            nu lv = up.k("Level");
            byte[] blocks = lv.j("Blocks"), data = lv.j("Data"), sky = lv.j("SkyLight"), light = lv.j("BlockLight");
            if (blocks.length != 32768 || data.length != 16384 || sky.length != 16384 || light.length != 16384)
                throw new IOException("upper record has wrong array sizes");
            vi.a(blocks); // same unknown-block cleanup vanilla applies to the lower half
            HBUpper u = new HBUpper(blocks, data, sky, light);
            c.hbU = u;

            byte[] lower = lv.j("LowerSkyLight");
            boolean sameVanilla = lower.length == 16384 && lv.b("LowerBlocksCRC") && lv.e("LowerBlocksCRC") == blocksCrc(c.b);

            int min = 255;
            for (int x = 0; x < 16; x++)
                for (int z = 0; z < 16; z++) {
                    int i = z << 4 | x;
                    u.height[i] = (short) HBChunk.upperTop(c, x, z);
                    int h = u.height[i] > 0 ? u.height[i] : c.h[i] & 255;
                    if (h < min) min = h;
                }
            c.i = min;

            if (HB.debug) HB.info("chunk " + c.j + "," + c.k + ": upper half loaded, lower sky light " + (sameVanilla ? "restored" : "rebuilt (blocks below y=128 changed outside HeightsBeta)"));
            if (sameVanilla) {
                System.arraycopy(lower, 0, c.f.a, 0, 16384);
            } else if (!w.t.e) {
                // The vanilla chunk changed since HeightsBeta last saved it: rebuild shade under the upper blocks.
                for (int x = 0; x < 16; x++)
                    for (int z = 0; z < 16; z++)
                        if (u.height[z << 4 | x] > 0) HBChunk.columnSkylight(c, x, z);
            }

            sp tiles = lv.l("TileEntities");
            sp ents = lv.l("Entities");
            if (w.getClass() != HB.worldClass) {
                // A vanilla World that HeightsBeta is about to replace: keep these out of it.
                if (tiles.c() > 0) u.heldTiles = tiles;
                if (ents.c() > 0) u.heldEntities = ents;
                return;
            }
            for (int i = 0; i < tiles.c(); i++) {
                ow te = ow.c((nu) tiles.a(i));
                if (te != null) c.a(te);
            }
            for (int i = 0; i < ents.c(); i++) {
                sn e = jc.a((nu) ents.a(i), w);
                c.q = true;
                if (e != null) c.a(e);
            }
        } catch (Throwable t) {
            c.hbErr = true;
            HB.warn("could not load upper half of chunk " + c.j + "," + c.k + " (it will be left untouched on disk): " + t);
            if (HB.debug) t.printStackTrace();
        }
    }
}
