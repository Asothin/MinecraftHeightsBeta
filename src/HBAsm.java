import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.security.ProtectionDomain;
import java.util.*;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;

/**
 * Bytecode tools shared by the client and the server mod. Nothing here names a Minecraft class:
 * the client's HBPatcher and the server's HBSPatcher say what to change.
 *
 * Nothing from Minecraft is shipped in HeightsBeta's jars: every patched class is produced at
 * startup from the class files that are actually installed. Each patch checks that the code it
 * expects is present exactly as many times as expected; if not, nothing is defined and
 * HeightsBeta stays off.
 */
final class HBAsm implements Opcodes {
    static ClassLoader loader;
    static ProtectionDomain domain;
    private static Method defineMethod, findLoadedMethod;

    private HBAsm() {}

    /** Classes are read from and defined into the loader of the given game class. */
    static void setup(Class<?> anchor) throws Exception {
        loader = anchor.getClassLoader();
        domain = anchor.getProtectionDomain();
        defineMethod = ClassLoader.class.getDeclaredMethod("defineClass", String.class, byte[].class, int.class, int.class, ProtectionDomain.class);
        defineMethod.setAccessible(true);
        findLoadedMethod = ClassLoader.class.getDeclaredMethod("findLoadedClass", String.class);
        findLoadedMethod.setAccessible(true);
    }

    static boolean isLoaded(String name) throws Exception {
        return findLoadedMethod.invoke(loader, name) != null;
    }

    /** Throws if any of the classes (to be patched in place) is already loaded. */
    static void requireNotLoaded(String[] names) throws Exception {
        List<String> early = new ArrayList<String>();
        for (String c : names) if (isLoaded(c)) early.add(c);
        if (!early.isEmpty())
            throw new IllegalStateException("another mod loaded " + early + " before HeightsBeta could patch them");
    }

