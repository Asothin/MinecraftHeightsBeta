import java.io.*;
import java.util.Properties;

import net.minecraft.client.Minecraft;

/** .minecraft/config/HeightsBeta.properties - created with defaults on first run. */
final class HBConfig {
    boolean enabled = true;
    boolean debug = false;

    static HBConfig load() {
        HBConfig c = new HBConfig();
        File f = new File(new File(Minecraft.b(), "config"), "HeightsBeta.properties");
        Properties p = new Properties();
        if (f.exists()) {
            try {
                InputStream in = new FileInputStream(f);
                try { p.load(in); } finally { in.close(); }
            } catch (IOException e) {
                HB.warn("could not read " + f + ": " + e);
            }
        }
        c.enabled = !"false".equalsIgnoreCase(p.getProperty("enabled", "true").trim());
        c.debug = "true".equalsIgnoreCase(p.getProperty("debug", "false").trim());
        if (!f.exists() || !p.containsKey("enabled") || !p.containsKey("debug")) c.save(f);
        // -Dheightsbeta.debug=true turns debug output on without changing the file
        if ("true".equalsIgnoreCase(System.getProperty("heightsbeta.debug"))) c.debug = true;
        return c;
    }

    void save(File f) {
        try {
            f.getParentFile().mkdirs();
            Writer w = new OutputStreamWriter(new FileOutputStream(f), "ISO-8859-1");
            try {
                w.write("# HeightsBeta " + HB.VERSION + " - raises the Overworld build height from 128 to 256.\n");
                w.write("#\n");
                w.write("# enabled: false turns HeightsBeta off completely (worlds stay 128 blocks tall).\n");
                w.write("#   Blocks already built above y=127 stay safe in <world>/HeightsBeta/ and come back\n");
                w.write("#   when it is turned on again.\n");
                w.write("enabled=" + enabled + "\n");
                w.write("#\n");
                w.write("# debug: true prints extra details to the game console.\n");
                w.write("debug=" + debug + "\n");
            } finally {
                w.close();
            }
        } catch (IOException e) {
            HB.warn("could not write " + f + ": " + e);
        }
    }
}
