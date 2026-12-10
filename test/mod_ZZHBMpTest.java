import java.io.*;
import java.lang.reflect.*;
import java.util.*;

import net.minecraft.client.Minecraft;

/**
 * Headless multiplayer test driver, client side (not shipped). Joins a local server that runs
 * mod_ZZHBSrvTest. Modes (system property hbtest.mode):
 *   mp         - HeightsBeta client on a HeightsBeta server: sees, builds and breaks above y=127, rejoins
 *   mpkick     - client without HeightsBeta: is disconnected with a message
 *   mpallowed  - client without HeightsBeta, server allows it: plays, never gets data above y=127
 *   mpvserver  - HeightsBeta client on a server without HeightsBeta: stays 128 tall
 */
public class mod_ZZHBMpTest extends BaseModMp { // a ModLoaderMP mod, so ModLoaderMP starts even without HeightsBeta
    String mode = System.getProperty("hbtest.mode", "mp");
    String host = "localhost";
    int port = Integer.getInteger("hbtest.port", 25599);
    File coordsFile = new File(System.getProperty("hbtest.coords", "coords.txt"));
    int stage = 0, wait = 0, fails = 0, passes = 0, joins = 0;
    int bx, bz;
    boolean quitPending;
    long started = System.currentTimeMillis();
    PrintWriter out;

    public String Version() { return "test"; }

    public mod_ZZHBMpTest() {
        ModLoader.SetInGUIHook(this, true, true);   // once per game tick (not per frame)
        ModLoader.SetInGameHook(this, true, true);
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

    static Object field(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try { Field f = c.getDeclaredField(name); f.setAccessible(true); return f.get(o); } catch (NoSuchFieldException e) { } catch (Exception e) { throw new RuntimeException(e); }
        }
        return null;
    }

    boolean worldTall(fd w) {
        Object v = w == null ? null : field(w, "hbTall");
        return Boolean.TRUE.equals(v);
    }

    void join(Minecraft mc) {
        joins++;
        log("connecting to " + host + ":" + port + " (join " + joins + ")");
        mc.a(new vx(mc, host, port));
    }

    void readCoords() throws IOException {
        BufferedReader r = new BufferedReader(new FileReader(coordsFile));
        String[] p = r.readLine().trim().split(" ");
        r.close();
        bx = Integer.parseInt(p[0]);
        bz = Integer.parseInt(p[1]);
    }

    String disconnectMessage(da gui) {
        if (!(gui instanceof ex)) return null;
        return field(gui, "a") + " / " + field(gui, "i");
    }

    public boolean OnTickInGUI(Minecraft mc, da gui) {
        try {
            if (stage == 0) { stage = 1; wait = 0; readCoords(); join(mc); return true; }
            String dm = disconnectMessage(gui);
            if (dm != null && stage < 90) {
                if (mode.equals("mpkick")) {
                    check("client without HeightsBeta is disconnected with a message about HeightsBeta", dm.contains("HeightsBeta") && dm.contains("ModLoaderMP"), dm);
                    finish();
                }
                check("still connected", false, "disconnected: " + dm);
                finish();
            }
            if (quitPending) { quitPending = false; mc.a((fd) null); return true; }
            if (stage == 50 && mc.f == null && gui != null) { stage = 51; wait = 0; join(mc); }
            if (System.currentTimeMillis() - started > 240000) { check("finished in time (stage " + stage + ")", false, gui == null ? "no screen" : gui.getClass().getName()); finish(); }
        } catch (Throwable t) { fatal(t); }
        return true;
    }

    public boolean OnTickInGame(Minecraft mc) {
        try {
            fd w = mc.f;
            if (w == null || !(w instanceof mm)) return true;
            wait++;
            if (mode.equals("mpkick")) {
                if (wait > 20 * 60) { check("client without HeightsBeta is disconnected", false, "still connected after 60 s"); finish(); }
                return true;
            }
            if (mode.equals("mpallowed")) { allowed(mc, w); return true; }
            if (mode.equals("mpvserver")) { vanillaServer(mc, w); return true; }
            tallServer(mc, w);
        } catch (Throwable t) { fatal(t); }
        return true;
    }

