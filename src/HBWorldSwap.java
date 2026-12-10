import net.minecraft.client.Minecraft;

/** Kept apart from HB so nothing links against HBWorld before HeightsBeta has defined it. */
final class HBWorldSwap {
    private HBWorldSwap() {}

    /**
     * Replace a freshly created vanilla Overworld with an HBWorld, the same way vanilla switches
     * dimensions. The vanilla World may already have ticked once or twice; if the player was standing
     * above y=127 they will have started to fall in it, so they are put back where that world first
     * placed them (recorded by HB.entityJoined before it ticked).
     */
    static void swap(Minecraft mc) {
        fd old = mc.f;
        dc p = mc.h;
        try {
            HBWorld nw = new HBWorld(old, xa.a(0));
            if (p == null) {
                mc.a(nw, "Loading level", null);
            } else {
                double x = p.aM, y = p.aN, z = p.aO;
                float yaw = p.aS, pitch = p.aT;
                boolean fromSave = HB.placedWorld == old;
                if (fromSave) {
                    x = HB.placedX;
                    y = HB.placedY;
                    z = HB.placedZ;
                    yaw = HB.placedYaw;
                    pitch = HB.placedPitch;
                }
                if (HB.debug) HB.info("swap: restore=" + fromSave + " player now y=" + p.aN + " -> y=" + y);
                old.e(p);
                p.be = false;
                mc.a(nw, "Loading level", p);
                p.aI = mc.f;
                if (p.W()) {
                    p.c(x, y - p.bf, z, yaw, pitch); // setLocationAndAngles adds the eye offset again
                    if (fromSave) {
                        p.aP = p.aQ = p.aR = 0;
                        p.bk = 0;
                    }
                    mc.f.a(p, false);
                }
                if (HB.pendingTeleport == p) new ur().a(mc.f, p);
            }
            if (HB.debug) HB.info("Overworld switched to " + HB.TALL + "-tall world");
        } catch (Throwable t) {
            HB.off("could not switch the Overworld to " + HB.TALL + " blocks (" + t + ")");
            t.printStackTrace();
        } finally {
            HB.pendingTeleport = null;
            HB.placedWorld = null;
        }
    }

}
