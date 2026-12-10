/**
 * Block, metadata and light data for y 128-255 of one Overworld chunk.
 * Uses the same 16x16x128 layout as vanilla (index x << 11 | z << 7 | (y - 128)),
 * so it can be saved with the same NBT tag names as a vanilla chunk.
 */
public final class HBUpper {
    public final byte[] blocks;
    public final wi meta;
    public final wi sky;
    public final wi light;
    /**
     * Entities and tile entities above y=127 read from disk while the world was still a vanilla
     * World (before HeightsBeta replaces it). They are not put into that world, because it can't
     * see the blocks they stand on; they are written back unchanged if it saves the chunk.
     */
    public sp heldEntities, heldTiles;

    /** Per column (z << 4 | x): 1 + highest light-blocking y in 128-255, or 0 if none. */
    public final short[] height = new short[256];

    /** Fresh, empty upper half: all air, full sky light. */
    public HBUpper() {
        blocks = new byte[32768];
        meta = new wi(32768);
        sky = new wi(32768);
        java.util.Arrays.fill(sky.a, (byte) 0xFF);
        light = new wi(32768);
    }

    /** Upper half read from a HeightsBeta record. */
    public HBUpper(byte[] blocks, byte[] meta, byte[] sky, byte[] light) {
        this.blocks = blocks;
        this.meta = new wi(meta);
        this.sky = new wi(sky);
        this.light = new wi(light);
    }

    public static int index(int x, int y, int z) {
        return x << 11 | z << 7 | (y - 128);
    }

    /** True when every block in the upper half is air. */
    public boolean isEmpty() {
        for (int i = 0; i < blocks.length; i++) if (blocks[i] != 0) return false;
        return true;
    }
}
