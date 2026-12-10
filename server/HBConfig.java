import java.io.*;
import java.lang.reflect.Field;
import java.util.Properties;

/** <server.jar folder>/config/HeightsBeta.properties - created with defaults on first run. */
final class HBConfig {
    boolean enabled = true;
    boolean debug = false;
    /** Let players without HeightsBeta join (they see the world only up to y=127). */
    boolean allowVanillaClients = false;

    static final String ALLOW = "allowPlayersWithoutHeightsBeta";

    /** The config folder ModLoader uses: next to server.jar. */
    static File configDir() {
        try {
            Field f = ModLoader.class.getDeclaredField("cfgdir");
            f.setAccessible(true);
            Object d = f.get(null);
            if (d instanceof File) return (File) d;
        } catch (Throwable ignored) {
        }
        try {
            String path = ModLoader.class.getProtectionDomain().getCodeSource().getLocation().toURI().getPath();
            return new File(path.substring(0, path.lastIndexOf('/')), "/config/");
        } catch (Throwable t) {
            return new File("config");
        }
    }

    static HBConfig load() {
        HBConfig c = new HBConfig();
        File f = new File(configDir(), "HeightsBeta.properties");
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
        c.allowVanillaClients = "true".equalsIgnoreCase(p.getProperty(ALLOW, "false").trim());
        if (!f.exists() || !p.containsKey("enabled") || !p.containsKey("debug") || !p.containsKey(ALLOW)) c.save(f);
        // -Dheightsbeta.debug=true turns debug output on without changing the file
        if ("true".equalsIgnoreCase(System.getProperty("heightsbeta.debug"))) c.debug = true;
        return c;
    }

    void save(File f) {
        try {
            f.getParentFile().mkdirs();
            Writer w = new OutputStreamWriter(new FileOutputStream(f), "ISO-8859-1");
            try {
                w.write("# HeightsBeta " + HB.VERSION + " (server) - raises the Overworld build height from 128 to 256.\n");
                w.write("#\n");
                w.write("# enabled: false turns HeightsBeta off completely (the Overworld stays 128 blocks tall).\n");
                w.write("#   Blocks already built above y=127 stay safe in <world>/HeightsBeta/ and come back\n");
                w.write("#   when it is turned on again.\n");
                w.write("enabled=" + enabled + "\n");
                w.write("#\n");
                w.write("# " + ALLOW + ": players need HeightsBeta " + HB.VERSION + " (or newer) and ModLoaderMP on\n");
                w.write("#   their client to see and build above y=127. false (default): players without it are\n");
                w.write("#   disconnected with a message saying so. true: they may play, but see the world only\n");
                w.write("#   up to y=127.\n");
                w.write(ALLOW + "=" + allowVanillaClients + "\n");
                w.write("#\n");
                w.write("# debug: true prints extra details to the server log.\n");
                w.write("debug=" + debug + "\n");
            } finally {
                w.close();
            }
        } catch (IOException e) {
            HB.warn("could not write " + f + ": " + e);
        }
    }
}
