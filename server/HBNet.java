import java.lang.reflect.Field;
import java.util.*;
import java.util.zip.Deflater;

import net.minecraft.server.MinecraftServer;

/**
 * Multiplayer side of HeightsBeta on the server.
 *
 * Handshake: when a player logs in, the server sends HELLO (a ModLoaderMP message). A client
 * with HeightsBeta answers; from then on it gets blocks above y=127. A client that doesn't
 * answer (or can't take them) is disconnected with a message, unless the server setting
 * allowPlayersWithoutHeightsBeta is true: then it plays with the world cut off at y=127.
 *
 * Blocks above y=127 travel as vanilla map-chunk packets for y 128-255 of a chunk column, sent
 * after the vanilla packet for y 0-127 of the same column. These packets go through the same
 * queue as the vanilla chunk packets, so they arrive in order and are paced the same way.
 * Clients without HeightsBeta never receive anything at or above y=128.
 */
final class HBNet {
    static final int HELLO = 1;
    /** How long a client has to answer HELLO. */
    static final int ANSWER_TICKS = 20 * 20;
    /** Upper halves sent per player and tick, at most, and only while its chunk queue is short. */
    static final int PER_TICK = 4, QUEUE_LIMIT = 6;

    static final class Client {
        final ha handler;
        dl player;
        boolean answered, tall;
        int ticks;
        String name = "?";
        /** Overworld columns this player sees whose upper half is still to be sent. */
        final Set<qa> pending = new HashSet<qa>();
        Client(ha h) { handler = h; }
    }

    private static final Map<ha, Client> clients = new HashMap<ha, Client>();
    private static BaseModMp mod;
    private static Field csSize;

    private HBNet() {}

    static Client client(dl p) {
        return p == null || p.a == null ? null : clients.get(p.a);
    }

    /** This player's client takes blocks above y=127. */
    static boolean tall(dl p) {
        Client c = client(p);
        return c != null && c.tall;
    }

    static void info(String s) {
        HB.info(s);
    }

    // ------------------------------------------------------------------ handshake

    static void login(BaseModMp m, dl p) {
        mod = m;
        if (!HB.active || p == null || p.a == null) return;
        Client c = new Client(p.a);
        c.player = p;
        c.name = p.r;
        clients.put(p.a, c);
        Packet230ModLoader h = new Packet230ModLoader();
        h.packetType = HELLO;
        h.dataInt = new int[] {HB.PROTOCOL, HB.TALL};
        h.dataFloat = new float[0];
        h.dataString = new String[] {HB.VERSION};
        ModLoaderMp.SendPacketTo(m, p, h);
        if (HB.debug) info("sent hello to " + c.name);
    }

    static void packet(Packet230ModLoader pk, dl p) {
        if (pk.packetType != HELLO) return;
        Client c = client(p);
        if (c == null || c.answered) return;
        c.answered = true;
        c.player = p;
        int protocol = pk.dataInt != null && pk.dataInt.length > 0 ? pk.dataInt[0] : 0;
        boolean ok = pk.dataInt != null && pk.dataInt.length > 1 && pk.dataInt[1] == 1;
        String version = pk.dataString != null && pk.dataString.length > 0 ? pk.dataString[0] : "?";
        String problem = pk.dataString != null && pk.dataString.length > 1 ? pk.dataString[1] : "";
        if (protocol == HB.PROTOCOL && ok) {
            c.tall = true;
            info(c.name + " has HeightsBeta " + version + ": build height 256");
            // columns already sent before the answer came: their upper halves follow now
            if (p.s == 0) for (Object o : p.g) c.pending.add((qa) o);
            return;
        }
        String why = protocol != HB.PROTOCOL
                ? "HeightsBeta " + version + " can't join a HeightsBeta " + HB.VERSION + " server"
                : "HeightsBeta is off on the client" + (problem.length() > 0 ? " (" + problem + ")" : "");
        refuse(c, why, "Update HeightsBeta to " + HB.VERSION + " to join this server");
    }

    /** Disconnect (default) or let in a player whose client can't show blocks above y=127. */
    static void refuse(Client c, String why, String kickMessage) {
        if (HB.config.allowVanillaClients) {
            info(c.name + ": " + why + "; plays without blocks above y=127");
            return;
        }
        info(c.name + ": " + why + "; disconnected (" + HBConfig.ALLOW + "=false)");
        if (c.player != null && !c.handler.c) c.handler.a(kickMessage.length() > 100 ? kickMessage.substring(0, 100) : kickMessage);
        clients.remove(c.handler);
    }

