import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * Field access for runtime-generated subclass copies (RenderGlobal, a few blocks and items).
 *
 * A copy is a subclass of the original class, so its objects contain the original's private
 * fields, but bytecode in the subclass may not touch them. Copied methods therefore read and
 * write those fields through these helpers, by index, on the original field's own memory slot.
 * There is only ever one copy of each field, so other code (including mods reading the
 * original's private fields by reflection) always sees current values.
 */
public final class HBMirror {
    private static final sun.misc.Unsafe U;
    private static long[] off = new long[64];
    private static final List<Field> fields = new ArrayList<Field>();

    static {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            U = (sun.misc.Unsafe) f.get(null);
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private HBMirror() {}

    /** Index for an instance field; copied bytecode passes this index to the get/put helpers. */
    public static synchronized int register(Field f) {
        int i = fields.indexOf(f);
        if (i >= 0) return i;
        if (Modifier.isStatic(f.getModifiers())) throw new IllegalArgumentException("static field " + f);
        i = fields.size();
        fields.add(f);
        if (i >= off.length) {
            long[] n = new long[off.length * 2];
            System.arraycopy(off, 0, n, 0, off.length);
            off = n;
        }
        off[i] = U.objectFieldOffset(f);
        return i;
    }

    /** New object of class c (a subclass of original's class) holding a copy of every field of original. */
    public static Object cloneAs(Object original, Class<?> c) throws Exception {
        Object o = U.allocateInstance(c);
        for (Class<?> k = original.getClass(); k != null; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                long p = U.objectFieldOffset(f);
                Class<?> t = f.getType();
                if (!t.isPrimitive()) U.putObject(o, p, U.getObject(original, p));
                else if (t == int.class) U.putInt(o, p, U.getInt(original, p));
                else if (t == boolean.class) U.putBoolean(o, p, U.getBoolean(original, p));
                else if (t == float.class) U.putFloat(o, p, U.getFloat(original, p));
                else if (t == double.class) U.putDouble(o, p, U.getDouble(original, p));
                else if (t == long.class) U.putLong(o, p, U.getLong(original, p));
                else if (t == byte.class) U.putByte(o, p, U.getByte(original, p));
                else if (t == short.class) U.putShort(o, p, U.getShort(original, p));
                else if (t == char.class) U.putChar(o, p, U.getChar(original, p));
            }
        }
        return o;
    }

    /** Set a static field (including final ones) without reflection's final-field checks. */
    public static void setStatic(Field f, Object v) {
        U.putObject(U.staticFieldBase(f), U.staticFieldOffset(f), v);
    }

    public static int getI(Object o, int i) { return U.getInt(o, off[i]); }
    public static boolean getZ(Object o, int i) { return U.getBoolean(o, off[i]); }
    public static byte getB(Object o, int i) { return U.getByte(o, off[i]); }
    public static char getC(Object o, int i) { return U.getChar(o, off[i]); }
    public static short getS(Object o, int i) { return U.getShort(o, off[i]); }
    public static long getJ(Object o, int i) { return U.getLong(o, off[i]); }
    public static float getF(Object o, int i) { return U.getFloat(o, off[i]); }
    public static double getD(Object o, int i) { return U.getDouble(o, off[i]); }
    public static Object getL(Object o, int i) { return U.getObject(o, off[i]); }

    public static void putI(Object o, int v, int i) { U.putInt(o, off[i], v); }
    public static void putZ(Object o, boolean v, int i) { U.putBoolean(o, off[i], v); }
    public static void putB(Object o, byte v, int i) { U.putByte(o, off[i], v); }
    public static void putC(Object o, char v, int i) { U.putChar(o, off[i], v); }
    public static void putS(Object o, short v, int i) { U.putShort(o, off[i], v); }
    public static void putJ(Object o, long v, int i) { U.putLong(o, off[i], v); }
    public static void putF(Object o, float v, int i) { U.putFloat(o, off[i], v); }
    public static void putD(Object o, double v, int i) { U.putDouble(o, off[i], v); }
    public static void putL(Object o, Object v, int i) { U.putObject(o, off[i], v); }
}