    static byte[] bytes(String resource) throws IOException {
        InputStream in = loader.getResourceAsStream(resource);
        if (in == null) throw new IOException("missing " + resource);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int k;
            while ((k = in.read(buf)) > 0) bo.write(buf, 0, k);
            return bo.toByteArray();
        } finally {
            in.close();
        }
    }

    static Class<?> define(String name, byte[] b) throws Exception {
        try {
            return (Class<?>) defineMethod.invoke(loader, name, b, 0, b.length, domain);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof Exception) throw (Exception) c;
            throw new RuntimeException(c);
        }
    }

    static ClassNode node(byte[] b) {
        ClassNode cn = new ClassNode();
        new ClassReader(b).accept(cn, ClassReader.SKIP_FRAMES);
        return cn;
    }

    /** Written without stack map frames; callers keep the class version at 49 (Java 5) where none are needed. */
    static byte[] write(ClassNode cn) {
        if (cn.version > V1_5) cn.version = V1_5;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        return cw.toByteArray();
    }

    static MethodNode method(ClassNode cn, String name, String desc) {
        MethodNode m = findMethod(cn, name, desc);
        if (m == null) throw new IllegalStateException(cn.name + "." + name + desc + " not found");
        return m;
    }

    static MethodNode findMethod(ClassNode cn, String name, String desc) {
        for (MethodNode m : cn.methods) if (m.name.equals(name) && m.desc.equals(desc)) return m;
        return null;
    }

    static void removeMethod(ClassNode cn, String name, String desc) {
        for (Iterator<MethodNode> it = cn.methods.iterator(); it.hasNext(); ) {
            MethodNode m = it.next();
            if (m.name.equals(name) && m.desc.equals(desc)) it.remove();
        }
    }

    static void expect(String what, int got, int want) {
        if (got != want) throw new IllegalStateException(what + ": expected " + want + " match(es), found " + got);
    }

    static MethodNode copy(MethodNode m) {
        MethodNode c = new MethodNode(m.access, m.name, m.desc, m.signature, m.exceptions.toArray(new String[0]));
        m.accept(c);
        return c;
    }

    /** Instructions to put in place of a matched one. */
    interface Repl { InsnList make(); }

    /** Replace every int constant (bipush/sipush) equal to value with the given instructions. */
    static int replaceConst(MethodNode m, int value, Repl r) {
        int n = 0;
        for (AbstractInsnNode in : m.instructions.toArray()) {
            if ((in.getOpcode() == BIPUSH || in.getOpcode() == SIPUSH) && ((IntInsnNode) in).operand == value) {
                m.instructions.insert(in, r.make());
                m.instructions.remove(in);
                n++;
            }
        }
        return n;
    }

    static Repl constant(final int v) {
        return new Repl() { public InsnList make() { InsnList l = new InsnList(); l.add(new IntInsnNode(SIPUSH, v)); return l; } };
    }

    /** Push a local (the world) and call a static hook taking it and returning int. */
    static Repl hook(final int local, final String owner, final String name, final String desc) {
        return new Repl() {
            public InsnList make() {
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, local));
                l.add(new MethodInsnNode(INVOKESTATIC, owner, name, desc, false));
                return l;
            }
        };
    }

    /** Local slot of the first parameter of the given class, or -1. */
    static int paramLocal(MethodNode m, String internalName) {
        int slot = (m.access & ACC_STATIC) != 0 ? 0 : 1;
        for (Type t : Type.getArgumentTypes(m.desc)) {
            if (t.getSort() == Type.OBJECT && t.getInternalName().equals(internalName)) return slot;
            slot += t.getSize();
        }
        return -1;
    }

    /** Insert code before every return instruction of a method; returns how many. */
    static int beforeReturns(MethodNode m, Repl r) {
        int n = 0;
        for (AbstractInsnNode in : m.instructions.toArray()) {
            int op = in.getOpcode();
            if (op >= IRETURN && op <= RETURN) {
                m.instructions.insertBefore(in, r.make());
                n++;
            }
        }
        return n;
    }

    // ================================================================== subclass copies

    interface MethodPatch {
        /** Patch a copied method in place; return the number of changes made. */
        int apply(MethodNode copy);
    }

    /**
     * Define "name extends original", overriding the methods that the patch changes (or all
     * methods, if full) plus every private method they need. Private fields of the original
     * are reached through HBMirror on the original field's own slot.
     */
    static Class<?> subclassCopy(String original, String name, boolean full, MethodPatch patch) throws Exception {
        return subclassCopy(original, original, name, full, patch);
    }

    /**
     * As above, but the new class extends base while its methods are copied from source, which is
     * base itself or one of its superclasses (e.g. ItemCloth gets ItemBlock's placement method).
     * Refused if a class between base and source overrides a copied method.
     */
    static Class<?> subclassCopy(String base, String original, String name, boolean full, MethodPatch patch) throws Exception {
        ClassNode src = node(bytes(original + ".class"));
        Class<?> origClass = Class.forName(original.replace('/', '.'), false, loader);
        Class<?> baseClass = Class.forName(base.replace('/', '.'), false, loader);
        boolean inherited = !base.equals(original);

        Map<String, MethodNode> copies = new LinkedHashMap<String, MethodNode>();
        Map<String, MethodNode> all = new LinkedHashMap<String, MethodNode>();
        for (MethodNode m : src.methods) {
            if (m.name.startsWith("<")) continue;
            if ((m.access & (ACC_ABSTRACT | ACC_NATIVE)) != 0) continue;
            MethodNode c = copy(m);
            int k = patch.apply(c);
            all.put(m.name + m.desc, c);
            if (full || k > 0) copies.put(m.name + m.desc, c);
        }
        if (copies.isEmpty()) throw new IllegalStateException(original + ": nothing to patch");

        // Close over private methods. A copy must include:
        //  - every private method a copied method calls (the subclass can't call the original's), and
        //  - every method, private or not, that calls a copied private method (otherwise the original
        //    caller keeps calling the original, unpatched private method).
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Map.Entry<String, MethodNode> e : all.entrySet()) {
                if (copies.containsKey(e.getKey())) continue;
                MethodNode m = e.getValue();
                boolean need = false;
                if ((m.access & ACC_PRIVATE) != 0)
                    for (MethodNode c : copies.values()) if (calls(c, original, e.getKey())) { need = true; break; }
                if (!need)
                    for (String k : copies.keySet())
                        if ((copies.get(k).access & ACC_PRIVATE) != 0 && calls(m, original, k)) { need = true; break; }
                if (need) { copies.put(e.getKey(), m); changed = true; }
            }
        }
        if (inherited) {
            for (MethodNode c : copies.values()) {
                if ((c.access & ACC_PRIVATE) != 0) continue;
                for (Class<?> k = baseClass; k != origClass && k != null; k = k.getSuperclass())
                    for (java.lang.reflect.Method dm : k.getDeclaredMethods())
                        if (dm.getName().equals(c.name) && Type.getMethodDescriptor(dm).equals(c.desc))
                            throw new IllegalStateException(k.getName() + " overrides " + c.name + c.desc);
            }
        }

        ClassNode sh = new ClassNode();
        sh.version = src.version > V1_5 ? V1_5 : src.version;
        sh.access = ACC_PUBLIC | ACC_SUPER;
        sh.name = name;
        sh.superName = base;
        sh.interfaces = new ArrayList<String>();

        Set<String> privFields = new HashSet<String>();
        for (FieldNode f : src.fields) if ((f.access & ACC_PRIVATE) != 0) privFields.add(f.name + ":" + f.desc);

        for (MethodNode c : copies.values()) {
            if ((c.access & ACC_STATIC) != 0 && (c.access & ACC_PRIVATE) == 0)
                throw new IllegalStateException(original + "." + c.name + c.desc + " is static and can't be overridden");
            if ((c.access & ACC_FINAL) != 0 && (c.access & ACC_PRIVATE) == 0)
                throw new IllegalStateException(original + "." + c.name + c.desc + " is final");
            mirrorPrivateFields(c, original, origClass, privFields);
            for (AbstractInsnNode in : c.instructions.toArray()) {
                if (in instanceof MethodInsnNode) {
                    MethodInsnNode mi = (MethodInsnNode) in;
                    String key = mi.name + mi.desc;
                    if (mi.owner.equals(original) && all.containsKey(key) && (all.get(key).access & ACC_PRIVATE) != 0) {
                        mi.owner = name; // copied private method
                    } else if (mi.getOpcode() == INVOKESPECIAL && !mi.name.equals("<init>") && !mi.owner.equals(name)
                            && (inherited || (!mi.owner.equals(original) && all.containsKey(key)))) {
                        throw new IllegalStateException(original + "." + c.name + " makes a super call that a subclass can't reproduce");
                    }
                }
            }
            sh.methods.add(c);
        }
        return define(name, write(sh));
    }

    /** Route a copied method's access to private instance fields of owner through HBMirror (the original field's slot). */
    static void mirrorPrivateFields(MethodNode c, String owner, Class<?> ownerClass, Set<String> privFields) throws Exception {
        for (AbstractInsnNode in : c.instructions.toArray()) {
            if (!(in instanceof FieldInsnNode) || !((FieldInsnNode) in).owner.equals(owner)) continue;
            FieldInsnNode f = (FieldInsnNode) in;
            if (!privFields.contains(f.name + ":" + f.desc)) continue;
            if (f.getOpcode() == GETSTATIC || f.getOpcode() == PUTSTATIC)
                throw new IllegalStateException(owner + " uses private static field " + f.name);
            int idx = HBMirror.register(ownerClass.getDeclaredField(f.name));
            Type t = Type.getType(f.desc);
            char k = t.getSort() == Type.OBJECT || t.getSort() == Type.ARRAY ? 'L' : f.desc.charAt(0);
            String vd = k == 'L' ? "Ljava/lang/Object;" : String.valueOf(k);
            InsnList l = new InsnList();
            l.add(new LdcInsnNode(idx));
            if (f.getOpcode() == GETFIELD) {
                l.add(new MethodInsnNode(INVOKESTATIC, "HBMirror", "get" + k, "(Ljava/lang/Object;I)" + vd, false));
                if (k == 'L') l.add(new TypeInsnNode(CHECKCAST, t.getInternalName()));
            } else {
                l.add(new MethodInsnNode(INVOKESTATIC, "HBMirror", "put" + k, "(Ljava/lang/Object;" + vd + "I)V", false));
            }
            c.instructions.insert(in, l);
            c.instructions.remove(in);
        }
    }

    static Set<String> privateFields(ClassNode cn) {
        Set<String> s = new HashSet<String>();
        for (FieldNode f : cn.fields) if ((f.access & ACC_PRIVATE) != 0) s.add(f.name + ":" + f.desc);
        return s;
    }

    static boolean calls(MethodNode m, String owner, String key) {
        for (AbstractInsnNode in : m.instructions.toArray())
            if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals(owner)
                    && (((MethodInsnNode) in).name + ((MethodInsnNode) in).desc).equals(key)) return true;
        return false;
    }

    /** Define a renamed copy of a whole class (same superclass), with a patch applied to every method. */
    static Class<?> renamedCopy(String original, String name, MethodPatch patch) throws Exception {
        ClassNode renamed = new ClassNode();
        new ClassReader(bytes(original + ".class")).accept(new ClassRemapper(renamed, new SimpleRemapper(original, name)), ClassReader.SKIP_FRAMES);
        for (MethodNode m : renamed.methods) patch.apply(m);
        return define(name, write(renamed));
    }

    // ================================================================== World method copies

    /**
     * Copy World methods (from worldName) into target, replacing the 128 height limit
     * (128 and 127) with what the two Repl give.
     *
     * Each method is added as an override, except where target already declares it (it
     * then gets the copy under the name prefix + name, and target's own calls to the World
     * version through super are pointed at that copy). Private World fields and methods
     * the copies use go through the given mapper.
     */
    static void copyWorldMethods(ClassNode target, ClassNode world, String[][] methods, Repl to128, Repl to127,
                                 String prefix, PrivateMapper privates) {
        for (String[] nd : methods) {
            MethodNode c = copy(method(world, nd[0], nd[1]));
            int k = replaceConst(c, 128, to128) + replaceConst(c, 127, to127);
            if (k == 0) throw new IllegalStateException("World." + nd[0] + nd[1] + ": no height limit found");
            privates.map(c);
            MethodNode own = findMethod(target, c.name, c.desc);
            if (own != null && (own.access & ACC_ABSTRACT) == 0 && !isTemplateStub(own)) {
                String renamed = prefix + c.name;
                int supers = 0;
                for (MethodNode m : target.methods) {
                    for (AbstractInsnNode in : m.instructions.toArray()) {
                        if (in.getOpcode() != INVOKESPECIAL) continue;
                        String owner = ((MethodInsnNode) in).owner;
                        if ((owner.equals(target.superName) || owner.equals(world.name))
                                && ((MethodInsnNode) in).name.equals(c.name) && ((MethodInsnNode) in).desc.equals(c.desc)) {
                            ((MethodInsnNode) in).owner = target.name;
                            ((MethodInsnNode) in).name = renamed;
                            supers++;
                        }
                    }
                }
                if (supers == 0) throw new IllegalStateException(target.name + "." + c.name + c.desc + " overrides World without calling it");
                c.name = renamed;
                c.access = (c.access & ~(ACC_PUBLIC | ACC_PROTECTED)) | ACC_PRIVATE;
                removeMethod(target, c.name, c.desc);
            } else {
                removeMethod(target, c.name, c.desc);
            }
            target.methods.add(c);
        }
    }

    /** Template classes mark placeholder methods with this exception message. */
    static boolean isTemplateStub(MethodNode m) {
        for (AbstractInsnNode in : m.instructions.toArray())
            if (in instanceof LdcInsnNode && "HeightsBeta: World methods were not injected".equals(((LdcInsnNode) in).cst)) return true;
        return false;
    }

    interface PrivateMapper { void map(MethodNode copy); }
}
