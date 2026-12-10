/**
 * 256-tall logic for Chunk (obfuscated class lm). The patched Chunk calls into here:
 *  - for any access at y >= 128, and
 *  - for every block change, height or sky check once the chunk has an upper half (hbU != null).
 * Chunks without an upper half (the Nether, multiplayer on a vanilla server, and every Overworld
 * chunk with nothing above y=127) keep running vanilla code, so their arrays and behaviour are exactly vanilla.
 *
 * Invariants kept while an upper half exists:
 *  - lm.h (vanilla heightmap byte) always holds the LOWER-ONLY height: 1 + highest light-blocking
 *    block in y 0-127. This is what gets written to the vanilla chunk file.
 *  - hbU.height holds 1 + highest light-blocking block in y 128-255, or 0.
 *  - The column height the game sees is hbU.height when non-zero, otherwise lm.h.
 */
public final class HBChunk {
    public static final int TOP = 256;

    private HBChunk() {}

    /** Whether this chunk may hold data above y=127: Overworld, singleplayer or on a HeightsBeta server. */
    public static boolean tall(lm c) {
        fd w = c.d;
        return w != null && w.t != null && w.t.g == 0 && (!w.B || HB.remoteTall(w));
    }

    static HBUpper upper(lm c) {
        HBUpper u = c.hbU;
        if (u == null) { u = new HBUpper(); c.hbU = u; }
        return u;
    }

    // ------------------------------------------------------------------ raw access, any y

    static int id(lm c, int x, int y, int z) {
        if (y < 128) return y < 0 ? 0 : c.b[x << 11 | z << 7 | y] & 255;
        HBUpper u = c.hbU;
        if (y >= TOP || u == null) return 0;
        return u.blocks[HBUpper.index(x, y, z)] & 255;
    }

    static int metaAny(lm c, int x, int y, int z) {
        if (y < 128) return c.e.a(x, y, z);
        HBUpper u = c.hbU;
        return u == null ? 0 : u.meta.a(x, y - 128, z);
    }

    static void rawSetId(lm c, int x, int y, int z, int id) {
        if (y < 128) c.b[x << 11 | z << 7 | y] = (byte) id;
        else upper(c).blocks[HBUpper.index(x, y, z)] = (byte) id;
    }

    static void rawSetMeta(lm c, int x, int y, int z, int m) {
        if (y < 128) c.e.a(x, y, z, m);
        else upper(c).meta.a(x, y - 128, z, m);
    }

    static void setSky(lm c, int x, int y, int z, int v) {
        if (y < 0) return;
        if (y < 128) { c.f.a(x, y, z, v); return; }
        if (y >= TOP) return;
        HBUpper u = c.hbU;
        if (u == null) { if (v == 15) return; u = upper(c); }
        u.sky.a(x, y - 128, z, v);
    }

    // ------------------------------------------------------------------ heights

    /** 1 + highest light-blocking block in y 0-127. */
    static int lowerTop(lm c, int x, int z) {
        int base = x << 11 | z << 7;
        int y = 128;
        while (y > 0 && uu.q[c.b[base + y - 1] & 255] == 0) y--;
        return y;
    }

    /** 1 + highest light-blocking block in y 128-255, or 0. */
    static int upperTop(lm c, int x, int z) {
        HBUpper u = c.hbU;
        if (u == null) return 0;
        int base = x << 11 | z << 7;
        int y = 128;
        while (y > 0 && uu.q[u.blocks[base + y - 1] & 255] == 0) y--;
        return y == 0 ? 0 : y + 128;
    }

    /** Column height as the game sees it (Chunk.getHeightValue). */
    public static int height(lm c, int x, int z) {
        int i = z << 4 | x;
        HBUpper u = c.hbU;
        if (u != null && u.height[i] > 0) return u.height[i];
        return c.h[i] & 255;
    }

    static void storeHeight(lm c, int x, int z, int h) {
        int i = z << 4 | x;
        if (h > 128) {
            upper(c).height[i] = (short) h;
            c.h[i] = (byte) lowerTop(c, x, z);
        } else {
            if (c.hbU != null) c.hbU.height[i] = 0;
            c.h[i] = (byte) h;
        }
    }

    static void recomputeLowest(lm c) {
        int min = 255;
        for (int x = 0; x < 16; x++)
            for (int z = 0; z < 16; z++) {
                int h = height(c, x, z);
                if (h < min) min = h;
            }
        c.i = min;
    }

