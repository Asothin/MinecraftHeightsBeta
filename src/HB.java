import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Set;

import net.minecraft.client.Minecraft;

/**
 * HeightsBeta core: startup, the hooks called from patched game code, and the per-tick work
 * (replacing RenderGlobal and a few blocks/items once, and replacing each new vanilla Overworld
 * with a 256-tall HBWorld).
 */
public final class HB {
    public static final String VERSION = "1.0";
    /** Version of the multiplayer messages between HeightsBeta clients and servers. */
    public static final int PROTOCOL = 1;
    public static final int TALL = 256;

    /** Core classes (Chunk, storage, ...) were patched; upper-half data is loaded and saved. */
    static boolean patched;
    /** 256-tall worlds are in use. Off if anything needed for them failed. */
    static boolean active;
    static boolean debug;
    static String offReason;
    /** The multiplayer World (mm) was patched: a HeightsBeta server's Overworld can be 256 tall. */
    static boolean mpPatched;

    private static boolean swapsDone, toldPlayer;
    private static fd lastWorld;
    static sn pendingTeleport;
    /** Where a vanilla Overworld first placed the player, before it ticked (see entityJoined). */
    static fd placedWorld;
    static double placedX, placedY, placedZ;
    static float placedYaw, placedPitch;
    /** The generated HBWorld class (compared by identity, so this class never links against it). */
    static Class<?> worldClass;
    private static int idxActiveChunks = -1, idxAmbient = -1;

    private HB() {}

    // ------------------------------------------------------------------ startup

    static void init(mod_HeightsBeta mod) {
        HBConfig cfg = HBConfig.load();
        debug = cfg.debug;
        ModLoader.SetInGUIHook(mod, true, false);
        ModLoader.SetInGameHook(mod, true, false);
        if (!cfg.enabled) {
            off("turned off in config/HeightsBeta.properties");
            return;
        }
        try {
            HBPatcher.setup();
            HBPatcher.patchCore();
            idxActiveChunks = HBMirror.register(fd.class.getDeclaredField("P"));
            idxAmbient = HBMirror.register(fd.class.getDeclaredField("Q"));
            patched = true;
            info("version " + VERSION + " ready: Overworld build height " + TALL);
        } catch (Throwable t) {
            off("could not patch the game (" + t + ")");
            if (debug) t.printStackTrace();
        }
    }

    static void off(String reason) {
        active = false;
        if (offReason == null) offReason = reason;
        warn("OFF - " + reason + ". Worlds stay at 128 blocks" + (patched ? "; blocks already saved above y=127 are kept." : "."));
    }

    static void info(String s) { System.out.println("[HeightsBeta] " + s); }
    static void warn(String s) { System.out.println("[HeightsBeta] WARNING: " + s); }

    // ------------------------------------------------------------------ ticks

    static void onGuiTick(Minecraft mc) {
        if (patched && !swapsDone && mc.g != null) doSwaps(mc);
        if (mc.f == null && lastWorld != null) {
            HBStorage.closeAll();
            lastWorld = null;
            if (debug) info("left world");
        }
    }

    static void onGameTick(Minecraft mc) {
        if (patched && !swapsDone && mc.g != null) {
            doSwaps(mc);
            if (active && mc.f != null) mc.g.a(mc.f); // rebuild the render grid for the world already open
        }
        fd w = mc.f;
        if (w == null) return;
        if (active && w.getClass() == fd.class && !w.B && w.t.g == 0) {
            HBWorldSwap.swap(mc);
            w = mc.f;
        }
        lastWorld = w;
        if (offReason != null && !toldPlayer && mc.v != null) {
            mc.v.a("§c[HeightsBeta] off: " + offReason);
            toldPlayer = true;
        }
    }

    static void doSwaps(Minecraft mc) {
        swapsDone = true;
        try {
            HBSwaps.renderGlobal(mc);
        } catch (Throwable t) {
            off("could not extend the render grid (" + t + ")");
            if (debug) t.printStackTrace();
            return;
        }
        active = true;
        HBSwaps.gameplay();
        if (mpPatched) installNet();
    }

