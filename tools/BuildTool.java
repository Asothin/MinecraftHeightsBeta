import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Build helper (not shipped): compile stubs and ASM relocation. */
public class BuildTool {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("augment")) {
            // augment <in.class> <out.class> specs...: f:name:desc (public field), m:name:desc (method stub), public (widen all)
            ClassNode cn = new ClassNode();
            new ClassReader(Files.readAllBytes(Paths.get(a[1]))).accept(cn, 0);
            for (int i = 3; i < a.length; i++) {
                String[] p = a[i].split(":", 3);
                if (p[0].equals("f")) cn.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, p[1], p[2], null, null));
                else if (p[0].equals("m")) {
                    MethodNode m = new MethodNode(0, p[1], p[2], null, null);
                    m.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
                    m.instructions.add(new InsnNode(Opcodes.ATHROW));
                    m.maxStack = 1; m.maxLocals = 10;
                    cn.methods.add(m);
                } else if (p[0].equals("public")) {
                    cn.access = (cn.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
                    for (FieldNode f : cn.fields) f.access = (f.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED | Opcodes.ACC_SYNTHETIC)) | Opcodes.ACC_PUBLIC;
                }
            }
            ClassWriter cw = new ClassWriter(0); cn.accept(cw);
            Files.createDirectories(Paths.get(a[2]).getParent());
            Files.write(Paths.get(a[2]), cw.toByteArray());
        } else if (a[0].equals("remap")) {
            // remap <mapfile> <inDir> <outDir> <class prefixes...>: client names -> server names
            Map<String, String> m = new HashMap<>();
            for (String line : Files.readAllLines(Paths.get(a[1]))) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\\s+");
                m.put(p[0], p[1]);
            }
            SimpleRemapper r = new SimpleRemapper(m);
            int count = 0;
            for (Path p : (Iterable<Path>) Files.list(Paths.get(a[2]))::iterator) {
                String fn = p.getFileName().toString();
                if (!fn.endsWith(".class")) continue;
                String cls = fn.substring(0, fn.length() - 6);
                boolean want = false;
                for (int i = 4; i < a.length; i++) if (cls.equals(a[i]) || cls.startsWith(a[i] + "$")) want = true;
                if (!want) continue;
                ClassReader cr = new ClassReader(Files.readAllBytes(p));
                ClassWriter cw = new ClassWriter(0);
                cr.accept(new ClassRemapper(cw, r), 0);
                Files.createDirectories(Paths.get(a[3]));
                Files.write(Paths.get(a[3], fn), cw.toByteArray());
                count++;
            }
            System.out.println("remapped " + count + " classes");
        } else if (a[0].equals("linkcheck")) {
            // linkcheck <universe dirs/jars, ':'-separated> <dirs to check...>: every field/method a checked class uses must exist
            Universe u = new Universe();
            for (String e : a[1].split(":")) u.add(Paths.get(e));
            int bad = 0, refs = 0;
            for (int i = 2; i < a.length; i++) {
                for (Path p : (Iterable<Path>) Files.walk(Paths.get(a[i]))::iterator) {
                    if (!p.toString().endsWith(".class")) continue;
                    ClassNode cn = new ClassNode();
                    new ClassReader(Files.readAllBytes(p)).accept(cn, 0);
                    if (cn.name.startsWith("heightsbeta/")) continue;
                    for (MethodNode mn : cn.methods) {
                        for (AbstractInsnNode in : mn.instructions.toArray()) {
                            String owner = null, name = null, desc = null; boolean field = false;
                            if (in instanceof FieldInsnNode) { owner = ((FieldInsnNode) in).owner; name = ((FieldInsnNode) in).name; desc = ((FieldInsnNode) in).desc; field = true; }
                            else if (in instanceof MethodInsnNode) { owner = ((MethodInsnNode) in).owner; name = ((MethodInsnNode) in).name; desc = ((MethodInsnNode) in).desc; }
                            else if (in instanceof TypeInsnNode) { String t = ((TypeInsnNode) in).desc; if (!t.startsWith("[") && !t.startsWith("java/") && !t.startsWith("sun/") && u.get(t) == null) { System.out.println("MISSING class " + t + " in " + cn.name + "." + mn.name); bad++; } continue; }
                            else continue;
                            if (owner.startsWith("[") || owner.startsWith("java/") || owner.startsWith("sun/") || owner.startsWith("heightsbeta/")) continue;
                            refs++;
                            if (!u.resolve(owner, name, desc, field)) {
                                System.out.println("MISSING " + (field ? "field " : "method ") + owner + "." + name + (field ? ":" : "") + desc + "  (in " + cn.name + "." + mn.name + mn.desc + ")");
                                bad++;
                            }
                        }
                    }
                }
            }
            System.out.println("linkcheck: " + refs + " references, " + bad + " missing");
            if (bad > 0) System.exit(1);
        } else if (a[0].equals("relocate")) {
            // relocate <outDir> <inputs: dirs or jars...>
            Path out = Paths.get(a[1]);
            Remapper r = new Remapper() {
                public String map(String n) { return n.startsWith("org/objectweb/asm/") ? "heightsbeta/asm/" + n.substring(18) : n; }
            };
            int count = 0;
            for (int i = 2; i < a.length; i++) {
                Path in = Paths.get(a[i]);
                if (Files.isDirectory(in)) {
                    for (Path p : (Iterable<Path>) Files.walk(in)::iterator) {
                        if (!p.toString().endsWith(".class")) continue;
                        count += emit(out, Files.readAllBytes(p), r);
                    }
                } else {
                    try (ZipInputStream z = new ZipInputStream(new FileInputStream(in.toFile()))) {
                        for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                            if (!e.getName().endsWith(".class") || e.getName().startsWith("META-INF/") || e.getName().endsWith("module-info.class")) continue;
                            count += emit(out, z.readAllBytes(), r);
                        }
                    }
                }
            }
            System.out.println("relocated " + count + " classes");
        }
    }
    /** Class files by internal name, from dirs and jars (later entries don't replace earlier ones). */
    static class Universe {
        final Map<String, ClassNode> classes = new HashMap<>();
        void add(Path in) throws IOException {
            if (Files.isDirectory(in)) {
                for (Path p : (Iterable<Path>) Files.walk(in)::iterator) if (p.toString().endsWith(".class")) put(Files.readAllBytes(p));
            } else {
                try (ZipInputStream z = new ZipInputStream(new FileInputStream(in.toFile()))) {
                    for (ZipEntry e; (e = z.getNextEntry()) != null; ) if (e.getName().endsWith(".class") && !e.getName().endsWith("module-info.class")) put(z.readAllBytes());
                }
            }
        }
        void put(byte[] b) {
            ClassNode cn = new ClassNode();
            new ClassReader(b).accept(cn, ClassReader.SKIP_CODE);
            classes.putIfAbsent(cn.name, cn);
        }
        ClassNode get(String n) { return classes.get(n); }
        boolean resolve(String owner, String name, String desc, boolean field) {
            if (owner.startsWith("java/") || owner.startsWith("javax/")) return true;
            ClassNode c = classes.get(owner);
            if (c == null) return false;
            if (field) { for (FieldNode f : c.fields) if (f.name.equals(name) && f.desc.equals(desc)) return true; }
            else { for (MethodNode m : c.methods) if (m.name.equals(name) && m.desc.equals(desc)) return true; }
            if (c.superName != null && resolve(c.superName, name, desc, field)) return true;
            for (String i : c.interfaces) if (resolve(i, name, desc, field)) return true;
            return false;
        }
    }

    static int emit(Path out, byte[] b, Remapper r) throws IOException {
        ClassReader cr = new ClassReader(b);
        ClassWriter cw = new ClassWriter(0);
        cr.accept(new ClassRemapper(cw, r), 0);
        byte[] nb = cw.toByteArray();
        String name = new ClassReader(nb).getClassName();
        Path p = out.resolve(name + ".class");
        Files.createDirectories(p.getParent());
        Files.write(p, nb);
        return 1;
    }
}