    // ------------------------------------------------------------------ routed from patched Chunk (y >= 128)

    public static int getId(lm c, int x, int y, int z) {
        return id(c, x, y, z);
    }

    public static int getMeta(lm c, int x, int y, int z) {
        if (y >= TOP) return 0;
        HBUpper u = c.hbU;
        return u == null ? 0 : u.meta.a(x, y - 128, z);
    }

    public static void setMeta(lm c, int x, int y, int z, int m) {
        if (y >= TOP || !tall(c)) return;
        c.o = true;
        upper(c).meta.a(x, y - 128, z, m);
    }

    public static int getLight(lm c, eb t, int x, int y, int z) {
        HBUpper u = c.hbU;
        if (y >= TOP || u == null) return t.c;
        if (t == eb.a) return u.sky.a(x, y - 128, z);
        if (t == eb.b) return u.light.a(x, y - 128, z);
        return 0;
    }

    public static void setLight(lm c, eb t, int x, int y, int z, int v) {
        if (y >= TOP || !tall(c)) return;
        c.o = true;
        HBUpper u = c.hbU;
        if (u == null) {
            if (v == t.c) return;
            u = upper(c);
        }
        if (t == eb.a) u.sky.a(x, y - 128, z, v);
        else if (t == eb.b) u.light.a(x, y - 128, z, v);
    }

    /** Chunk.getBlockLightValue(x, y, z, skylightSubtracted) for y >= 128. */
    public static int getBlockLightValue(lm c, int x, int y, int z, int sub) {
        int s = getLight(c, eb.a, x, y, z);
        if (s > 0) lm.a = true;
        s -= sub;
        int b = getLight(c, eb.b, x, y, z);
        if (b > s) s = b;
        return s;
    }

    public static boolean canSeeSky(lm c, int x, int y, int z) {
        return y >= height(c, x, z);
    }

    // ------------------------------------------------------------------ block changes (256-aware vanilla logic)

    /** Chunk.setBlockIDWithMetadata. Mirrors vanilla, over the full 0-255 column. */
    public static boolean setIdMeta(lm c, int x, int y, int z, int id, int meta) {
        if (y < 0 || y >= TOP) return false;
        if (y >= 128 && !tall(c)) return false;
        int b = id & 255;
        int h = height(c, x, z);
        int old = id(c, x, y, z);
        if (old == id && metaAny(c, x, y, z) == meta) return false;
        fd w = c.d;
        int wx = c.j * 16 + x, wz = c.k * 16 + z;
        rawSetId(c, x, y, z, b);
        if (old != 0 && !w.B) uu.m[old].b(w, wx, y, wz);
        rawSetMeta(c, x, y, z, meta);
        if (!w.t.e) {
            if (uu.q[b] != 0) {
                if (y >= h) relight(c, x, y + 1, z);
            } else if (y == h - 1) {
                relight(c, x, y, z);
            }
            w.a(eb.a, wx, y, wz, wx, y, wz);
        }
        w.a(eb.b, wx, y, wz, wx, y, wz);
        propagate(c, x, z);
        rawSetMeta(c, x, y, z, meta);
        if (id != 0) uu.m[id].c(w, wx, y, wz);
        refreshLowerHeight(c, x, y, z);
        c.o = true;
        return true;
    }

    /** Chunk.setBlockID. Mirrors vanilla, over the full 0-255 column. */
    public static boolean setId(lm c, int x, int y, int z, int id) {
        if (y < 0 || y >= TOP) return false;
        if (y >= 128 && !tall(c)) return false;
        int b = id & 255;
        int h = height(c, x, z);
        int old = id(c, x, y, z);
        if (old == id) return false;
        fd w = c.d;
        int wx = c.j * 16 + x, wz = c.k * 16 + z;
        rawSetId(c, x, y, z, b);
        if (old != 0) uu.m[old].b(w, wx, y, wz);
        rawSetMeta(c, x, y, z, 0);
        if (uu.q[b] != 0) {
            if (y >= h) relight(c, x, y + 1, z);
        } else if (y == h - 1) {
            relight(c, x, y, z);
        }
        w.a(eb.a, wx, y, wz, wx, y, wz);
        w.a(eb.b, wx, y, wz, wx, y, wz);
        propagate(c, x, z);
        if (id != 0 && !w.B) uu.m[id].c(w, wx, y, wz);
        refreshLowerHeight(c, x, y, z);
        c.o = true;
        return true;
    }