    // ------------------------------------------------------------------ HeightsBeta client, HeightsBeta server

    int placeT;

    void tallServer(Minecraft mc, fd w) throws Exception {
        switch (stage) {
            case 1:
                if (!worldTall(w)) { if (wait > 20 * 20) { check("server's hello makes the Overworld 256 tall", false, "hbTall false after 20 s"); finish(); } return; }
                check("server's hello makes the Overworld 256 tall", true, null);
                check("Overworld is dimension 0", w.t.g == 0, w.t.g);
                stage = 2; wait = 0; return;
            case 2:
                if (wait % 10 == 0) for (Object o : w.b) { sn e = (sn) o; if (Math.abs(e.aM - (bx + 8.5)) < 2 && Math.abs(e.aO - (bz + 8.5)) < 2) log("  t=" + wait + " animal y=" + e.aN + " floor=" + w.a(bx + 8, 190, bz + 8)); }
                // the server teleports the player onto the platform at y=180 and gives it stone
                if (mc.h.aN < 175 || wait < 60) { if (wait > 20 * 40) { check("teleported to y=181", false, "y=" + mc.h.aN); finish(); } return; }
                if (w.a(bx, 255, bz + 1) == 0 && wait < 20 * 30) return; // wait for the upper half to arrive
                firstLook(mc, w, "");
                stage = 3; wait = 0; return;
            case 3: {
                if (wait < 20) return;
                iz held = mc.h.c.b();
                check("server gave stone (held item)", held != null && held.c == 1, held == null ? "nothing" : "id " + held.c);
                boolean placed = mc.c.a(mc.h, w, held, bx + 3, 180, bz + 1, 1);
                check("client places stone at y=181 on a HeightsBeta server", placed && w.a(bx + 3, 181, bz + 1) == 1, "placed=" + placed + " id=" + w.a(bx + 3, 181, bz + 1));
                mc.c.a(bx + 6, 181, bz + 2, 1);
                check("client breaks the torch at y=181", w.a(bx + 6, 181, bz + 2) == 0, "id " + w.a(bx + 6, 181, bz + 2));
                stage = 4; wait = 0; return;
            }
            case 4:
                // server confirms with a wool marker at y=230 after making its own changes above y=127
                if (w.a(bx, 230, bz) != 35) { if (wait > 20 * 40) { check("server's changes above y=127 arrive (marker)", false, "no marker"); finish(); } return; }
                if (wait < 20) return;
                check("server's marker block at y=230 arrives", true, null);
                changes(w, "");
                check("stone placed at y=181 is still there (server kept it)", w.a(bx + 3, 181, bz + 1) == 1, w.a(bx + 3, 181, bz + 1));
                check("torch at y=181 stays broken (server agreed)", w.a(bx + 6, 181, bz + 2) == 0, w.a(bx + 6, 181, bz + 2));
                // leave and join again: everything above y=127 must come back
                w.q();
                mc.a(new fu());
                quitPending = true; // quit from the GUI hook, like the pause menu does
                stage = 50; wait = 0; return;
            case 51:
                if (!worldTall(w) || mc.h.aN < 175 || wait < 60) { if (wait > 20 * 40) { check("rejoined, 256 tall", false, "y=" + mc.h.aN + " tall=" + worldTall(w)); finish(); } return; }
                if (w.a(bx, 230, bz) != 35 && wait < 20 * 30) return;
                check("rejoined and 256 tall again", true, null);
                firstLook(mc, w, " (after rejoining)");
                changes(w, " (after rejoining)");
                check("stone placed at y=181 is still there (after rejoining)", w.a(bx + 3, 181, bz + 1) == 1, w.a(bx + 3, 181, bz + 1));
                stage = 52; wait = 0; return;
            case 52:
                // the server kills the player; respawn
                if (!(mc.r instanceof ch)) { if (wait > 20 * 40) { check("death screen shown", false, mc.r); finish(); } return; }
                mc.h.p_();
                mc.a((da) null);
                stage = 53; wait = 0; return;
            case 53:
                if (mc.h.aN < 175 || wait < 60) { if (wait > 20 * 40) { check("respawned and back on the platform", false, "y=" + mc.h.aN); finish(); } return; }
                if (w.a(bx, 255, bz + 1) == 0 && wait < 20 * 30) return;
                check("respawned: still 256 tall", worldTall(w), null);
                check("respawned: gold at y=255 is visible again", w.a(bx, 255, bz + 1) == 41, w.a(bx, 255, bz + 1));
                ow te = w.b(bx + 4, 181, bz);
                Object lines = te == null ? null : field(te, "a");
                check("respawned: sign text at y=181", lines instanceof String[] && "HeightsBeta".equals(((String[]) lines)[0]), lines);
                stage = 54; wait = 0; return;
            case 54:
                // the server sends the player to the Nether
                if (w.t.g != -1) { if (wait > 20 * 40) { check("sent to the Nether", false, "dimension " + w.t.g); finish(); } return; }
                if (wait < 40) return;
                check("Nether stays 128 tall on a HeightsBeta server", !worldTall(w) && w.a((int) mc.h.aM, 130, (int) mc.h.aO) == 0, field(w, "hbTall"));
                stage = 55; wait = 0; return;
            case 55:
                if (w.t.g != 0) { if (wait > 20 * 40) { check("back from the Nether", false, "dimension " + w.t.g); finish(); } return; }
                if (wait < 40) return;
                if ((mc.h.aN < 175 || w.a(bx, 255, bz + 1) == 0) && wait < 20 * 30) return; // the server puts the player back on the platform
                check("back from the Nether: Overworld 256 tall again (same connection)", worldTall(w), field(w, "hbTall"));
                check("back from the Nether: gold at y=255 is visible", w.a(bx, 255, bz + 1) == 41, w.a(bx, 255, bz + 1));
                stage = 56; wait = 0; return;
            case 56:
                if (wait < 40) return;
                check("still connected at the end", mc.f == w && !(mc.r instanceof ex), mc.r);
                w.q();
                finish();
        }
    }

