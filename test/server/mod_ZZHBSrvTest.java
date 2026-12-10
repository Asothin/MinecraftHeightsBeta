import java.io.*;
import java.util.*;

import net.minecraft.server.MinecraftServer;

/**
 * Headless multiplayer test driver, server side (not shipped). Modes (system property hbsrv.mode):
 *   build   - HeightsBeta server: builds above y=127 near spawn, reacts to the test client
 *   verify  - HeightsBeta server restarted: the build and the client's changes are still there,
 *             and the files on disk are as expected
 *   allow   - HeightsBeta server that lets clients without HeightsBeta in: keeps changing blocks
 *   vanilla - server without HeightsBeta (only gives stone)
 * Writes "bx bz" (the test column) to hbsrv.coords for the client.
 */
public class mod_ZZHBSrvTest extends BaseModMp {
    public boolean hasClientSide() { return false; }
    String mode = System.getProperty("hbsrv.mode", "build");
    PrintWriter out;
    int passes, fails, stage, t, bx, bz, cx, cz;
    int placedT = -1, markerT = -1, torchT = -1, playerT = 0;
    Set<Object> given = new HashSet<Object>();
    int killT = -1, netherT = -1;
    boolean wasNether, backHome;
    lq pig;

    public String Version() { return "test"; }

    public mod_ZZHBSrvTest() {
        ModLoader.SetInGameHook(this, true, true);
        try { out = new PrintWriter(new FileWriter(System.getProperty("hbsrv.out"), true), true); } catch (IOException e) { throw new RuntimeException(e); }
        log("=== server mode " + mode + " ===");
    }

    void log(String s) { System.out.println("[hbsrvtest] " + s); out.println(s); }
    void check(String name, boolean ok, Object detail) {
        if (ok) passes++; else fails++;
        log((ok ? "PASS " : "FAIL ") + name + (detail == null ? "" : "  [" + detail + "]"));
        out.println("RESULT so far: " + passes + " passed, " + fails + " failed");
    }

    public void OnTickInGame(MinecraftServer s) {
        try { tick(s); } catch (Throwable e) {
            StringWriter sw = new StringWriter(); e.printStackTrace(new PrintWriter(sw));
            check("no exception (stage " + stage + ")", false, sw);
            stage = 99;
        }
    }

    void tick(MinecraftServer s) throws Exception {
        dp w = s.a(0);
        if (w == null || stage == 99) return;
        t++;
        if (stage == 0) {
            if (mode.equals("verify")) {
                // (a new world's spawn point changes when it is first saved: vanilla saves the Nether's copy last)
                BufferedReader r = new BufferedReader(new FileReader(System.getProperty("hbsrv.coords")));
                String[] p = r.readLine().trim().split(" ");
                r.close();
                bx = Integer.parseInt(p[0]); bz = Integer.parseInt(p[1]);
                cx = bx >> 4; cz = bz >> 4;
            } else {
                ay sp = w.n();
                cx = (sp.a >> 4) + 2; cz = (sp.c >> 4) + 2; // away from spawn protection (16 blocks)
                bx = cx * 16 + 4; bz = cz * 16 + 4;
                Writer cw = new FileWriter(System.getProperty("hbsrv.coords"));
                cw.write(bx + " " + bz + "\n");
                cw.close();
            }
            log("Overworld class " + w.getClass().getName() + ", test column " + bx + "," + bz);
            if (mode.equals("build") || mode.equals("allow")) build(w);
            if (mode.equals("verify")) verify(s, w);
            stage = 1;
            return;
        }
        List players = s.f.b;
        for (Object o : players) {
            dl p = (dl) o;
            if (given.add(p)) {
                p.i.a(new fy(1, 64, 0));
                if (!mode.equals("vanilla") && !mode.equals("allow")) p.a.a(bx + 2.5, 181.0, bz - 1.5, 0f, 0f);
                log("gave stone to " + p.r);
            }
        }
        if (mode.equals("build")) {
            buildMode(s, w, players);
            // after the client's second join: kill it (it respawns), then send it to the Nether and back
            dl p = players.isEmpty() ? null : (dl) players.get(0);
            if (p != null && given.size() == 2 && killT < 0) killT = t + 200;
            if (p != null && t == killT) { log("killing " + p.r); p.a((lq) null, 1000); }
            if (p != null && killT >= 0 && t > killT + 20 && netherT < 0 && p.ab > 0) {
                // respawned (this server reuses the player object): back onto the platform
                p.a.a(bx + 2.5, 181.0, bz - 1.5, 0f, 0f);
                log("respawned " + p.r + "; back on the platform");
                netherT = t + 200;
            }
            if (p != null && p.s == -1) wasNether = true;
            if (p != null && wasNether && p.s == 0 && !backHome) {
                backHome = true; // came back (through the portal it stood in): onto the platform again
                p.a.a(bx + 2.5, 181.0, bz - 1.5, 0f, 0f);
                log("back from the Nether; onto the platform");
            }
            if (p != null && netherT >= 0 && !wasNether && (t == netherT || t == netherT + 300)) { log("sending " + p.r + " to dimension " + (p.s == 0 ? -1 : 0)); s.f.f(p); }
        }
        if (mode.equals("allow") && t % 40 == 0) {
            w.e(bx + 7, 120, bz + 7, 1);
            int id = (t / 40) % 2 == 0 ? 1 : 0;
            w.e(bx + 7, 200, bz + 7, id);
            for (int y = 125; y <= 131; y++) w.e(bx + 8, y, bz + 7, 4); // mixed changes: one multi-block packet
            for (int x = 0; x < 3; x++) for (int z = 0; z < 4; z++) w.e(bx + 1 + x, 150 + (t / 40) % 3, bz - 3 + z, id == 1 ? 45 : 5); // 12: region update
        }
    }

