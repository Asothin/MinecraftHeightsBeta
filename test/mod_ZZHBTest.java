import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.zip.*;

import net.minecraft.client.Minecraft;

/**
 * Headless test driver (not shipped). Modes (system property hbtest.mode):
 *   full     - with HeightsBeta: build above 128, save, inspect files, reload, Nether round trip
 *   vanilla  - without HeightsBeta: open the same world, check it loads cleanly, change a lower block, save
 *   recheck  - with HeightsBeta again after the vanilla run: upper data still intact
 */
public class mod_ZZHBTest extends BaseMod {
    String mode = System.getProperty("hbtest.mode", "full");
    String world = System.getProperty("hbtest.world", "HBTest");
    int stage = 0, wait = 0, fails = 0, passes = 0;
    int bx, bz, gy; // test column and ground height
    PrintWriter out;
    sn testPig; lm pigChunk;
    hl drop; int portalX, portalZ; boolean quitPending;
    int gx, gz, dirtBefore; long timeBefore, standT; boolean standing; int afterBuildDone;
    int countDirt(fd w) { int n = 0; for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) if (w.a(gx + x, 220, gz + z) == 3) n++; return n; }

    public String Version() { return "test"; }

    public mod_ZZHBTest() {
        ModLoader.SetInGUIHook(this, true, false);
        ModLoader.SetInGameHook(this, true, false);
        try { out = new PrintWriter(new FileWriter(System.getProperty("hbtest.out"), true), true); } catch (IOException e) { throw new RuntimeException(e); }
        log("=== mode " + mode + " ===");
    }

    void log(String s) { System.out.println("[hbtest] " + s); out.println(s); }
    void check(String name, boolean ok, Object detail) {
        if (ok) passes++; else fails++;
        log((ok ? "PASS " : "FAIL ") + name + (detail == null ? "" : "  [" + detail + "]"));
    }
    void finish() {
        log("RESULT " + mode + ": " + passes + " passed, " + fails + " failed");
        out.flush();
        Runtime.getRuntime().halt(fails == 0 ? 0 : 1);
    }
    void fatal(Throwable t) {
        StringWriter sw = new StringWriter(); t.printStackTrace(new PrintWriter(sw));
        log("FAIL exception in stage " + stage + ": " + sw);
        fails++;
        finish();
    }

    File saves(Minecraft mc) { return new File(Minecraft.b(), "saves"); }
    File worldDir(Minecraft mc) { return new File(saves(mc), world); }

    void openWorld(Minecraft mc) {
        mc.c = new os(mc);
        mc.a(world, world, 42L);
        // the menu is closed from the in-game hook (closing it inside a GUI hook breaks other mods' GUI hooks)
    }

    boolean tall(fd w) { return w != null && w.getClass().getName().equals("HBWorld"); }

    public boolean OnTickInGUI(Minecraft mc, da gui) {
        try {
            if (quitPending) { quitPending = false; mc.a((fd) null); return true; }
            if (stage == 0) { stage = 1; openWorld(mc); }
            else if (stage == 20 && mc.f == null) { stage = 21; inspectFiles(mc); openWorld(mc); }
            else if (stage == 99 && mc.f == null) finish();
        } catch (Throwable t) { fatal(t); }
        return true;
    }

    public boolean OnTickInGame(Minecraft mc) {
        try {
            if (mc.r instanceof fu && !quitPending) mc.a((da) null); // close the title menu, as the select-world screen does
            if (++wait < 3) return true;
            fd w = mc.f;
            if (mode.equals("vanilla")) { vanillaRun(mc, w); return true; }
            if (mode.equals("recheck")) { recheckRun(mc, w); return true; }
            switch (stage) {
                case 1:
                    if (!tall(w)) { if (wait > 400) { check("Overworld replaced by 256-tall world", false, w.getClass()); finish(); } return true; }
                    stage = 2; wait = 0; return true;
                case 2:
                    if (wait < 40) return true;
                    log("screen=" + (mc.r == null ? "none" : mc.r.getClass().getName()) + " paused=" + mc.o + " time=" + w.t());
                    build(mc, w); stage = 3; wait = 0; return true;
                case 3:
                    if (w.t() - timeBefore < 400) return true; // 400 game ticks: light updates settle, random ticks run
                    afterBuild(mc, w);
                    if (!standing) {
                        mc.h.c(bx + 0.5, 201.0, bz + 0.5, 0f, 0f);
                        drop = new hl(w, bx + 0.5, 202.0, bz + 0.5, new iz(uu.m[4], 3));
                        w.b(drop);
                        standing = true; standT = w.t(); return true;
                    }
                    if (w.t() - standT < 40) return true;
                    check("player picks up an item on the build at y=201 (entity lookup above y=144)", drop.be, "item at y=" + drop.aN);
                    log("player before save y=" + mc.h.aN);
                    w.a(true, (yb) null);
                    mc.a(new fu()); quitPending = true; // quit from the GUI hook, like the pause menu does
                    stage = 20; wait = 0; return true;
                case 21:
                    if (!tall(w)) return true;
                    stage = 22; wait = 0; return true;
                case 22:
                    if (wait < 40) return true;
                    afterReload(mc, w); stage = 23; wait = 0; return true;
                case 23:
                    emptyChunkCleanup(mc, w); stage = 30; wait = 0; return true;
                case 30: {
                    // obsidian frame (4 wide, 5 tall) with portal blocks at y=181-183
                    int ptx = bx - 10, ptz = bz + 6;
                    portalX = ptx; portalZ = ptz;
                    for (int x = 0; x < 4; x++) { w.c(ptx + x, 180, ptz, 49); w.c(ptx + x, 184, ptz, 49); }
                    for (int y = 181; y < 184; y++) { w.c(ptx, y, ptz, 49); w.c(ptx + 3, y, ptz, 49); w.c(ptx + 1, y, ptz, 90); w.c(ptx + 2, y, ptz, 90); }
                    mc.h.c(ptx + 1.5, 181.0 + 1.62, ptz + 0.5, 0f, 0f);
                    mc.m(); // to the Nether
                    stage = 31; wait = 0; return true;
                }
                case 31:
                    if (wait < 40) return true;
                    nether(mc, w); stage = 32; wait = 0; return true;
                case 32:
                    // stand at the Nether coordinates of the y=181 portal, so vanilla's 128-block search reaches it
                    mc.h.c(portalX / 8.0 + 0.5, mc.h.aN - mc.h.bf, portalZ / 8.0 + 0.5, 0f, 0f);
                    mc.m(); // back to the Overworld
                    stage = 33; wait = 0; return true;
                case 33:
                    if (!tall(w)) { if (wait > 400) { check("Overworld is 256-tall again after the Nether", false, w.getClass()); stage = 34; } return true; }
                    if (wait < 40) return true;
                    check("Overworld is 256-tall again after the Nether", true, null);
                    check("blocks above y=127 still there after the Nether", w.a(bx, 200, bz) == 1 && w.a(bx, 255, bz) == 20, w.a(bx, 200, bz) + "," + w.a(bx, 255, bz));
                    check("player alive after the Nether", mc.h != null && mc.h.W() && mc.h.aI == w, null);
                    double feet = mc.h.aN - 1.62;
                    check("returned through the portal at y=181 (found above y=127)", feet >= 180.9 && feet < 184 && Math.abs(mc.h.aM - (portalX + 1.5)) < 3 && Math.abs(mc.h.aO - (portalZ + 0.5)) < 3,
                            "at " + (int) mc.h.aM + "," + feet + "," + (int) mc.h.aO + " portal " + portalX + ",181," + portalZ);
                    stage = 34; return true;
                case 34:
                    w.a(true, (yb) null);
                    mc.a(new fu()); quitPending = true; // quit from the GUI hook, like the pause menu does
                    stage = 99; return true;
            }
        } catch (Throwable t) { fatal(t); }
        return true;
    }

    // ------------------------------------------------------------------ full run

    void build(Minecraft mc, fd w) throws Exception {
        log("world=" + w.getClass().getName() + " renderGlobal=" + mc.g.getClass().getName());
        check("render grid is 16 sections tall", fieldInt(mc.g, "q") == 16, fieldInt(mc.g, "q"));
        bx = (int) Math.floor(mc.h.aM) + 20;
        bz = (int) Math.floor(mc.h.aO) + 20;
        bx = (bx & ~15) + 7; bz = (bz & ~15) + 7; // middle of a chunk
        gy = w.d(bx, bz);
        log("test column " + bx + "," + bz + " ground height " + gy);
        Writer cw = new FileWriter(System.getProperty("hbtest.column")); cw.write(bx + "," + bz + "\n"); cw.close();

        check("set block y=127", w.f(bx, 127, bz, 1), null);
        check("set block y=128", w.f(bx, 128, bz, 1), null);
        check("set block y=200", w.f(bx, 200, bz, 1), null);
        check("set block y=255", w.f(bx, 255, bz, 20), null);
        check("set block y=256 refused", !w.f(bx, 256, bz, 1), null);
        check("read back y=127/128/200/255", w.a(bx, 127, bz) == 1 && w.a(bx, 128, bz) == 1 && w.a(bx, 200, bz) == 1 && w.a(bx, 255, bz) == 20, null);
        check("height value counts upper blocks (glass doesn't block light)", w.d(bx, bz) == 201, w.d(bx, bz));

        int ix = bx + 2;
        w.f(ix, 127, bz, 0); w.f(ix, 255, bz, 0); w.f(ix, 254, bz, 0);
        check("ItemBlock places stone at y=127 (vanilla refuses)", gm.c[1].a(new iz(uu.m[1]), mc.h, w, ix, 126, bz, 1) && w.a(ix, 127, bz) == 1, null);
        check("ItemBlock places stone at y=254", gm.c[1].a(new iz(uu.m[1]), mc.h, w, ix, 253, bz, 1) && w.a(ix, 254, bz) == 1, null);
        check("ItemBlock refuses solid block at the top layer y=255", !gm.c[1].a(new iz(uu.m[1]), mc.h, w, ix, 254, bz, 1), null);

        int px = bx - 6, pz = bz - 6; // platform corner (stays inside this test's chunks)
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) w.f(px + x, 150, pz + z, 1);
        w.f(px + 3, 151, pz + 3, 50); // torch
        w.f(px + 4, 160, pz + 4, 54); // chest
        js chest = (js) w.b(px + 4, 160, pz + 4);
        chest.a(0, new iz(gm.c[264], 5));
        w.b(px + 4, 170, pz, 63, 0); // sign
        ((yk) w.b(px + 4, 170, pz)).a[0] = "HeightsBeta";
        for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) if (x != 1 || z != 1) { w.f(px + x, 151, pz + z, 1); w.f(px + x, 152, pz + z, 1); }
        sn pig = jc.a("Pig", w);
        pig.c(px + 1.5, 151.0, pz + 1.5, 0f, 0f); // walled in so it can't fall off
        check("pig spawned at y=151", w.b(pig), null);
        testPig = pig;
        pigChunk = w.b((int) Math.floor(pig.aM), (int) Math.floor(pig.aO));

        // door at y=200 (vanilla refuses anything at y>=127)
        int dx = bx - 3;
        w.f(dx, 199, bz, 1);
        check("door item places a door at y=200", gm.c[324].a(new iz(gm.c[324]), mc.h, w, dx, 199, bz, 1) && w.a(dx, 200, bz) == 64 && w.a(dx, 201, bz) == 64,
                w.a(dx, 200, bz) + "," + w.a(dx, 201, bz));

        // sapling at y=190
        int sx = bx + 4, sz = bz - 4;
        w.f(sx, 189, sz, 3);
        w.f(sx, 190, sz, 6);
        for (int i = 0; i < 20 && w.a(sx, 190, sz) == 6; i++) ((he) uu.m[6]).c(w, sx, 190, sz, new Random(i));
        check("sapling grows a tree at y=190", w.a(sx, 190, sz) == 17, w.a(sx, 190, sz));

        check("piston replaced", uu.m[33].getClass().getName().equals("HBPiston") && uu.m[29].getClass().getName().equals("HBPiston"), uu.m[33].getClass().getName());

        // items that use ItemBlock subclasses: wool, log, leaves, slab, piston, sticky piston at y=127
        int[] ids = {35, 17, 18, 44, 33, 29};
        String[] names = {"wool", "log", "leaves", "slab", "piston", "sticky piston"};
        for (int k = 0; k < ids.length; k++) {
            int x = bx - 3 + k, z = bz + 8;
            w.f(x, 126, z, 1);
            w.f(x, 127, z, 0);
            boolean ok = gm.c[ids[k]].a(new iz(uu.m[ids[k]]), mc.h, w, x, 126, z, 1) && w.a(x, 127, z) == ids[k];
            check(names[k] + " placed from its item at y=127", ok, gm.c[ids[k]].getClass().getName() + " -> " + w.a(x, 127, z));
        }

        // pistons pushing up, powered by a redstone torch beside them (checked after the world has ticked)
        pistonTest(w, bx - 4, 200);  // well above 128
        pistonTest(w, bx - 1, 126);  // pushes a block from 127 into 128
        pistonTest(w, bx + 2, 127);  // head ends up at 128, base stays at 127
        check("mushroom replaced", uu.m[39].getClass().getName().equals("HBMushroom"), uu.m[39].getClass().getName());
        boolean staleStatic = false;
        for (Field f : uu.class.getDeclaredFields())
            if (Modifier.isStatic(f.getModifiers()) && f.getType() == uu.class) { f.setAccessible(true); Object v = f.get(null); if (v != null && v.getClass() == he.class) staleStatic = true; }
        check("sapling block replaced everywhere (also used by bone meal)", uu.m[6].getClass().getName().equals("HBSapling") && !staleStatic, null);

        ew cache = new ew(w, px - 1, 149, pz - 1, px + 6, 152, pz + 6);
        check("render ChunkCache sees upper blocks", cache.a(px + 1, 150, pz + 1) == 1 && cache.a(px + 3, 151, pz + 3) == 50, null);
        check("mob spawn height range 256 in chunks with upper blocks", HB.spawnRange(w, bx, bz) == 256, HB.spawnRange(w, bx, bz));
        check("Nether-style chunk check: height() = 256", HB.height(w) == 256, null);

        // random ticks above y=127: a checkerboard of grass and dirt at y=220 in the next chunk east
        gx = (bx & ~15) + 16; gz = bz & ~15;
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) w.f(gx + x, 220, gz + z, ((x + z) & 1) == 0 ? 2 : 3);
        dirtBefore = countDirt(w);
        timeBefore = w.t();
    }

    void pistonTest(fd w, int x, int y) {
        int z = bz + 5;
        w.f(x, y + 1, z, 1);       // block to push
        w.b(x, y, z, 33, 1);       // piston facing up
        w.f(x + 1, y - 1, z, 1);   // torch support
        w.b(x + 1, y, z, 76, 5);   // redstone torch (standing) powers the piston
    }

    void checkPiston(String name, fd w, int x, int y) {
        int z = bz + 5;
        boolean ok = w.a(x, y, z) == 33 && (w.e(x, y, z) & 8) != 0 && w.a(x, y + 1, z) == 34 && w.a(x, y + 2, z) == 1;
        check(name, ok, "base " + w.a(x, y, z) + ":" + w.e(x, y, z) + " head " + w.a(x, y + 1, z) + " pushed " + w.a(x, y + 2, z));
    }

    void afterBuild(Minecraft mc, fd w) {
        if (afterBuildDone++ > 0) return;
        checkPiston("piston at y=200 extends and pushes a block to y=202", w, bx - 4, 200);
        checkPiston("piston at y=126 pushes a block from y=127 into y=128", w, bx - 1, 126);
        checkPiston("piston at y=127 extends its head into y=128", w, bx + 2, 127);
        check("world time advances (world is ticking)", w.t() > timeBefore, timeBefore + " -> " + w.t());
        int dirt = countDirt(w);
        check("random block ticks above y=127 (grass spread onto dirt at y=220)", dirt < dirtBefore, dirtBefore + " -> " + dirt);
        int px = bx - 6, pz = bz - 6;
        int ox = 0, oz = 0; boolean open = false;
        for (int x = 0; x < 5 && !open; x++) for (int z = 0; z < 5 && !open; z++) if (w.d(px + x, pz + z) == 151) { ox = px + x; oz = pz + z; open = true; }
        StringBuilder hs = new StringBuilder();
        for (int z = 0; z < 5; z++) { for (int x = 0; x < 5; x++) hs.append(w.d(px + x, pz + z)).append(' '); hs.append("| "); }
        log("platform column heights: " + hs);
        int under = w.a(eb.a, px + 2, 149, pz + 2), over = !open ? -1 : w.a(eb.a, ox, 152, oz);
        check("sky light is shaded under the platform and full above it", under < 15 && over == 15, under + " / " + over);
        int low = w.a(eb.a, px + 2, 120, pz + 2);
        check("sky light below y=128 is shaded by the platform", low < 15, low);
        int torch = w.a(eb.b, px + 3, 152, pz + 3);
        check("torch light above y=128", torch >= 13, torch);
        log("lower sky light under platform at y=120 before save: " + low);
    }

    // ------------------------------------------------------------------ files

    void inspectFiles(Minecraft mc) throws Exception {
        File wd = worldDir(mc);
        int cx = bx >> 4, cz = bz >> 4, pcx = (bx - 6) >> 4, pcz = (bz - 6) >> 4;
        nu lv = vanillaLevel(wd, pcx, pcz);
        byte[] hm = lv.j("HeightMap");
        int max = 0; for (byte b : hm) max = Math.max(max, b & 255);
        check("vanilla HeightMap stays within 0-128", max <= 128, max);
        sp tes = lv.l("TileEntities");
        boolean highTe = false; for (int i = 0; i < tes.c(); i++) if (((nu) tes.a(i)).e("y") >= 128) highTe = true;
        check("vanilla file has no tile entities at y>=128", !highTe, tes.c());
        sp ents = lv.l("Entities");
        boolean highE = false;
        for (int i = 0; i < ents.c(); i++) if (((sz) ((nu) ents.a(i)).l("Pos").a(1)).a >= 128) highE = true;
        check("vanilla file has no entities at y>=128", !highE, ents.c());
        wi sky = new wi(lv.j("SkyLight"));
        int lx = (bx - 6 + 2) & 15, lz = (bz - 6 + 2) & 15;
        check("vanilla file sky light is unshaded (as vanilla would see it)", sky.a(lx, 120, lz) == 15, sky.a(lx, 120, lz));
        check("vanilla file Blocks/Data/SkyLight/BlockLight have vanilla sizes",
                lv.j("Blocks").length == 32768 && lv.j("Data").length == 16384 && lv.j("SkyLight").length == 16384 && lv.j("BlockLight").length == 16384, null);

        File hr = new File(wd, "HeightsBeta/region/r." + (pcx >> 5) + "." + (pcz >> 5) + ".mcr");
        check("HeightsBeta region file exists", hr.exists(), hr);
        nu up = readRegion(hr, pcx, pcz);
        check("HeightsBeta record for the platform chunk", up != null, null);
        if (up != null) {
            nu ul = up.k("Level");
            byte[] blocks = ul.j("Blocks");
            check("HeightsBeta record holds the platform (y=150)", blocks[((bx - 6 + 1) & 15) << 11 | ((bz - 6 + 1) & 15) << 7 | (150 - 128)] == 1, null);
            check("HeightsBeta record holds the chest and sign", ul.l("TileEntities").c() >= 2, ul.l("TileEntities").c());
            check("HeightsBeta record holds the pig", ul.l("Entities").c() >= 1, ul.l("Entities").c());
            wi lower = new wi(ul.j("LowerSkyLight"));
            check("HeightsBeta record keeps the real (shaded) lower sky light", lower.a(lx, 120, lz) < 15, lower.a(lx, 120, lz));
        }
        int far = 0;
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            int x = cx + 4 + dx, z = cz + 4 + dz;
            File f = new File(wd, "HeightsBeta/region/r." + (x >> 5) + "." + (z >> 5) + ".mcr");
            if (f.exists() && readRegion(f, x, z) != null) far++;
        }
        check("chunks with nothing above y=127 are not saved", far == 0, far);
        File dimHb = new File(wd, "DIM-1/HeightsBeta");
        check("no HeightsBeta data for the Nether", !dimHb.exists(), null);
    }

    nu vanillaLevel(File wd, int cx, int cz) throws IOException {
        DataInputStream in = rj.c(wd, cx, cz);
        nu root = as.a((DataInput) in);
        in.close();
        return root.k("Level");
    }

    static nu readRegion(File f, int cx, int cz) throws IOException {
        if (!f.exists()) return null;
        RandomAccessFile r = new RandomAccessFile(f, "r");
        try {
            r.seek(((cx & 31) + (cz & 31) * 32) * 4L);
            int o = r.readInt();
            if (o == 0) return null;
            r.seek((long) (o >>> 8) * 4096);
            int len = r.readInt();
            int type = r.readByte();
            byte[] d = new byte[len - 1];
            r.readFully(d);
            if (type != 2) throw new IOException("type " + type);
            return as.a((DataInput) new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(d))));
        } finally { r.close(); }
    }

    // ------------------------------------------------------------------ reload, cleanup, Nether

    void afterReload(Minecraft mc, fd w) {
        check("reload: player standing on the build at y=201 (didn't fall)", mc.h.aN - 1.62 > 200.9 && mc.h.aN - 1.62 < 201.6 && mc.h.W(), "y=" + mc.h.aN + " fall=" + mc.h.bk);
        int px = bx - 6, pz = bz - 6;
        check("reload: blocks at y=127/128/200/255", w.a(bx, 127, bz) == 1 && w.a(bx, 128, bz) == 1 && w.a(bx, 200, bz) == 1 && w.a(bx, 255, bz) == 20, null);
        check("reload: platform and torch", w.a(px, 150, pz) == 1 && w.a(px + 3, 151, pz + 3) == 50, null);
        ow te = w.b(px + 4, 160, pz + 4);
        check("reload: chest with 5 diamonds", te instanceof js && ((js) te).f_(0) != null && ((js) te).f_(0).c == 264 && ((js) te).f_(0).a == 5, te);
        ow sign = w.b(px + 4, 170, pz);
        check("reload: sign text", sign instanceof yk && "HeightsBeta".equals(((yk) sign).a[0]), sign);
        boolean pig = false;
        for (Object o : w.b) if (o instanceof sn && ((sn) o).aN >= 140 && "Pig".equals(jc.b((sn) o))) pig = true;
        check("reload: pig on the platform", pig, null);
        int low = w.a(eb.a, px + 2, 120, pz + 2);
        check("reload: real shaded sky light restored below y=128", low < 15, low);
        check("reload: door at y=200", w.a(bx - 3, 200, bz) == 64, null);
        check("reload: tree at y=190", w.a(bx + 4, 190, bz - 4) == 17, null);
        checkPiston("reload: piston at y=127 still extended with its head at y=128", w, bx + 2, 127);
        checkPiston("reload: piston at y=126 and the block it pushed to y=128", w, bx - 1, 126);
    }

    void emptyChunkCleanup(Minecraft mc, fd w) throws Exception {
        int x = bx + 700, z = bz; // a chunk in another region file
        w.f(x, 140, z, 1);
        w.a(true, (yb) null);
        File f = new File(worldDir(mc), "HeightsBeta/region/r." + ((x >> 4) >> 5) + "." + ((z >> 4) >> 5) + ".mcr");
        check("record written for a single block at y=140", readRegion(f, x >> 4, z >> 4) != null, f.getName());
        w.f(x, 140, z, 0);
        w.a(true, (yb) null);
        check("record and empty region file removed when the block is gone", !f.exists() || readRegion(f, x >> 4, z >> 4) == null, f.exists() ? "file still there" : "file deleted");
    }

    void nether(Minecraft mc, fd w) {
        check("in the Nether (vanilla world, 128 tall)", w.t.g == -1 && !tall(w), w.getClass().getName() + " dim " + w.t.g);
        int x = (int) mc.h.aM, z = (int) mc.h.aO;
        check("Nether refuses blocks at y=200", !w.f(x, 200, z, 1) && w.a(x, 200, z) == 0, null);
        check("Nether height is 128", HB.height(w) == 128, null);
    }

    // ------------------------------------------------------------------ vanilla / recheck runs

    void vanillaRun(Minecraft mc, fd w) throws Exception {
        if (stage == 1) {
            if (wait < 60) return;
            int[] c = readColumn();
            bx = c[0]; bz = c[1];
            check("vanilla: world class is vanilla", w.getClass() == fd.class, w.getClass().getName());
            check("vanilla: lower block y=127 intact", w.a(bx, 127, bz) == 1, w.a(bx, 127, bz));
            check("vanilla: nothing above y=127 visible", w.a(bx, 150, bz) == 0, null);
            int px = bx - 6, pz = bz - 6;
            check("vanilla: no chest tile entity at y=160", w.b(px + 4, 160, pz + 4) == null, null);
            int sky = w.a(eb.a, px + 2, 120, pz + 2);
            check("vanilla: sky light under the (invisible) platform is unshaded", sky == 15, sky);
            w.f(px + 3, 100, pz + 3, w.a(px + 3, 100, pz + 3) == 1 ? 0 : 1); // change the lower half so vanilla re-saves the chunk
            w.a(true, (yb) null);
            mc.a(new fu()); quitPending = true; // quit from the GUI hook, like the pause menu does
            stage = 99;
        }
    }

    void recheckRun(Minecraft mc, fd w) throws Exception {
        if (stage == 1) {
            if (!tall(w)) return;
            stage = 2; wait = 0;
        } else if (stage == 2) {
            if (wait < 60) return;
            int[] c = readColumn();
            bx = c[0]; bz = c[1];
            int px = bx - 6, pz = bz - 6;
            check("recheck: upper blocks intact after a vanilla session", w.a(bx, 200, bz) == 1 && w.a(px, 150, pz) == 1, null);
            log("recheck: block changed by vanilla now " + w.a(px + 3, 100, pz + 3));
            ow te = w.b(px + 4, 160, pz + 4);
            check("recheck: chest still has its diamonds", te instanceof js && ((js) te).f_(0) != null && ((js) te).f_(0).a == 5, te);
            int low = w.a(eb.a, px + 2, 120, pz + 2);
            check("recheck: shade under the platform rebuilt", low < 15, low);
            w.a(true, (yb) null);
            mc.a(new fu()); quitPending = true; // quit from the GUI hook, like the pause menu does
            stage = 99;
        }
    }

    int[] readColumn() throws IOException {
        BufferedReader r = new BufferedReader(new FileReader(System.getProperty("hbtest.column")));
        String[] p = r.readLine().split(",");
        r.close();
        return new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1])};
    }

    static int fieldInt(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try { Field f = c.getDeclaredField(name); f.setAccessible(true); return f.getInt(o); } catch (Exception e) {}
        }
        return -1;
    }
}
