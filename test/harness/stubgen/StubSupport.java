import java.nio.*;

public class StubSupport {
    public static Object buf(int n, String type) {
        ByteBuffer b = ByteBuffer.allocateDirect(Math.max(n, 1) * 8).order(ByteOrder.nativeOrder());
        if (type.endsWith("FloatBuffer")) return b.asFloatBuffer().limit(n);
        if (type.endsWith("IntBuffer")) return b.asIntBuffer().limit(n);
        if (type.endsWith("DoubleBuffer")) return b.asDoubleBuffer().limit(n);
        if (type.endsWith("ShortBuffer")) return b.asShortBuffer().limit(n);
        if (type.endsWith("LongBuffer")) return b.asLongBuffer().limit(n);
        return b.limit(n);
    }
}
