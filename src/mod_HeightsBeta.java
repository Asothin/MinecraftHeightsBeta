import net.minecraft.client.Minecraft;

/** ModLoader entry point for HeightsBeta (Overworld build height 256). */
public class mod_HeightsBeta extends BaseMod {
    public mod_HeightsBeta() {
        HB.init(this);
    }

    public String Version() {
        return "HeightsBeta " + HB.VERSION + " for Beta 1.7.3";
    }

    public boolean OnTickInGUI(Minecraft mc, da screen) {
        HB.onGuiTick(mc);
        return true;
    }

    public boolean OnTickInGame(Minecraft mc) {
        HB.onGameTick(mc);
        return true;
    }
}
