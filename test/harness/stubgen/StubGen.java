import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Scans class directories for references to org/lwjgl/* and generates
 * no-op stub classes so the client can boot headless for load-order probing.
 */
public class StubGen {
    static class Cls {
        String name; boolean iface; boolean exception;
        Map<String, Boolean> methods = new TreeMap<>(); // name+desc -> static
        Map<String, Boolean> fields = new TreeMap<>();  // name:desc -> static
        Set<String> ctors = new TreeSet<>();
    }
    static Map<String, Cls> classes = new TreeMap<>();

    static Cls cls(String n) {
        while (n.startsWith("[")) n = n.substring(1);
        if (n.startsWith("L") && n.endsWith(";")) n = n.substring(1, n.length() - 1);
        if (!n.startsWith("org/lwjgl/")) return null;
        Cls c = classes.get(n);
        if (c == null) { c = new Cls(); c.name = n; c.exception = n.endsWith("Exception"); classes.put(n, c); c.ctors.add("()V"); }
        return c;
    }
    static void desc(String d) {
        for (Type t : Type.getArgumentTypes(d)) typ(t);
        typ(Type.getReturnType(d));
    }
    static void typ(Type t) {
        if (t.getSort() == Type.ARRAY) t = t.getElementType();
        if (t.getSort() == Type.OBJECT) cls(t.getInternalName());
    }

