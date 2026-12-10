import net.minecraft.server.MinecraftServer;

/**
 * ModLoaderMP server entry point for HeightsBeta (Overworld build height 256).
 * Installed as <server folder>/mods/server_HeightsBeta.jar.
 */
public class mod_HeightsBeta extends BaseModMp {
    public mod_HeightsBeta() {
        HB.init(this);
    }

    public String Version() {
        return "HeightsBeta " + HB.VERSION + " for Beta 1.7.3 (server)";
    }

    /** Channel name for ModLoaderMP messages (their id is its hash code); the client uses the same. */
    public String toString() {
        return "mod_HeightsBeta";
    }

    public void ModsLoaded() {
        super.ModsLoaded();
        HB.modsLoaded();
    }

    public void OnTickInGame(MinecraftServer server) {
        HB.tick(server);
    }

    public void HandleLogin(dl player) {
        HBNet.login(this, player);
    }

    public void HandlePacket(Packet230ModLoader p, dl player) {
        HBNet.packet(p, player);
    }

    /** HeightsBeta checks clients itself (see HBNet), with a clearer message and a server setting. */
    public boolean hasClientSide() {
        return false;
    }
}