    static void tick(MinecraftServer server) {
        if (!HB.active || clients.isEmpty()) return;
        for (Client c : new ArrayList<Client>(clients.values())) {
            if (c.handler.c) {
                clients.remove(c.handler);
                continue;
            }
            if (!c.answered) {
                if (++c.ticks == ANSWER_TICKS) {
                    c.answered = true;
                    refuse(c, "no HeightsBeta (or no ModLoaderMP) on the client",
                            "This server needs HeightsBeta " + HB.VERSION + " and ModLoaderMP (build height 256)");
                }
                continue;
            }
            if (c.tall && !c.pending.isEmpty()) sendPending(server, c);
        }
    }

    // ------------------------------------------------------------------ which columns a player sees

    /** PlayerInstance.addPlayer: the player was told about this column (its chunk packet is queued). */
    public static void watch(dl p, y inst) {
        Client c = client(p);
        if (c == null) return;
        c.player = p;
        if (c.tall && inst.a.a().getClass() == HB.worldClass) c.pending.add(inst.e);
    }

    /** PlayerInstance.removePlayer. */
    public static void unwatch(dl p, y inst) {
        Client c = client(p);
        if (c != null && inst.a.a().getClass() == HB.worldClass) c.pending.remove(inst.e);
    }

    /** Send upper halves of columns whose vanilla packet has left the player's to-do list. */
    static void sendPending(MinecraftServer server, Client c) {
        dl p = c.player;
        if (p == null || p.a != c.handler || p.s != 0) return;
        dp w = server.a(0);
        if (w == null || w.getClass() != HB.worldClass) return;
        Set<Object> waiting = new HashSet<Object>(p.f);
        int sent = 0;
        for (Iterator<qa> it = c.pending.iterator(); it.hasNext(); ) {
            qa k = it.next();
            if (waiting.contains(k)) continue;
            if (!p.g.contains(k)) { it.remove(); continue; }
            if (sent >= PER_TICK || c.handler.b() >= QUEUE_LIMIT) break;
            it.remove();
            if (sendUpper(c.handler, w, k.a, k.b, false)) sent++;
        }
    }

    /** One column's upper half (and the tile entities in it), to one client. False if nothing to send. */
    static boolean sendUpper(ha h, dp w, int cx, int cz, boolean evenIfEmpty) {
        hi c = w.c(cx, cz);
        if (c == null) return false;
        HBUpper u = c.hbU;
        boolean empty = u == null || u.isEmpty();
        if (empty && !evenIfEmpty) return false;
        h.b(upperPacket(cx, cz, empty ? new HBUpper() : u));
        if (!empty) {
            for (Object o : c.l.values()) {
                jh te = (jh) o;
                if (te.f < 128) continue;
                gt d = te.f();
                if (d != null) h.b(d);
            }
            // Entities above y=127 may have reached the client before the blocks they stand on (and
            // started falling there): send their positions again, queued after these blocks.
            for (int s = 8; s < c.m.length; s++) {
                for (Object o : c.m[s]) {
                    if (o instanceof dl && ((dl) o).a == h) continue;
                    kn t = new kn((lq) o);
                    t.k = true;
                    h.b(t);
                    if (HB.debug) HB.info("position of " + o.getClass().getName() + " at y=" + ((lq) o).aQ + " sent again after column " + cx + "," + cz);
                }
            }
        }
        return true;
    }