    /** Built at startup, before any player joins. */
    void build(dp w) throws Exception {
        for (int y = 150; y <= 160; y++) w.e(bx, y, bz, 1);
        w.e(bx, 255, bz + 1, 41);
        for (int x = 2; x <= 6; x++) for (int z = -2; z <= 2; z++) w.e(bx + x, 180, bz + z, 20);
        w.e(bx + 4, 181, bz, 63);
        jh te = w.b(bx + 4, 181, bz);
        check("sign tile entity created at y=181", te instanceof pq, te);
        if (te instanceof pq) ((pq) te).a = new String[] {"HeightsBeta", "y=181", "", ""};
        w.e(bx + 6, 180, bz + 2, 1);
        w.b(bx + 6, 181, bz + 2, 50, 5);
        check("torch at y=181 stays on its stone", w.a(bx + 6, 181, bz + 2) == 50, w.a(bx + 6, 181, bz + 2));
        // pen for an animal at y=191
        int px = bx + 8, pz = bz + 8;
        w.e(px, 190, pz, 20);
        for (int y = 191; y <= 192; y++) { w.e(px - 1, y, pz, 20); w.e(px + 1, y, pz, 20); w.e(px, y, pz - 1, 20); w.e(px, y, pz + 1, 20); }
        pig = ga.a("Pig", w);
        pig.c(px + 0.5, 191.0, pz + 0.5, 0f, 0f);
        check("animal spawned at y=191", w.b(pig), null);
        // and a minecart on a block of glass at y=190: unlike animals in Beta, it never despawns
        w.e(bx + 8, 190, bz + 4, 20);
        lq cart = ga.a("Minecart", w);
        cart.c(bx + 8.5, 191.0, bz + 4.5, 0f, 0f);
        check("minecart placed at y=191", w.b(cart), null);
        check("blocks above y=127 can be set on the server", w.a(bx, 255, bz + 1) == 41 && w.a(bx, 155, bz) == 1, w.a(bx, 255, bz + 1));
        check("server Overworld is HeightsBeta's", w.getClass().getName().equals("HBWorldServer"), w.getClass().getName());
    }

    void buildMode(MinecraftServer s, dp w, List players) {
        if (placedT < 0 && w.a(bx + 3, 181, bz + 1) == 1) {
            placedT = t;
            check("client's stone placement at y=181 reached the server", true, null);
        }
        if (torchT < 0 && placedT >= 0 && w.a(bx + 6, 181, bz + 2) == 0) {
            torchT = t;
            check("client broke the torch at y=181 on the server", true, null);
        }

        if (placedT >= 0) {
            int d = t - placedT;
            if (d == 20) {
                for (int y = 200; y <= 204; y++) w.e(bx + 6, y, bz + 6, 45);
                w.e(bx, 160, bz, 0);
            } else if (d == 24) {
                w.e(bx + 1, 126, bz + 3, 5);
                for (int x = 1; x <= 8; x++) for (int z = 3; z <= 7; z++) w.e(bx + x, 210, bz + z, 5);
            } else if (d == 28) {
                w.e(bx + 2, 240, bz + 2, 57);
            } else if (d == 36) {
                w.e(bx, 230, bz, 35);
                markerT = t;
            }
        }
    }

