public class ProbeDummy {
    public int modifiers;
    public static void noop(java.lang.reflect.Field f, Object o, int v) {}
    public static Package pkg(Class<?> c) { Package p = c.getPackage(); return (p == null || p.getName().isEmpty()) ? null : p; }
    /** Windows-like (case-insensitive alphabetical) mod folder order. */
    public static java.io.File[] sortedList(java.io.File d) {
        java.io.File[] f = d.listFiles(); if (f == null) return null;
        java.util.Arrays.sort(f, (a, b) -> a.getName().compareToIgnoreCase(b.getName())); return f;
    }
}