    /** Map-chunk packet for x/z column cx,cz and y 128-255 (blocks, metadata, block light, sky light). */
    static cs upperPacket(int cx, int cz, HBUpper u) {
        byte[] raw = new byte[81920];
        System.arraycopy(u.blocks, 0, raw, 0, 32768);
        System.arraycopy(u.meta.a, 0, raw, 32768, 16384);
        System.arraycopy(u.light.a, 0, raw, 49152, 16384);
        System.arraycopy(u.sky.a, 0, raw, 65536, 16384);
        Deflater d = new Deflater(-1);
        byte[] out;
        int n;
        try {
            d.setInput(raw);
            d.finish();
            out = new byte[raw.length + 1024];
            n = d.deflate(out);
            if (!d.finished()) throw new IllegalStateException("chunk data did not compress");
        } finally {
            d.end();
        }
        cs pk = new cs();
        pk.a = cx * 16;
        pk.b = 128;
        pk.c = cz * 16;
        pk.d = 16;
        pk.e = 128;
        pk.f = 16;
        pk.g = out;
        pk.k = true;
        try {
            if (csSize == null) {
                Field f = cs.class.getDeclaredField("h");
                f.setAccessible(true);
                csSize = f;
            }
            csSize.setInt(pk, n);
        } catch (Exception e) {
            throw new IllegalStateException("map chunk packet: " + e);
        }
        return pk;
    }

    // ------------------------------------------------------------------ block changes (PlayerInstance.flush)

    /**
     * Replaces PlayerInstance's sending of block changes (vanilla logic), so that clients
     * without HeightsBeta get nothing at or above y=128 and HeightsBeta clients get everything.
     */
    public static void flush(y p) {
        if (p.g == 0) return;
        dp w = p.a.a();
        boolean tallWorld = w.getClass() == HB.worldClass;
        if (p.g == 1) {
            int x = p.c * 16 + p.h, yy = p.j, z = p.d * 16 + p.l;
            send(p, new mn(x, yy, z, w), yy >= 128);
            if (na.p[w.a(x, yy, z)]) sendTile(p, w.b(x, yy, z));
        } else if (p.g == 10) {
            p.j = p.j / 2 * 2;
            p.k = (p.k / 2 + 1) * 2;
            int x = p.h + p.c * 16, yy = p.j, z = p.l + p.d * 16;
            int sx = p.i - p.h + 1, sy = p.k - p.j + 2, sz = p.m - p.l + 1;
            // vanilla's region packet, for y < 128 only (both ends stop its data at y=128 anyway)
            if (yy < 128) send(p, new cs(x, yy, z, sx, Math.min(sy, 128 - yy), sz, w), false);
            if (tallWorld && yy + sy > 128) {
                for (Object o : p.b) {
                    dl pl = (dl) o;
                    if (pl.g.contains(p.e) && tall(pl)) sendUpper(pl.a, w, p.c, p.d, true);
                }
            }
            List list = w.d(x, yy, z, x + sx, yy + sy, z + sz);
            for (int i = 0; i < list.size(); i++) {
                jh te = (jh) list.get(i);
                if (te.f < 128 || !tallWorld) sendTile(p, te); // upper ones already went with sendUpper
            }
        } else {
            gt all = new oq(p.c, p.d, p.f, p.g, w);
            short[] low = new short[10];
            int n = 0;
            for (int i = 0; i < p.g; i++) if ((p.f[i] & 255) < 128) low[n++] = p.f[i];
            gt lowPacket = all;
            if (n == 0) lowPacket = null;
            else if (n == 1) lowPacket = new mn(p.c * 16 + (low[0] >> 12 & 15), low[0] & 255, p.d * 16 + (low[0] >> 8 & 15), w);
            else if (n < p.g) lowPacket = new oq(p.c, p.d, low, n, w);
            for (Object o : p.b) {
                dl pl = (dl) o;
                if (!pl.g.contains(p.e)) continue;
                gt pk = tall(pl) ? all : lowPacket;
                if (pk != null) pl.a.b(pk);
            }
            for (int i = 0; i < p.g; i++) {
                int x = p.c * 16 + (p.f[i] >> 12 & 15), yy = p.f[i] & 255, z = p.d * 16 + (p.f[i] >> 8 & 15);
                if (na.p[w.a(x, yy, z)]) sendTile(p, w.b(x, yy, z));
            }
        }
        p.g = 0;
    }

    /** PlayerInstance.sendToAllPlayersWatchingChunk, optionally only to HeightsBeta clients. */
    static void send(y p, gt packet, boolean upperOnly) {
        for (Object o : p.b) {
            dl pl = (dl) o;
            if (!pl.g.contains(p.e)) continue;
            if (upperOnly && !tall(pl)) continue;
            pl.a.b(packet);
        }
    }

    static void sendTile(y p, jh te) {
        if (te == null) return;
        gt d = te.f();
        if (d != null) send(p, d, te.f >= 128);
    }
}
