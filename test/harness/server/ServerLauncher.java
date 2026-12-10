import java.io.*;
import java.net.*;
import org.objectweb.asm.*;

/** Test-only launcher: runs server.jar (with ModLoaderMP server) on Java 9+ the way Java 8 would. */
public class ServerLauncher {
    static class L extends URLClassLoader {
        final URL jar;
        L(URL[] u) { super(u, ClassLoader.getPlatformClassLoader()); jar = u[0]; }
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (!name.equals("ModLoader")) return super.findClass(name);
            try (InputStream in = getResourceAsStream("ModLoader.class")) {
                ClassReader cr = new ClassReader(in.readAllBytes());
                ClassWriter cw = new ClassWriter(0);
                cr.accept(new ClassVisitor(Opcodes.ASM9, cw) {
                    public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        return new MethodVisitor(Opcodes.ASM9, super.visitMethod(a, n, d, s, e)) {
                            public void visitMethodInsn(int op, String o, String n, String d, boolean i) {
                                if (o.equals("java/io/File") && n.equals("listFiles") && d.equals("()[Ljava/io/File;")) { super.visitMethodInsn(Opcodes.INVOKESTATIC, "ProbeDummy", "sortedList", "(Ljava/io/File;)[Ljava/io/File;", false); return; }
                                if (o.equals("java/lang/Class") && n.equals("getPackage")) { super.visitMethodInsn(Opcodes.INVOKESTATIC, "ProbeDummy", "pkg", "(Ljava/lang/Class;)Ljava/lang/Package;", false); return; }
                                if (o.equals("java/lang/reflect/Field") && n.equals("setInt")) { super.visitMethodInsn(Opcodes.INVOKESTATIC, "ProbeDummy", "noop", "(Ljava/lang/reflect/Field;Ljava/lang/Object;I)V", false); return; }
                                super.visitMethodInsn(op, o, n, d, i);
                            }
                            public void visitLdcInsn(Object v) {
                                super.visitLdcInsn((v instanceof Type && ((Type) v).getInternalName().equals("java/lang/reflect/Field")) ? Type.getObjectType("ProbeDummy") : v);
                            }
                        };
                    }
                }, 0);
                byte[] b = cw.toByteArray();
                return defineClass(name, b, 0, b.length, new java.security.ProtectionDomain(new java.security.CodeSource(jar, (java.security.cert.Certificate[]) null), null));
            } catch (IOException e) { throw new ClassNotFoundException(name, e); }
        }
    }
    public static void main(String[] a) throws Exception {
        URL[] urls = new URL[a.length];
        for (int i = 0; i < a.length; i++) urls[i] = new File(a[i]).toURI().toURL();
        L cl = new L(urls);
        Thread.currentThread().setContextClassLoader(cl);
        cl.loadClass("net.minecraft.server.MinecraftServer").getMethod("main", String[].class).invoke(null, (Object) new String[] {"nogui"});
    }
}
