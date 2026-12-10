import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/**
 * Matches obfuscated classes/members between two jars (client dir, server dir) by bytecode shape.
 * Usage:
 *   Match classes <cdir> <sdir> <mapfile> <clientClass>...     -> best server candidates per class
 *   Match members <cdir> <sdir> <mapfile> <cClass>=<sClass>... -> method/field pairing
 * mapfile: lines "client server" (class map seed); may be missing.
 */
public class Match {
    static Map<String, String> map = new HashMap<>();
    static Map<String, ClassNode> cc = new HashMap<>(), sc = new HashMap<>();

    static ClassNode load(Map<String, ClassNode> cache, String dir, String name) {
        if (cache.containsKey(name)) return cache.get(name);
        ClassNode cn = null;
        try {
            byte[] b = Files.readAllBytes(Paths.get(dir, name + ".class"));
            cn = new ClassNode();
            new ClassReader(b).accept(cn, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        } catch (IOException e) { cn = null; }
        cache.put(name, cn);
        return cn;
    }

    static boolean obf(String n) { return !n.contains("/") && n.length() <= 3; }

    /** Normalize a type/descriptor: obfuscated names through the map (client side) or as-is (server side), unknown -> ?. */
    static String norm(String desc, boolean client) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < desc.length()) {
            char ch = desc.charAt(i);
            if (ch == 'L') {
                int e = desc.indexOf(';', i);
                String n = desc.substring(i + 1, e);
                sb.append('L').append(normName(n, client)).append(';');
                i = e + 1;
            } else { sb.append(ch); i++; }
        }
        return sb.toString();
    }

    static Set<String> serverKnown;
    static String normName(String n, boolean client) {
        if (!obf(n)) return n;
        if (client) return map.containsKey(n) ? map.get(n) : "?";
        return serverKnown.contains(n) ? n : "?";
    }

    static String sig(MethodNode m, boolean client) {
        StringBuilder sb = new StringBuilder();
        sb.append(norm(m.desc, client)).append('|').append(m.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)).append('|');
        for (AbstractInsnNode in : m.instructions.toArray()) {
            int op = in.getOpcode();
            if (op < 0) continue;
            sb.append(op).append(',');
            if (in instanceof IntInsnNode) sb.append('#').append(((IntInsnNode) in).operand).append(',');
            else if (in instanceof LdcInsnNode) sb.append('$').append(((LdcInsnNode) in).cst).append(',');
            else if (in instanceof MethodInsnNode) {
                MethodInsnNode mi = (MethodInsnNode) in;
                sb.append(normName(mi.owner, client)).append(norm(mi.desc, client)).append(',');
                if (!obf(mi.owner)) sb.append(mi.name).append(',');
            } else if (in instanceof FieldInsnNode) {
                FieldInsnNode fi = (FieldInsnNode) in;
                sb.append(normName(fi.owner, client)).append(norm(fi.desc, client)).append(',');
                if (!obf(fi.owner)) sb.append(fi.name).append(',');
            } else if (in instanceof TypeInsnNode) sb.append(normName(((TypeInsnNode) in).desc, client)).append(',');
        }
        return sb.toString();
    }

    static String loose(MethodNode m, boolean client) {
        // descriptor + opcode multiset only
        int[] counts = new int[256];
        for (AbstractInsnNode in : m.instructions.toArray()) if (in.getOpcode() >= 0) counts[in.getOpcode()]++;
        return norm(m.desc, client) + Arrays.toString(counts);
    }

    public static void main(String[] a) throws Exception {
        String mode = a[0], cdir = a[1], sdir = a[2];
        File mf = new File(a[3]);
        if (mf.exists()) for (String line : Files.readAllLines(mf.toPath())) {
            String[] p = line.trim().split("\\s+");
            if (p.length == 2 && !p[0].startsWith("#")) map.put(p[0], p[1]);
        }
        serverKnown = new HashSet<>(map.values());
        if (mode.equals("classes")) {
            File[] sfiles = new File(sdir).listFiles();
            for (int k = 4; k < a.length; k++) {
                ClassNode c = load(cc, cdir, a[k]);
                Set<String> csig = new HashSet<>(), cl = new HashSet<>();
                for (MethodNode m : c.methods) { csig.add(sig(m, true)); cl.add(loose(m, true)); }
                List<String> res = new ArrayList<>();
                for (File f : sfiles) {
                    if (!f.getName().endsWith(".class")) continue;
                    String sn = f.getName().substring(0, f.getName().length() - 6);
                    if (sn.contains("$")) continue;
                    ClassNode s = load(sc, sdir, sn);
                    if (s == null) continue;
                    int exact = 0, lo = 0;
                    for (MethodNode m : s.methods) { if (csig.contains(sig(m, false))) exact++; if (cl.contains(loose(m, false))) lo++; }
                    double score = (exact * 2 + lo) / (double) (2 * Math.max(c.methods.size(), s.methods.size()) + Math.max(c.methods.size(), s.methods.size()));
                    if (exact + lo > 0) res.add(String.format("%.3f %s exact=%d loose=%d (c=%d s=%d) super=%s", score, sn, exact, lo, c.methods.size(), s.methods.size(), s.superName));
                }
                res.sort(Comparator.reverseOrder());
                System.out.println(a[k] + " (super " + c.superName + "):");
                for (int i = 0; i < Math.min(3, res.size()); i++) System.out.println("   " + res.get(i));
            }
        } else if (mode.equals("xref")) {
            // pairs given; collect member correspondences from uniquely matched methods
            List<String[]> pairs = new ArrayList<>();
            for (int k = 4; k < a.length; k++) { String[] p = a[k].split("="); pairs.add(p); map.put(p[0], p[1]); serverKnown.add(p[1]); }
            Map<String, Set<String>> corr = new TreeMap<>();
            for (String[] p : pairs) {
                ClassNode c = load(cc, cdir, p[0]), s = load(sc, sdir, p[1]);
                Map<String, List<MethodNode>> bySig = new HashMap<>();
                for (MethodNode m : s.methods) bySig.computeIfAbsent(sig(m, false), x -> new ArrayList<>()).add(m);
                for (MethodNode m : c.methods) {
                    List<MethodNode> e = bySig.get(sig(m, true));
                    if (e == null || e.size() != 1) continue;
                    MethodNode t = e.get(0);
                    corr.computeIfAbsent(p[0] + "." + m.name + m.desc, x -> new TreeSet<>()).add(p[1] + "." + t.name + t.desc);
                    AbstractInsnNode[] x = m.instructions.toArray(), y = t.instructions.toArray();
                    List<AbstractInsnNode> xs = new ArrayList<>(), ys = new ArrayList<>();
                    for (AbstractInsnNode i : x) if (i.getOpcode() >= 0) xs.add(i);
                    for (AbstractInsnNode i : y) if (i.getOpcode() >= 0) ys.add(i);
                    for (int i = 0; i < xs.size(); i++) {
                        AbstractInsnNode u = xs.get(i), v = ys.get(i);
                        if (u instanceof FieldInsnNode) {
                            FieldInsnNode fu = (FieldInsnNode) u, fv = (FieldInsnNode) v;
                            if (obf(fu.owner)) corr.computeIfAbsent("F " + fu.owner + "." + fu.name + ":" + fu.desc, z -> new TreeSet<>()).add(fv.owner + "." + fv.name + ":" + fv.desc);
                        } else if (u instanceof MethodInsnNode) {
                            MethodInsnNode mu = (MethodInsnNode) u, mv = (MethodInsnNode) v;
                            if (obf(mu.owner)) corr.computeIfAbsent("M " + mu.owner + "." + mu.name + mu.desc, z -> new TreeSet<>()).add(mv.owner + "." + mv.name + mv.desc);
                        } else if (u instanceof TypeInsnNode) {
                            String du = ((TypeInsnNode) u).desc, dv = ((TypeInsnNode) v).desc;
                            if (obf(du)) corr.computeIfAbsent("C " + du, z -> new TreeSet<>()).add(dv);
                        }
                    }
                }
            }
            for (Map.Entry<String, Set<String>> e : corr.entrySet()) System.out.println(e.getKey() + " -> " + e.getValue() + (e.getValue().size() > 1 ? "  CONFLICT" : ""));
        } else {
            for (int k = 4; k < a.length; k++) {
                String[] p = a[k].split("=");
                ClassNode c = load(cc, cdir, p[0]), s = load(sc, sdir, p[1]);
                map.put(p[0], p[1]); serverKnown.add(p[1]);
                System.out.println("== " + p[0] + " -> " + p[1]);
                Map<String, List<String>> bySig = new HashMap<>(), byLoose = new HashMap<>();
                for (MethodNode m : s.methods) {
                    bySig.computeIfAbsent(sig(m, false), x -> new ArrayList<>()).add(m.name + m.desc);
                    byLoose.computeIfAbsent(loose(m, false), x -> new ArrayList<>()).add(m.name + m.desc);
                }
                for (MethodNode m : c.methods) {
                    List<String> e = bySig.get(sig(m, true));
                    String kind = "exact";
                    if (e == null) { e = byLoose.get(loose(m, true)); kind = "loose"; }
                    String tgt = e == null ? "-" : e.toString();
                    String mark = e != null && e.size() == 1 && e.get(0).equals(m.name + norm(m.desc, true).replace("?", "?")) ? "" : " *";
                    System.out.println("  M " + m.name + m.desc + " -> " + tgt + " (" + (e == null ? "none" : kind) + ")" + (e != null && e.size() == 1 && e.get(0).startsWith(m.name + "(") ? "" : " *"));
                }
                for (FieldNode f : c.fields) {
                    List<String> cands = new ArrayList<>();
                    for (FieldNode g : s.fields) if (norm(g.desc, false).equals(norm(f.desc, true)) && (g.access & 8) == (f.access & 8)) cands.add(g.name);
                    System.out.println("  F " + f.name + ":" + f.desc + " -> " + cands + (cands.contains(f.name) ? "" : " *"));
                }
            }
        }
    }
}