    public static void main(String[] a) throws Exception {
        String out = a[0];
        for (int i = 1; i < a.length; i++) {
            Files.walk(Paths.get(a[i])).filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                try { scan(Files.readAllBytes(p)); } catch (Exception e) { throw new RuntimeException(p + ": " + e, e); }
            });
        }
        for (Cls c : classes.values()) {
            byte[] b = gen(c);
            Path p = Paths.get(out, c.name + ".class");
            Files.createDirectories(p.getParent());
            Files.write(p, b);
        }
        System.out.println("stub classes: " + classes.size());
    }

    static void scan(byte[] b) {
        ClassNode cn = new ClassNode();
        new ClassReader(b).accept(cn, 0);
        for (FieldNode f : cn.fields) typ(Type.getType(f.desc));
        for (MethodNode m : cn.methods) {
            desc(m.desc);
            for (TryCatchBlockNode t : m.tryCatchBlocks) if (t.type != null) { Cls c = cls(t.type); if (c != null) c.exception = true; }
            for (AbstractInsnNode in : m.instructions) {
                if (in instanceof MethodInsnNode) {
                    MethodInsnNode mi = (MethodInsnNode) in; Cls c = cls(mi.owner); desc(mi.desc);
                    if (c == null) continue;
                    if (mi.name.equals("<init>")) c.ctors.add(mi.desc);
                    else c.methods.put(mi.name + mi.desc, mi.getOpcode() == Opcodes.INVOKESTATIC);
                    if (mi.getOpcode() == Opcodes.INVOKEINTERFACE) c.iface = true;
                } else if (in instanceof FieldInsnNode) {
                    FieldInsnNode fi = (FieldInsnNode) in; Cls c = cls(fi.owner); typ(Type.getType(fi.desc));
                    if (c != null) c.fields.put(fi.name + ":" + fi.desc, fi.getOpcode() == Opcodes.GETSTATIC || fi.getOpcode() == Opcodes.PUTSTATIC);
                } else if (in instanceof TypeInsnNode) {
                    cls(((TypeInsnNode) in).desc);
                } else if (in instanceof LdcInsnNode && ((LdcInsnNode) in).cst instanceof Type) {
                    typ((Type) ((LdcInsnNode) in).cst);
                }
            }
        }
    }

    static byte[] gen(Cls c) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            protected String getCommonSuperClass(String x, String y) { return "java/lang/Object"; }
        };
        String sup = c.exception ? "java/lang/Exception" : "java/lang/Object";
        int acc = Opcodes.ACC_PUBLIC | (c.iface ? Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT : Opcodes.ACC_SUPER);
        cw.visit(Opcodes.V1_8, acc, c.name, null, c.iface ? "java/lang/Object" : sup, null);
        for (Map.Entry<String, Boolean> f : c.fields.entrySet()) {
            String[] p = f.getKey().split(":");
            int fa = Opcodes.ACC_PUBLIC | (f.getValue() ? Opcodes.ACC_STATIC : 0);
            if (c.iface) fa = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL;
            Object init = null;
            if (f.getValue() && p[1].length() == 1) init = defaultConst(p[1]);
            cw.visitField(fa, p[0], p[1], null, init).visitEnd();
        }
        if (!c.iface) for (String d : c.ctors) {
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", d, null, null);
            mv.visitCode(); mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, sup, "<init>", "()V", false);
            mv.visitInsn(Opcodes.RETURN); mv.visitMaxs(0, 0); mv.visitEnd();
        }
        for (Map.Entry<String, Boolean> m : c.methods.entrySet()) {
            String key = m.getKey(); int i = key.indexOf('(');
            String name = key.substring(0, i), d = key.substring(i);
            if (c.iface) {
                cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, d, null, null).visitEnd();
                continue;
            }
            int ma = Opcodes.ACC_PUBLIC | (m.getValue() ? Opcodes.ACC_STATIC : 0);
            MethodVisitor mv = cw.visitMethod(ma, name, d, null, null);
            mv.visitCode();
            Type rt = Type.getReturnType(d);
            String special = c.name + "." + name;
            if (rt.getSort() == Type.VOID) mv.visitInsn(Opcodes.RETURN);
            else if (rt.getSort() == Type.OBJECT || rt.getSort() == Type.ARRAY) {
                String rn = rt.getSort() == Type.OBJECT ? rt.getInternalName() : null;
                if (rn != null && rn.startsWith("java/nio/") && name.startsWith("create")) {
                    // BufferUtils.createXBuffer(int): real direct buffers
                    mv.visitVarInsn(Opcodes.ILOAD, 0);
                    mv.visitLdcInsn(rn);
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "StubSupport", "buf", "(ILjava/lang/String;)Ljava/lang/Object;", false);
                    mv.visitTypeInsn(Opcodes.CHECKCAST, rn);
                    mv.visitInsn(Opcodes.ARETURN);
                } else if (rn != null && rn.equals("java/lang/String")) {
                    mv.visitLdcInsn(name.equals("glGetString") ? "2.1.0 stub" : "stub");
                    mv.visitInsn(Opcodes.ARETURN);
                } else if (rn != null && rn.startsWith("org/lwjgl/") && !classes.get(rn).iface) {
                    mv.visitTypeInsn(Opcodes.NEW, rn); mv.visitInsn(Opcodes.DUP);
                    mv.visitMethodInsn(Opcodes.INVOKESPECIAL, rn, "<init>", "()V", false);
                    mv.visitInsn(Opcodes.ARETURN);
                } else if (rt.getSort() == Type.ARRAY) {
                    mv.visitInsn(Opcodes.ICONST_0);
                    Type el = rt.getElementType();
                    if (rt.getDimensions() == 1 && el.getSort() == Type.OBJECT) mv.visitTypeInsn(Opcodes.ANEWARRAY, el.getInternalName());
                    else if (rt.getDimensions() == 1) mv.visitIntInsn(Opcodes.NEWARRAY, newarrayCode(el));
                    else mv.visitInsn(Opcodes.ACONST_NULL);
                    mv.visitInsn(Opcodes.ARETURN);
                } else { mv.visitInsn(Opcodes.ACONST_NULL); mv.visitInsn(Opcodes.ARETURN); }
            } else {
                boolean one = special.equals("org/lwjgl/opengl/Display.isActive") || special.equals("org/lwjgl/opengl/Display.isCreated")
                        || special.equals("org/lwjgl/opengl/Display.isVisible");
                if (special.equals("org/lwjgl/Sys.getTime")) {
                    mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/System", "currentTimeMillis", "()J", false);
                } else if (special.equals("org/lwjgl/Sys.getTimerResolution")) {
                    mv.visitLdcInsn(1000L);
                } else {
                    switch (rt.getSort()) {
                        case Type.LONG: mv.visitInsn(Opcodes.LCONST_0); break;
                        case Type.FLOAT: mv.visitInsn(Opcodes.FCONST_0); break;
                        case Type.DOUBLE: mv.visitInsn(Opcodes.DCONST_0); break;
                        default: mv.visitInsn(one ? Opcodes.ICONST_1 : Opcodes.ICONST_0);
                    }
                }
                mv.visitInsn(rt.getOpcode(Opcodes.IRETURN));
            }
            mv.visitMaxs(0, 0); mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
    static int newarrayCode(Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN: return Opcodes.T_BOOLEAN; case Type.BYTE: return Opcodes.T_BYTE;
            case Type.CHAR: return Opcodes.T_CHAR; case Type.SHORT: return Opcodes.T_SHORT;
            case Type.LONG: return Opcodes.T_LONG; case Type.FLOAT: return Opcodes.T_FLOAT;
            case Type.DOUBLE: return Opcodes.T_DOUBLE; default: return Opcodes.T_INT;
        }
    }
    static Object defaultConst(String d) {
        switch (d.charAt(0)) { case 'J': return 0L; case 'F': return 0f; case 'D': return 0d; default: return 0; }
    }
}
