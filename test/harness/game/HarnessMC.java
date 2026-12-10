public class HarnessMC extends net.minecraft.client.Minecraft {
    public HarnessMC() { super(new java.awt.Canvas(), new java.awt.Canvas(), null, 854, 480, false); this.k = new gr("HBTester", "-"); }
    public void a(mh t) {
        System.out.println("[harness] unexpected throwable report:");
        for (java.lang.reflect.Field f : t.getClass().getDeclaredFields()) {
            try { f.setAccessible(true); Object v = f.get(t); if (v instanceof Throwable) ((Throwable) v).printStackTrace(System.out); else System.out.println("  " + f.getName() + "=" + v); } catch (Exception e) {}
        }
        Runtime.getRuntime().halt(4);
    }
}
