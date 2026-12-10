import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Set;

import net.minecraft.server.MinecraftServer;

/**
 * HeightsBeta server core: startup, the hooks called from patched game code, and replacing the
 * Overworld that the server creates with a 256-tall HBWorldServer.
 *
 * HBChunk, HBStorage, HBUpper, HBRegionFile, HBMirror and HBAsm are the client's classes,
 * renamed to the server's obfuscated names when the jar is built; they call into this class
 * with the same method names as on the client.
 */
public final class HB {
    public static final String VERSION = "1.0";
    /** Version of the multiplayer messages between HeightsBeta clients and servers. */
    public static final int PROTOCOL = 1;
    public static final int TALL = 256;

    /** Core classes (Chunk, storage, ...) were patched; upper-half data is loaded and saved. */
    static boolean patched;
    /** The Overworld is 256 tall. Off if anything needed for it failed. */
    static boolean active;
    static boolean debug;
    static String offReason;
    static HBConfig config;

    /** The generated HBWorldServer class (compared by identity). */
    static Class<?> worldClass;
    private static Constructor<?> worldCtor;
    private static dp pendingAccess;
    private static int idxActiveChunks = -1, idxAmbient = -1;

    private HB() {}

    // ------------------------------------------------------------------ startup

    static void init(BaseMod mod) {
        config = HBConfig.load();
        debug = config.debug;
        ModLoader.SetInGameHook(mod, true, true); // once per game tick
        if (!config.enabled) {
            off("turned off in config/HeightsBeta.properties");
            return;
        }
        try {
            HBSPatcher.setup();
            HBSPatcher.patchCore();
            worldCtor = worldClass.getConstructor(MinecraftServer.class, om.class, String.class, int.class, long.class);
            idxActiveChunks = HBMirror.register(dj.class.getDeclaredField("P"));
            idxAmbient = HBMirror.register(dj.class.getDeclaredField("Q"));
            patched = true;
            active = true;
            info("version " + VERSION + " ready: Overworld build height " + TALL
                    + (config.allowVanillaClients ? "; players without HeightsBeta may join" : "; players need HeightsBeta " + VERSION + " (or newer) and ModLoaderMP"));
        } catch (Throwable t) {
            off("could not patch the server (" + t + ")");
            if (debug) t.printStackTrace();
        }
    }

    /** After every mod has loaded (so blocks and items added by other mods exist). */
    static void modsLoaded() {
        if (active) HBSSwaps.gameplay();
    }

    static void off(String reason) {
        active = false;
        if (offReason == null) offReason = reason;
        warn("OFF - " + reason + ". The Overworld stays at 128 blocks" + (patched ? "; blocks already saved above y=127 are kept." : "."));
    }

    static void info(String s) { MinecraftServer.a.info("[HeightsBeta] " + s); }
    static void warn(String s) { MinecraftServer.a.warning("[HeightsBeta] " + s); }

    static void tick(MinecraftServer server) {
        HBNet.tick(server);
    }

    // ------------------------------------------------------------------ the Overworld

    /**
     * Start of the WorldManager constructor, which the server runs right after creating each
     * world and before loading any part of it. The vanilla Overworld is replaced here by an
     * HBWorldServer made with the same save handler, level name and seed.
     */
    public static dp worldCreated(MinecraftServer server, dp w) {
        if (!active || w == null || w.getClass() != dp.class || w.t.g != 0) return w;
        try {
            dp tall = (dp) worldCtor.newInstance(server, w.w, levelName(w.x), 0, w.x.b());
            boolean placed = false;
            for (int i = 0; i < server.e.length; i++)
                if (server.e[i] == w) { server.e[i] = tall; placed = true; }
            if (!placed) throw new IllegalStateException("the Overworld is not in the server's world list");
            pendingAccess = tall;
            if (debug) info("spawn of the vanilla Overworld " + w.x.c() + "," + w.x.e() + "; of HeightsBeta's " + tall.x.c() + "," + tall.x.e());
            info("Overworld \"" + levelName(tall.x) + "\" is " + TALL + " blocks tall");
            return tall;
        } catch (Throwable t) {
            Throwable c = t instanceof java.lang.reflect.InvocationTargetException ? t.getCause() : t;
            off("could not create the 256-tall Overworld (" + c + ")");
            if (debug) c.printStackTrace();
            return w;
        }
    }

    /** End of the WorldManager constructor: the server adds it to the vanilla world only, so add it to ours. */
    public static void worldManagerCreated(dm m) {
        if (pendingAccess != null) {
            pendingAccess.a(m);
            pendingAccess = null;
        }
    }

    static String levelName(ct info) throws Exception {
        for (Field f : ct.class.getDeclaredFields()) {
            if (f.getType() == String.class && !Modifier.isStatic(f.getModifiers())) {
                f.setAccessible(true);
                return (String) f.get(info);
            }
        }
        throw new IllegalStateException("no level name in WorldInfo");
    }

    // ------------------------------------------------------------------ hooks called from patched code

    /** Height of a world: 256 for HeightsBeta's Overworld, 128 for everything else. */
    public static int height(dj w) {
        return w != null && w.getClass() == worldClass ? TALL : 128;
    }

    public static int maxBlockY(dj w) {
        return height(w) - 1;
    }

    /** Only clients have worlds that belong to a remote server. */
    public static boolean remoteTall(dj w) {
        return false;
    }

    /** Mob spawning: pick heights up to 256 only in chunks that have blocks above y=127. */
    public static int spawnRange(dj w, int x, int z) {
        if (height(w) == 128) return 128;
        hi c = w.b(x, z);
        return c != null && c.hbU != null ? TALL : 128;
    }

    /** BlockDoor.canPlaceBlockAt with the world's height instead of 127. */
    public static boolean doorCanPlace(na door, dj w, int x, int y, int z) {
        if (y >= maxBlockY(w)) return false;
        return w.e(x, y - 1, z) && canReplace(w, x, y, z) && canReplace(w, x, y + 1, z);
    }

    /** Block.canPlaceBlockAt (base implementation). */
    static boolean canReplace(dj w, int x, int y, int z) {
        int id = w.a(x, y, z);
        return id == 0 || na.m[id].bA.g();
    }

    /** World's private activeChunkSet, for the copied tick method. */
    public static Set worldActiveChunks(dj w) {
        return (Set) HBMirror.getL(w, idxActiveChunks);
    }

    public static int worldAmbientTick(dj w) {
        return HBMirror.getI(w, idxAmbient);
    }

    public static void setWorldAmbientTick(dj w, int v) {
        HBMirror.putI(w, v, idxAmbient);
    }

    /** Random block ticks for y 128-255: same rate per chunk as vanilla's ticks for y 0-127. */
    public static void upperTicks(dj w) {
        Set set = worldActiveChunks(w);
        for (Object o : set) {
            qa p = (qa) o;
            hi c = w.c(p.a, p.b);
            HBUpper u = c.hbU;
            if (u == null) continue;
            int cx = p.a * 16, cz = p.b * 16;
            for (int k = 0; k < 80; k++) {
                w.g = w.g * 3 + 1013904223;
                int r = w.g >> 2;
                int x = r & 15, z = r >> 8 & 15, y = 128 + (r >> 16 & 127);
                int id = u.blocks[HBUpper.index(x, y, z)] & 255;
                if (na.n[id]) na.m[id].a(w, x + cx, y, z + cz, w.r);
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