    /** Keep the vanilla (lower-only) heightmap right when the column's top is in the upper half. */
    static void refreshLowerHeight(lm c, int x, int y, int z) {
        if (y >= 128) return;
        HBUpper u = c.hbU;
        int i = z << 4 | x;
        if (u != null && u.height[i] > 0) c.h[i] = (byte) lowerTop(c, x, z);
    }

    /** Chunk.relightBlock over the full column. */
    static void relight(lm c, int x, int y, int z) {
        int oldH = height(c, x, z);
        int h = oldH;
        if (y > oldH) h = y;
        while (h > 0 && uu.q[id(c, x, h - 1, z)] == 0) h--;
        if (h == oldH) return;
        fd w = c.d;
        w.h(x, z, h, oldH); // vanilla passes chunk-local x/z here as well
        storeHeight(c, x, z, h);
        if (h < c.i) c.i = h;
        else recomputeLowest(c);
        int wx = c.j * 16 + x, wz = c.k * 16 + z;
        if (h < oldH) {
            for (int yy = h; yy < oldH; yy++) setSky(c, x, yy, z, 15);
        } else {
            w.a(eb.a, wx, oldH, wz, wx, h, wz);
            for (int yy = oldH; yy < h; yy++) setSky(c, x, yy, z, 0);
        }
        int light = 15;
        int start = h;
        while (h > 0 && light > 0) {
            h--;
            int op = uu.q[id(c, x, h, z)];
            if (op == 0) op = 1;
            light -= op;
            if (light < 0) light = 0;
            setSky(c, x, h, z, light);
        }
        while (h > 0 && uu.q[id(c, x, h - 1, z)] == 0) h--;
        if (h != start) w.a(eb.a, wx - 1, h, wz - 1, wx + 1, start, wz + 1);
        c.o = true;
    }

    /** Chunk.propagateSkylightOcclusion: compare with the four neighbouring columns. */
    static void propagate(lm c, int x, int z) {
        int h = height(c, x, z);
        int wx = c.j * 16 + x, wz = c.k * 16 + z;
        checkNeighbor(c, wx - 1, wz, h);
        checkNeighbor(c, wx + 1, wz, h);
        checkNeighbor(c, wx, wz - 1, h);
        checkNeighbor(c, wx, wz + 1, h);
    }

    static void checkNeighbor(lm c, int wx, int wz, int h) {
        fd w = c.d;
        int nh = w.d(wx, wz);
        if (nh > h) {
            w.a(eb.a, wx, h, wz, wx, nh, wz);
            c.o = true;
        } else if (nh < h) {
            w.a(eb.a, wx, nh, wz, wx, h, wz);
            c.o = true;
        }
    }

    // ------------------------------------------------------------------ whole-chunk generation

    /** Chunk.generateHeightMap for chunks with an upper half. */
    public static void generateHeightMap(lm c) {
        HBUpper u = upper(c);
        int min = 255;
        for (int x = 0; x < 16; x++)
            for (int z = 0; z < 16; z++) {
                int i = z << 4 | x;
                int lt = lowerTop(c, x, z), ut = upperTop(c, x, z);
                c.h[i] = (byte) lt;
                u.height[i] = (short) ut;
                int h = ut > 0 ? ut : lt;
                if (h < min) min = h;
            }
        c.i = min;
        c.o = true;
    }

    /** Chunk.generateSkylightMap for chunks with an upper half. */
    public static void generateSkylightMap(lm c) {
        generateHeightMap(c);
        if (!c.d.t.e) {
            for (int x = 0; x < 16; x++)
                for (int z = 0; z < 16; z++) columnSkylight(c, x, z);
        }
        for (int x = 0; x < 16; x++)
            for (int z = 0; z < 16; z++) propagate(c, x, z);
        c.o = true;
    }

    /** Straight-down sky light for one column, top of world to bedrock (no sideways spread). */
    static void columnSkylight(lm c, int x, int z) {
        HBUpper u = upper(c);
        int light = 15;
        for (int y = TOP - 1; y >= 128; y--) {
            light -= uu.q[u.blocks[HBUpper.index(x, y, z)] & 255];
            if (light < 0) light = 0;
            u.sky.a(x, y - 128, z, light);
        }
        int base = x << 11 | z << 7;
        for (int y = 127; y >= 0; y--) {
            light -= uu.q[c.b[base + y] & 255];
            if (light < 0) light = 0;
            c.f.a(x, y, z, light);
        }
    }
}
