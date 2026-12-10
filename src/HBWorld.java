/**
 * The Overworld with a 256-block build height.
 *
 * This file is only a template. At startup HeightsBeta copies the World methods that
 * contain the 128 height limit from the installed World class (obfuscated name fd) into
 * this class, with the limit raised to 256, and defines the result. The copied methods
 * behave exactly like vanilla below y=128.
 */
public class HBWorld extends fd {
    public HBWorld(fd previous, xa provider) {
        super(previous, provider);
    }

    /** World.tick's block-ticking part: vanilla ticks for y 0-127, then the same rate for y 128-255. */
    protected void n() {
        hb$vanillaTick();
        HB.upperTicks(this);
    }

    /** Replaced at runtime by a copy of the vanilla method (with snow/ice allowed above y=127). */
    void hb$vanillaTick() {
        throw new IllegalStateException("HeightsBeta: World methods were not injected");
    }

    /** Stand-in for World's private chunkExists, used by the copied methods. */
    boolean hb$chunkExists(int x, int z) {
        return this.v.a(x, z);
    }
}
