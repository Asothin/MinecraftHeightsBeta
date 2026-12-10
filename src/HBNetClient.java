/**
 * HeightsBeta's ModLoaderMP messages on the client. Not a mod_ class: HeightsBeta registers it
 * itself, and only when ModLoaderMP is installed (singleplayer needs neither).
 *
 * toString() is the channel name: ModLoaderMP routes messages by its hash code, and the server
 * mod uses the same name.
 */
public class HBNetClient extends BaseModMp {
    /** Server -> client: "this server runs HeightsBeta" (ints: protocol, height). Client -> server: the answer. */
    static final int HELLO = 1;

    /** Register with ModLoader's mod list (ModLoaderMP hands messages to mods found there). */
    public static void install() throws Exception {
        ModLoaderMp.Init(); // also makes sure ModLoaderMP's packet is known, even with no other ModLoaderMP mod
        java.lang.reflect.Field f = ModLoader.class.getDeclaredField("modList");
        f.setAccessible(true);
        ((java.util.List<Object>) f.get(null)).add(new HBNetClient());
    }

    public String Version() {
        return HB.VERSION;
    }

    public String toString() {
        return "mod_HeightsBeta";
    }

    public void HandlePacket(Packet230ModLoader p) {
        try {
            if (p.packetType == HELLO) hello(p);
        } catch (Throwable t) {
            HB.warn("bad message from the server: " + t);
            if (HB.debug) t.printStackTrace();
        }
    }

    void hello(Packet230ModLoader p) {
        int protocol = p.dataInt != null && p.dataInt.length > 0 ? p.dataInt[0] : 0;
        int height = p.dataInt != null && p.dataInt.length > 1 ? p.dataInt[1] : 0;
        String serverVersion = p.dataString != null && p.dataString.length > 0 ? p.dataString[0] : "?";
        fd w = ModLoader.getMinecraftInstance().f;
        String problem = null;
        if (protocol != HB.PROTOCOL || height != HB.TALL)
            problem = "HeightsBeta " + HB.VERSION + " can't join a server running HeightsBeta " + serverVersion;
        else if (!HB.active || !HB.mpPatched)
            problem = "HeightsBeta is off on this client" + (HB.offReason != null ? " (" + HB.offReason + ")" : "");
        else if (!(w instanceof mm))
            problem = "no multiplayer world";
        if (problem == null) HBMp.serverIsTall((mm) w);
        HB.info("server runs HeightsBeta " + serverVersion + (problem == null ? ": build height 256" : ": " + problem));

        Packet230ModLoader r = new Packet230ModLoader();
        r.packetType = HELLO;
        r.dataInt = new int[] {HB.PROTOCOL, problem == null ? 1 : 0};
        r.dataFloat = new float[0];
        r.dataString = new String[] {HB.VERSION, problem == null ? "" : problem};
        ModLoaderMp.SendPacket(this, r);
    }
}
