/**
 * Client side of multiplayer on a HeightsBeta server.
 *
 * The multiplayer World (obfuscated mm) is patched at startup: its height checks read the
 * flag hbTall, which is set only for the Overworld of a connection whose server said (with a
 * ModLoaderMP message) that it runs HeightsBeta. On any other server it stays 128 tall.
 *
 * Blocks above y=127 arrive as ordinary map-chunk packets for y 128-255, which only a
 * HeightsBeta server sends, and only to clients that answered its hello.
 * This class is loaded only after mm has been patched (never from HeightsBeta's startup).
 */
public final class HBMp {
    /** Connection (NetClientHandler) whose server runs HeightsBeta. */
    static nb tallHandler;

    private HBMp() {}

    /** End of the multiplayer World's constructor (login, and every dimension change). */
    public static void created(mm w, nb h) {
        w.hbNet = h;
        w.hbTall = HB.active && h != null && h == tallHandler && w.t.g == 0;
        if (HB.debug) HB.info("multiplayer world created, dimension " + w.t.g + (w.hbTall ? ", 256 tall" : ""));
    }

    static int height(fd w) {
        return w instanceof mm && ((mm) w).hbTall ? HB.TALL : 128;
    }

    /** The server of this world's connection runs HeightsBeta. */
    static void serverIsTall(mm w) {
        tallHandler = w.hbNet;
        w.hbTall = HB.active && w.t.g == 0;
    }

    /**
     * Chunk data for y 128-255 of one chunk column (vanilla map-chunk layout: blocks,
     * metadata, block light, sky light).
     */
    public static void upperData(mm w, int x, int y, int z, int sx, int sy, int sz, byte[] data) {
        if (!w.hbTall || y != 128 || sx != 16 || sy != 128 || sz != 16 || (x & 15) != 0 || (z & 15) != 0 || data == null || data.length < 81920) {
            if (HB.debug) HB.warn("ignored chunk data at y=" + y + " (" + sx + "x" + sy + "x" + sz + ")");
            return;
        }
        int cx = x >> 4, cz = z >> 4;
        if (!w.hb$chunkExists(cx, cz)) return;
        lm c = w.c(cx, cz);
        if (c == null || c.getClass() != lm.class) return;
        byte[] blocks = new byte[32768], meta = new byte[16384], light = new byte[16384], sky = new byte[16384];
        System.arraycopy(data, 0, blocks, 0, 32768);
        System.arraycopy(data, 32768, meta, 0, 16384);
        System.arraycopy(data, 49152, light, 0, 16384);
        System.arraycopy(data, 65536, sky, 0, 16384);
        HBUpper u = new HBUpper(blocks, meta, sky, light);
        if (u.isEmpty()) {
            c.hbU = null;
        } else {
            c.hbU = u;
            for (int bx = 0; bx < 16; bx++)
                for (int bz = 0; bz < 16; bz++) u.height[bz << 4 | bx] = (short) HBChunk.upperTop(c, bx, bz);
        }
        HBChunk.recomputeLowest(c);
        w.b(x, 128, z, x + 15, 255, z + 15);
    }
}