    /** What the server built before the player joined (all sent as upper halves). */
    void firstLook(Minecraft mc, fd w, String when) {
        int col = 0;
        for (int y = 150; y <= 159; y++) if (w.a(bx, y, bz) == 1) col++;
        check("stone column y=150-159 is visible" + when, col == 10, col + "/10");
        check("gold block at y=255 is visible" + when, w.a(bx, 255, bz + 1) == 41, w.a(bx, 255, bz + 1));
        int glass = 0;
        for (int x = 2; x <= 6; x++) for (int z = -2; z <= 2; z++) if (w.a(bx + x, 180, bz + z) == (x == 6 && z == 2 ? 1 : 20)) glass++;
        check("glass platform at y=180 is visible" + when, glass == 25, glass + "/25");
        ow te = w.b(bx + 4, 181, bz);
        Object lines = te == null ? null : field(te, "a");
        String first = lines instanceof String[] ? ((String[]) lines)[0] : null;
        check("sign at y=181 has its text" + when, w.a(bx + 4, 181, bz) == 63 && "HeightsBeta".equals(first), "id " + w.a(bx + 4, 181, bz) + " text " + first);
        if (when.isEmpty()) check("torch at y=181 is visible", w.a(bx + 6, 181, bz + 2) == 50, w.a(bx + 6, 181, bz + 2));
        check("player stands on the platform at y=181" + when, Math.abs(mc.h.aN - mc.h.bf - 181.0) < 0.6, "feet y=" + (mc.h.aN - mc.h.bf));
        int pigs = 0, carts = 0;
        for (Object o : w.b) {
            sn e = (sn) o;
            if (e == mc.h || e.aN < 190.5 || e.aN > 194 || e.aM < bx + 7 || e.aM > bx + 10) continue;
            if (e.aO > bz + 7 && e.aO < bz + 10) pigs++;
            if (e.aO > bz + 3 && e.aO < bz + 6) carts++;
        }
        check("minecart at y=191 is visible" + when, carts == 1, carts);
        if (pigs != 1) for (Object o : w.b) { sn e = (sn) o; log("  entity " + e.getClass().getName() + " at " + e.aM + "," + e.aN + "," + e.aO); }
        check("animal in the pen at y=191 is visible" + when, pigs == 1, pigs);
        check("open sky at y=245 is lit (upper sky light arrived)" + when, w.a(eb.a, bx, 245, bz) == 15, w.a(eb.a, bx, 245, bz));
        check("column shades the air below it (y=140, upper half)" + when, w.a(eb.a, bx, 140, bz) < 15, w.a(eb.a, bx, 140, bz));
        check("column shades the air below it (y=127, lower half)" + when, w.a(eb.a, bx, 127, bz) < 15, w.a(eb.a, bx, 127, bz));
    }