    /** Restarted server: everything still there, files as expected. */
    void verify(MinecraftServer s, dp w) throws Exception {
        w.C.c(cx, cz); // the test column may be outside the spawn area (a new world's spawn moves on first save)
        int col = 0;
        for (int y = 150; y <= 159; y++) if (w.a(bx, y, bz) == 1) col++;
        check("after restart: stone column y=150-159", col == 10, col);
        check("after restart: y=160 removed", w.a(bx, 160, bz) == 0, w.a(bx, 160, bz));
        check("after restart: gold at y=255", w.a(bx, 255, bz + 1) == 41, w.a(bx, 255, bz + 1));
        check("after restart: client's stone at y=181", w.a(bx + 3, 181, bz + 1) == 1, w.a(bx + 3, 181, bz + 1));
        check("after restart: torch at y=181 gone", w.a(bx + 6, 181, bz + 2) == 0, w.a(bx + 6, 181, bz + 2));
        check("after restart: planks at y=210 and diamond at y=240", w.a(bx + 8, 210, bz + 7) == 5 && w.a(bx + 2, 240, bz + 2) == 57, null);
        jh te = w.b(bx + 4, 181, bz);
        check("after restart: sign text at y=181", te instanceof pq && "HeightsBeta".equals(((pq) te).a[0]), te);
        int carts = 0;
        for (Object o : w.b) { lq e = (lq) o; if ("Minecart".equals(ga.b(e)) && e.aP > bx + 7 && e.aP < bx + 10 && e.aR > bz + 3 && e.aR < bz + 6 && e.aQ > 190) carts++; }
        check("after restart: minecart at y=191", carts == 1, carts);

        // files: the vanilla chunk is vanilla, the upper half is in <world>/HeightsBeta
        File dir = new File(System.getProperty("hbsrv.world"));
        iq vanilla = readChunk(new File(dir, "region/r." + (cx >> 5) + "." + (cz >> 5) + ".mcr"), cx, cz);
        iq upper = readChunk(new File(dir, "HeightsBeta/region/r." + (cx >> 5) + "." + (cz >> 5) + ".mcr"), cx, cz);
        check("vanilla region file has the chunk", vanilla != null, null);
        check("HeightsBeta region file has the chunk's upper half", upper != null, null);
        if (vanilla == null || upper == null) return;
        iq vl = vanilla.k("Level"), ul = upper.k("Level");
        check("vanilla chunk: Blocks are 16x16x128", vl.j("Blocks").length == 32768, vl.j("Blocks").length);
        boolean tileOk = true;
        lr tiles = vl.l("TileEntities");
        for (int i = 0; i < tiles.c(); i++) if (((iq) tiles.a(i)).e("y") >= 128) tileOk = false;
        check("vanilla chunk: no tile entities above y=127", tileOk, tiles.c());
        boolean entOk = true;
        lr ents = vl.l("Entities");
        for (int i = 0; i < ents.c(); i++) { lr pos = ((iq) ents.a(i)).l("Pos"); if (((lx) pos.a(1)).a >= 128) entOk = false; }
        check("vanilla chunk: no entities above y=127", entOk, ents.c());
        byte[] ub = ul.j("Blocks");
        check("upper record: gold at y=255", ub[(4 << 11 | 5 << 7 | 127)] == 41, ub[(4 << 11 | 5 << 7 | 127)]);
        check("upper record: client's stone at y=181", ub[(7 << 11 | 5 << 7 | 53)] == 1, ub[(7 << 11 | 5 << 7 | 53)]);
        check("upper record: sign tile entity", ul.l("TileEntities").c() == 1, ul.l("TileEntities").c());
        lr ue = ul.l("Entities");
        int carts2 = 0;
        for (int i = 0; i < ue.c(); i++) if ("Minecart".equals(((iq) ue.a(i)).i("id"))) carts2++;
        check("upper record: the minecart", carts2 == 1, ue.c() + " entities, " + carts2 + " minecart");
    }

    static iq readChunk(File f, int cx, int cz) throws IOException {
        if (!f.exists()) return null;
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            raf.seek(4 * ((cx & 31) + (cz & 31) * 32));
            int off = raf.readInt();
            if (off == 0) return null;
            raf.seek((off >> 8) * 4096L);
            int len = raf.readInt();
            int ver = raf.read();
            byte[] b = new byte[len - 1];
            raf.readFully(b);
            InputStream in = ver == 1 ? new java.util.zip.GZIPInputStream(new ByteArrayInputStream(b)) : new java.util.zip.InflaterInputStream(new ByteArrayInputStream(b));
            return ag.a((DataInput) new DataInputStream(in));
        } finally {
            raf.close();
        }
    }
}