    /** Multiplayer messages need ModLoaderMP; HeightsBeta itself doesn't (singleplayer works without it). */
    static void installNet() {
        try {
            Class.forName("BaseModMp", false, HB.class.getClassLoader());
        } catch (Throwable t) {
            info("ModLoaderMP is not installed: HeightsBeta servers can't be joined with 256 height");
            return;
        }
        try {
            Class.forName("HBNetClient").getMethod("install").invoke(null);
            if (debug) info("multiplayer messages registered");
        } catch (Throwable t) {
            if (t instanceof java.lang.reflect.InvocationTargetException) t = t.getCause();
            warn("multiplayer support off: could not register with ModLoaderMP (" + t + ")");
            if (debug) t.printStackTrace();
        }
    }

    // ------------------------------------------------------------------ hooks called from patched code

    /** Height of a world: 256 for HeightsBeta's Overworld (also on a HeightsBeta server), 128 for everything else. */
    public static int height(fd w) {
        if (w == null) return 128;
        if (w.getClass() == worldClass) return TALL;
        return w.B && mpPatched ? HBMp.height(w) : 128;
    }

    /** A multiplayer world whose server runs HeightsBeta (its chunks hold data above y=127). */
    public static boolean remoteTall(fd w) {
        return mpPatched && HBMp.height(w) == TALL;
    }

    public static int maxBlockY(fd w) {
        return height(w) - 1;
    }

    /** Mob spawning: pick heights up to 256 only in chunks that have blocks above y=127. */
    public static int spawnRange(fd w, int x, int z) {
        if (height(w) == 128) return 128;
        lm c = w.b(x, z);
        return c != null && c.hbU != null ? TALL : 128;
    }

    /**
     * Portal placement in a vanilla Overworld that is about to be replaced: wait, and place
     * the player once the 256-tall world exists (so portals above y=127 are found).
     */
    public static boolean deferTeleport(fd w, sn e) {
        if (!active || w.getClass() != fd.class || w.B || w.t.g != 0) return false;
        pendingTeleport = e;
        return true;
    }

    /**
     * Called from RenderGlobal's world listener whenever an entity joins a world. When a world is
     * opened, the player joins right after being placed from level.dat and before the world first
     * ticks; that position is kept for HBWorldSwap.
     */
    public static void entityJoined(sn e) {
        if (!(e instanceof gs) || e.aI == null || e.aI.getClass() != fd.class) return;
        placedWorld = e.aI;
        placedX = e.aM;
        placedY = e.aN;
        placedZ = e.aO;
        placedYaw = e.aS;
        placedPitch = e.aT;
        if (debug) info("player joined vanilla world at y=" + placedY);
    }

    /** BlockDoor.canPlaceBlockAt with the world's height instead of 127. */
    public static boolean doorCanPlace(uu door, fd w, int x, int y, int z) {
        if (y >= maxBlockY(w)) return false;
        return w.h(x, y - 1, z) && canReplace(w, x, y, z) && canReplace(w, x, y + 1, z);
    }

    /** Block.canPlaceBlockAt (base implementation). */
    static boolean canReplace(fd w, int x, int y, int z) {
        int id = w.a(x, y, z);
        return id == 0 || uu.m[id].bA.g();
    }

    /** World's private activeChunkSet, for the copied tick method. */
    public static Set worldActiveChunks(fd w) {
        return (Set) HBMirror.getL(w, idxActiveChunks);
    }

    public static int worldAmbientTick(fd w) {
        return HBMirror.getI(w, idxAmbient);
    }

    public static void setWorldAmbientTick(fd w, int v) {
        HBMirror.putI(w, v, idxAmbient);
    }

    /** Random block ticks for y 128-255: same rate per chunk as vanilla's ticks for y 0-127. */
    public static void upperTicks(fd w) {
        Set set = worldActiveChunks(w);
        for (Object o : set) {
            yy p = (yy) o;
            lm c = w.c(p.a, p.b);
            HBUpper u = c.hbU;
            if (u == null) continue;
            int cx = p.a * 16, cz = p.b * 16;
            for (int k = 0; k < 80; k++) {
                w.g = w.g * 3 + 1013904223;
                int r = w.g >> 2;
                int x = r & 15, z = r >> 8 & 15, y = 128 + (r >> 16 & 127);
                int id = u.blocks[HBUpper.index(x, y, z)] & 255;
                if (uu.n[id]) uu.m[id].a(w, x + cx, y, z + cz, w.r);
            }
        }
    }

    /** Point static fields of Block/Item that hold an old instance at its replacement. */
    static void replaceStaticRefs(Class<?> holder, Object old, Object replacement) throws Exception {
        for (Field f : holder.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
            f.setAccessible(true);
            if (f.get(null) == old) HBMirror.setStatic(f, replacement);
        }
    }
}