    /** The server's changes above y=127 after the player joined. */
    void changes(fd w, String when) {
        int bricks = 0;
        for (int y = 200; y <= 204; y++) if (w.a(bx + 6, y, bz + 6) == 45) bricks++;
        check("6 changes in one tick (multi-block packet) at y=160-204" + when, bricks == 5 && w.a(bx, 160, bz) == 0, bricks + "/5, y=160: " + w.a(bx, 160, bz));
        int planks = 0;
        for (int x = 1; x <= 8; x++) for (int z = 3; z <= 7; z++) if (w.a(bx + x, 210, bz + z) == 5) planks++;
        check("40 changes in one tick (region update) at y=210" + when, planks == 40, planks + "/40");
        check("single change at y=240" + when, w.a(bx + 2, 240, bz + 2) == 57, w.a(bx + 2, 240, bz + 2));
        check("lower half changed in the same region update (y=126)" + when, w.a(bx + 1, 126, bz + 3) == 5, w.a(bx + 1, 126, bz + 3));
    }

    // ------------------------------------------------------------------ client without HeightsBeta, server allows it

    void allowed(Minecraft mc, fd w) {
        if (stage == 1) {
            if (wait < 20 * 25) return; // past the server's 30 s answer timeout is checked below
            stage = 2; wait = 0;
        }
        if (stage == 2 && wait > 20 * 15) {
            check("client without HeightsBeta stays connected when allowed", mc.f == w && !(mc.r instanceof ex), mc.r);
            check("it gets nothing above y=127", w.a(bx, 150, bz) == 0 && w.a(bx, 255, bz + 1) == 0, w.a(bx, 150, bz) + "," + w.a(bx, 255, bz + 1));
            check("it gets changes below y=128 (server sets y=120)", w.a(bx + 7, 120, bz + 7) == 1, w.a(bx + 7, 120, bz + 7));
            check("it gets the lower part of mixed changes (y=125-127)", w.a(bx + 8, 125, bz + 7) == 4 && w.a(bx + 8, 127, bz + 7) == 4, w.a(bx + 8, 125, bz + 7) + "," + w.a(bx + 8, 127, bz + 7));
            Object tall = field(w, "hbTall");
            check("its world is plain vanilla (not patched)", tall == null, tall);
            w.q();
            finish();
        }
    }

    // ------------------------------------------------------------------ HeightsBeta client, server without HeightsBeta

    void vanillaServer(Minecraft mc, fd w) throws Exception {
        if (stage == 1 && wait > 20 * 15) {
            check("on a server without HeightsBeta the world stays 128 tall", !worldTall(w), field(w, "hbTall"));
            check("nothing exists above y=127 there", w.a(bx, 150, bz) == 0, w.a(bx, 150, bz));
            iz held = mc.h.c.b();
            if (held != null) mc.c.a(mc.h, w, held, bx, 127, bz - 3, 1);
            check("blocks can't be placed at y=128 there", held != null && w.a(bx, 128, bz - 3) == 0, held == null ? "no stone given" : "id " + w.a(bx, 128, bz - 3));
            check("still connected", mc.f == w && mc.r == null, mc.r);
            w.q();
            finish();
        }
    }
}
