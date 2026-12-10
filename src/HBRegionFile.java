import java.io.*;
import java.util.zip.*;

/**
 * One McRegion file (r.X.Z.mcr), the same format the base game uses: an 8 KiB header
 * (1024 sector offsets + 1024 timestamps) followed by 4 KiB sectors; each chunk is
 * stored as [int length][byte 2 = zlib][zlib data]. Unlike vanilla, records can be
 * deleted, so a chunk whose upper half becomes empty leaves nothing behind.
 * All methods are synchronized: chunks can be saved and loaded from more than one thread.
 */
final class HBRegionFile {
    private static final int SECTOR = 4096;
    private final File file;
    private RandomAccessFile raf;
    private final int[] offsets = new int[1024];
    private final int[] stamps = new int[1024];
    private boolean[] used; // per sector

    HBRegionFile(File file) throws IOException {
        this.file = file;
        if (file.exists()) open();
    }

    private void open() throws IOException {
        raf = new RandomAccessFile(file, "rw");
        if (raf.length() < 2 * SECTOR) {
            raf.seek(0);
            raf.write(new byte[2 * SECTOR]);
        }
        if ((raf.length() & (SECTOR - 1)) != 0) {
            raf.seek(raf.length());
            raf.write(new byte[(int) (SECTOR - (raf.length() & (SECTOR - 1)))]);
        }
        int sectors = (int) (raf.length() / SECTOR);
        used = new boolean[sectors];
        used[0] = used[1] = true;
        raf.seek(0);
        for (int i = 0; i < 1024; i++) {
            int o = raf.readInt();
            offsets[i] = o;
            int start = o >>> 8, count = o & 255;
            if (o != 0 && start + count <= sectors)
                for (int s = 0; s < count; s++) used[start + s] = true;
        }
        for (int i = 0; i < 1024; i++) stamps[i] = raf.readInt();
    }

    private static int slot(int cx, int cz) {
        return (cx & 31) + (cz & 31) * 32;
    }

    synchronized boolean has(int cx, int cz) {
        return raf != null && offsets[slot(cx, cz)] != 0;
    }

    /** Uncompressed stream for a chunk record, or null if there is none. */
    synchronized DataInputStream read(int cx, int cz) throws IOException {
        if (raf == null) return null;
        int o = offsets[slot(cx, cz)];
        if (o == 0) return null;
        int start = o >>> 8, count = o & 255;
        if (start + count > used.length) throw new IOException("record points past end of " + file.getName());
        raf.seek((long) start * SECTOR);
        int len = raf.readInt();
        if (len <= 1 || len > count * SECTOR) throw new IOException("bad record length " + len + " in " + file.getName());
        int type = raf.readByte();
        byte[] data = new byte[len - 1];
        raf.readFully(data);
        InputStream in = new ByteArrayInputStream(data);
        if (type == 2) in = new InflaterInputStream(in);
        else if (type == 1) in = new GZIPInputStream(in);
        else throw new IOException("unknown compression " + type + " in " + file.getName());
        return new DataInputStream(new BufferedInputStream(in));
    }

    /** Store zlib-compressed record data (without the length/type prefix). */
    synchronized void write(int cx, int cz, byte[] zlib) throws IOException {
        if (raf == null) {
            File dir = file.getParentFile();
            if (dir != null) dir.mkdirs();
            open();
        }
        int i = slot(cx, cz);
        int needed = (zlib.length + 5 + SECTOR - 1) / SECTOR;
        if (needed >= 256) throw new IOException("chunk record too large: " + zlib.length + " bytes");
        int o = offsets[i];
        int start = o >>> 8, count = o & 255;
        if (o != 0 && count == needed) {
            writeAt(start, zlib);
        } else {
            if (o != 0) for (int s = 0; s < count && start + s < used.length; s++) used[start + s] = false;
            int found = -1, run = 0;
            for (int s = 2; s < used.length; s++) {
                if (used[s]) { run = 0; continue; }
                if (run == 0) found = s;
                if (++run == needed) break;
            }
            if (run < needed) {
                found = used.length;
                boolean[] grown = new boolean[used.length + needed];
                System.arraycopy(used, 0, grown, 0, used.length);
                used = grown;
                raf.setLength((long) used.length * SECTOR);
            }
            for (int s = 0; s < needed; s++) used[found + s] = true;
            writeAt(found, zlib);
            setOffset(i, found << 8 | needed);
        }
        setStamp(i, (int) (System.currentTimeMillis() / 1000L));
    }

    private void writeAt(int sector, byte[] zlib) throws IOException {
        raf.seek((long) sector * SECTOR);
        raf.writeInt(zlib.length + 1);
        raf.writeByte(2);
        raf.write(zlib);
    }

    /** Remove a chunk record. Returns true if the region file is now empty. */
    synchronized boolean delete(int cx, int cz) throws IOException {
        if (raf == null) return true;
        int i = slot(cx, cz);
        int o = offsets[i];
        if (o != 0) {
            int start = o >>> 8, count = o & 255;
            for (int s = 0; s < count && start + s < used.length; s++) used[start + s] = false;
            setOffset(i, 0);
            setStamp(i, 0);
        }
        for (int k = 0; k < 1024; k++) if (offsets[k] != 0) return false;
        return true;
    }

    private void setOffset(int i, int v) throws IOException {
        offsets[i] = v;
        raf.seek(i * 4L);
        raf.writeInt(v);
    }

    private void setStamp(int i, int v) throws IOException {
        stamps[i] = v;
        raf.seek(SECTOR + i * 4L);
        raf.writeInt(v);
    }

    synchronized void close() throws IOException {
        if (raf != null) { raf.close(); raf = null; }
    }

    /** Close and remove the file (used when its last record was deleted). */
    synchronized void deleteFile() throws IOException {
        close();
        if (file.exists() && !file.delete()) file.deleteOnExit();
    }

    File file() { return file; }

    static byte[] compress(byte[] raw) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(raw.length / 4 + 64);
        DeflaterOutputStream d = new DeflaterOutputStream(bo);
        d.write(raw);
        d.close();
        return bo.toByteArray();
    }
}
