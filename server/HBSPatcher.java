import java.util.*;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/**
 * Server patches (names are those of the Beta 1.7.3 server with ModLoaderMP). The tools are
 * in HBAsm. Every class listed in IN_PLACE is patched before the server first uses it; the
 * Overworld itself becomes an HBWorldServer (see HB.worldCreated).
 */
final class HBSPatcher implements Opcodes {
    /** Classes patched in place; they must not be loaded before HeightsBeta starts. */
    static final String[] IN_PLACE = {"hi", "dd", "lv", "hb", "kq", "mx", "bp", "y", "dm"};

    private HBSPatcher() {}

    static void setup() throws Exception {
        HBAsm.setup(dj.class);
    }

    /** Push the world parameter and call a static HB hook taking (dj) and returning int. */
    static HBAsm.Repl worldHook(int worldLocal, String hook) {
        return HBAsm.hook(worldLocal, "HB", hook, "(Ldj;)I");
    }

    static final class Prepared { String name; byte[] bytes; Prepared(String n, byte[] b) { name = n; bytes = b; } }

    static void patchCore() throws Exception {
        HBAsm.requireNotLoaded(IN_PLACE);
        List<Prepared> out = new ArrayList<Prepared>();
        out.add(new Prepared("HBWorldServer", buildWorld(HBAsm.bytes("heightsbeta/HBWorldServer.template"), HBAsm.bytes("dj.class"), HBAsm.bytes("dp.class"))));
        out.add(new Prepared("hi", patchChunk(HBAsm.bytes("hi.class"))));
        out.add(new Prepared("dd", patchChunkCache(HBAsm.bytes("dd.class"))));
        out.add(new Prepared("lv", patchLightUpdate(HBAsm.bytes("lv.class"))));
        out.add(new Prepared("hb", patchLoader(HBAsm.bytes("hb.class"))));
        out.add(new Prepared("kq", patchRegionCache(HBAsm.bytes("kq.class"))));
        out.add(new Prepared("mx", patchTeleporter(HBAsm.bytes("mx.class"))));
        out.add(new Prepared("bp", patchSpawner(HBAsm.bytes("bp.class"))));
        out.add(new Prepared("y", patchPlayerInstance(HBAsm.bytes("y.class"))));
        out.add(new Prepared("dm", patchWorldManager(HBAsm.bytes("dm.class"))));
        for (Prepared p : out) {
            Class<?> c = HBAsm.define(p.name, p.bytes);
            if (p.name.equals("HBWorldServer")) HB.worldClass = c;
        }
    }

    // ------------------------------------------------------------------ Chunk (hi)

    static byte[] patchChunk(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        cn.fields.add(new FieldNode(ACC_PUBLIC, "hbU", "LHBUpper;", null, null));
        cn.fields.add(new FieldNode(ACC_PUBLIC, "hbErr", "Z", null, null));

        MethodNode ctor = HBAsm.method(cn, "<init>", "(Ldj;II)V");
        int n = 0;
        for (AbstractInsnNode in : ctor.instructions.toArray()) {
            if (in.getOpcode() == BIPUSH && ((IntInsnNode) in).operand == 8 && in.getNext() instanceof TypeInsnNode
                    && in.getNext().getOpcode() == ANEWARRAY && ((TypeInsnNode) in.getNext()).desc.equals("java/util/List")) {
                ((IntInsnNode) in).operand = 16;
                n++;
            }
        }
        HBAsm.expect("Chunk entity slices", n, 1);

        routeHigh(cn, "a", "(III)I", 2, "getId");
        routeHighOrUpper(cn, "a", "(IIIII)Z", 2, "setIdMeta");
        routeHighOrUpper(cn, "a", "(IIII)Z", 2, "setId");
        routeHigh(cn, "b", "(III)I", 2, "getMeta");
        routeHigh(cn, "b", "(IIII)V", 2, "setMeta");
        routeHigh(cn, "a", "(Lco;III)I", 3, "getLight");
        routeHigh(cn, "a", "(Lco;IIII)V", 3, "setLight");
        routeHigh(cn, "c", "(IIII)I", 2, "getBlockLightValue");
        routeUpper(cn, "c", "(III)Z", "canSeeSky");
        routeUpper(cn, "b", "(II)I", "height");
        routeUpper(cn, "b", "()V", "generateSkylightMap");
        return HBAsm.write(cn);
    }

    static InsnList delegate(MethodNode m, String target) {
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ALOAD, 0));
        int slot = 1;
        for (Type t : Type.getArgumentTypes(m.desc)) {
            l.add(new VarInsnNode(t.getOpcode(ILOAD), slot));
            slot += t.getSize();
        }
        Type ret = Type.getReturnType(m.desc);
        l.add(new MethodInsnNode(INVOKESTATIC, "HBChunk", target, "(Lhi;" + m.desc.substring(1), false));
        l.add(new InsnNode(ret.getOpcode(IRETURN)));
        return l;
    }

    static void routeHigh(ClassNode cn, String name, String desc, int yLocal, String target) {
        MethodNode m = HBAsm.method(cn, name, desc);
        LabelNode skip = new LabelNode();
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ILOAD, yLocal));
        l.add(new IntInsnNode(SIPUSH, 128));
        l.add(new JumpInsnNode(IF_ICMPLT, skip));
        l.add(delegate(m, target));
        l.add(skip);
        m.instructions.insert(l);
    }

    static void routeHighOrUpper(ClassNode cn, String name, String desc, int yLocal, String target) {
        MethodNode m = HBAsm.method(cn, name, desc);
        LabelNode skip = new LabelNode(), go = new LabelNode();
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ILOAD, yLocal));
        l.add(new IntInsnNode(SIPUSH, 128));
        l.add(new JumpInsnNode(IF_ICMPGE, go));
        l.add(new VarInsnNode(ALOAD, 0));
        l.add(new FieldInsnNode(GETFIELD, "hi", "hbU", "LHBUpper;"));
        l.add(new JumpInsnNode(IFNULL, skip));
        l.add(go);
        l.add(delegate(m, target));
        l.add(skip);
        m.instructions.insert(l);
    }

    static void routeUpper(ClassNode cn, String name, String desc, String target) {
        MethodNode m = HBAsm.method(cn, name, desc);
        LabelNode skip = new LabelNode();
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ALOAD, 0));
        l.add(new FieldInsnNode(GETFIELD, "hi", "hbU", "LHBUpper;"));
        l.add(new JumpInsnNode(IFNULL, skip));
        l.add(delegate(m, target));
        l.add(skip);
        m.instructions.insert(l);
    }

    // ------------------------------------------------------------------ ChunkCache (dd), light updates (lv)

    static byte[] patchChunkCache(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        HBAsm.expect("ChunkCache.getBlockId", HBAsm.replaceConst(HBAsm.method(cn, "a", "(III)I"), 128, HBAsm.constant(256)), 1);
        HBAsm.expect("ChunkCache.getBlockMetadata", HBAsm.replaceConst(HBAsm.method(cn, "c", "(III)I"), 128, HBAsm.constant(256)), 1);
        return HBAsm.write(cn);
    }

    static byte[] patchLightUpdate(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        MethodNode m = HBAsm.method(cn, "a", "(Ldj;)V");
        HBAsm.expect("light update height", HBAsm.replaceConst(m, 128, worldHook(1, "height")), 1);
        HBAsm.expect("light update top", HBAsm.replaceConst(m, 127, worldHook(1, "maxBlockY")), 1);
        return HBAsm.write(cn);
    }

    // ------------------------------------------------------------------ chunk loader (hb), region cache (kq)

    static byte[] patchLoader(byte[] b) {
        ClassNode cn = HBAsm.node(b);

        MethodNode load = HBAsm.method(cn, "a", "(Ldj;II)Lhi;");
        int rootVar = -1, hooks = 0;
        for (AbstractInsnNode in : load.instructions.toArray()) {
            if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals("ag") && ((MethodInsnNode) in).desc.equals("(Ljava/io/DataInput;)Liq;")
                    && in.getNext() instanceof VarInsnNode && in.getNext().getOpcode() == ASTORE) {
                rootVar = ((VarInsnNode) in.getNext()).var;
            }
            if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals("hi") && ((MethodInsnNode) in).name.equals("h")
                    && ((MethodInsnNode) in).desc.equals("()V") && in.getPrevious() instanceof VarInsnNode && rootVar >= 0) {
                int chunkVar = ((VarInsnNode) in.getPrevious()).var;
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, 0));
                l.add(new FieldInsnNode(GETFIELD, "hb", "a", "Ljava/io/File;"));
                l.add(new VarInsnNode(ALOAD, 1));
                l.add(new VarInsnNode(ALOAD, chunkVar));
                l.add(new VarInsnNode(ALOAD, rootVar));
                l.add(new MethodInsnNode(INVOKESTATIC, "HBStorage", "afterLoad", "(Ljava/io/File;Ldj;Lhi;Liq;)V", false));
                load.instructions.insert(in, l);
                hooks++;
            }
        }
        HBAsm.expect("chunk load hook", hooks, 1);

        MethodNode save = HBAsm.method(cn, "a", "(Ldj;Lhi;)V");
        hooks = 0;
        for (AbstractInsnNode in : save.instructions.toArray()) {
            if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals("mg") && ((MethodInsnNode) in).desc.equals("(Lhi;Ldj;Liq;)V")
                    && in.getPrevious() instanceof VarInsnNode) {
                int levelVar = ((VarInsnNode) in.getPrevious()).var;
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, 0));
                l.add(new FieldInsnNode(GETFIELD, "hb", "a", "Ljava/io/File;"));
                l.add(new VarInsnNode(ALOAD, 1));
                l.add(new VarInsnNode(ALOAD, 2));
                l.add(new VarInsnNode(ALOAD, levelVar));
                l.add(new MethodInsnNode(INVOKESTATIC, "HBStorage", "beforeWrite", "(Ljava/io/File;Ldj;Lhi;Liq;)V", false));
                save.instructions.insert(in, l);
                hooks++;
            }
        }
        HBAsm.expect("chunk save hook", hooks, 1);
        return HBAsm.write(cn);
    }

    static byte[] patchRegionCache(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        MethodNode m = HBAsm.method(cn, "a", "()V");
        m.instructions.insert(new MethodInsnNode(INVOKESTATIC, "HBStorage", "closeAll", "()V", false));
        return HBAsm.write(cn);
    }

    // ------------------------------------------------------------------ Teleporter (mx), mob spawner (bp)

    static byte[] patchTeleporter(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        // search/build from the world's top instead of y=127 (the 128 here is the horizontal search radius: untouched)
        HBAsm.expect("Teleporter search", HBAsm.replaceConst(HBAsm.method(cn, "b", "(Ldj;Llq;)Z"), 127, worldHook(1, "maxBlockY")), 1);
        HBAsm.expect("Teleporter build", HBAsm.replaceConst(HBAsm.method(cn, "c", "(Ldj;Llq;)Z"), 127, worldHook(1, "maxBlockY")), 2);
        return HBAsm.write(cn);
    }

    static byte[] patchSpawner(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        HBAsm.expect("mob spawn height", HBAsm.replaceConst(HBAsm.method(cn, "a", "(Ldj;II)Loa;"), 128, new HBAsm.Repl() {
            public InsnList make() {
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, 0));
                l.add(new VarInsnNode(ILOAD, 1));
                l.add(new VarInsnNode(ILOAD, 2));
                l.add(new MethodInsnNode(INVOKESTATIC, "HB", "spawnRange", "(Ldj;II)I", false));
                return l;
            }
        }), 1);
        HBAsm.expect("sleep spawn height", HBAsm.replaceConst(HBAsm.method(cn, "a", "(Ldj;Ljava/util/List;)Z"), 128, worldHook(0, "height")), 4);
        return HBAsm.write(cn);
    }

    // ------------------------------------------------------------------ PlayerInstance (y), WorldManager (dm)

    /**
     * PlayerInstance: one chunk column and the players who see it. HBNet takes over sending its
     * block changes (players without HeightsBeta get only those below y=128) and learns which
     * chunks each player sees.
     */
    static byte[] patchPlayerInstance(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        for (FieldNode f : cn.fields) f.access = (f.access & ~(ACC_PRIVATE | ACC_PROTECTED)) | ACC_PUBLIC;

        MethodNode add = HBAsm.method(cn, "a", "(Ldl;)V");
        HBAsm.expect("chunk watch hook", HBAsm.beforeReturns(add, playerHook("watch")), 1);

        MethodNode remove = HBAsm.method(cn, "b", "(Ldl;)V");
        remove.instructions.insert(playerHook("unwatch").make());

        MethodNode flush = HBAsm.method(cn, "a", "()V");
        int sends = 0;
        for (AbstractInsnNode in : flush.instructions.toArray())
            if (in instanceof TypeInsnNode && in.getOpcode() == NEW && (((TypeInsnNode) in).desc.equals("mn") || ((TypeInsnNode) in).desc.equals("cs")
                    || ((TypeInsnNode) in).desc.equals("oq"))) sends++;
        HBAsm.expect("block change packets", sends, 3);
        flush.instructions.clear();
        flush.tryCatchBlocks.clear();
        if (flush.localVariables != null) flush.localVariables.clear();
        flush.instructions.add(new VarInsnNode(ALOAD, 0));
        flush.instructions.add(new MethodInsnNode(INVOKESTATIC, "HBNet", "flush", "(Ly;)V", false));
        flush.instructions.add(new InsnNode(RETURN));
        return HBAsm.write(cn);
    }

    static HBAsm.Repl playerHook(final String name) {
        return new HBAsm.Repl() {
            public InsnList make() {
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, 1));
                l.add(new VarInsnNode(ALOAD, 0));
                l.add(new MethodInsnNode(INVOKESTATIC, "HBNet", name, "(Ldl;Ly;)V", false));
                return l;
            }
        };
    }

    /** WorldManager is created for each world right after the world: the moment to put the 256-tall Overworld in place. */
    static byte[] patchWorldManager(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        MethodNode ctor = HBAsm.method(cn, "<init>", "(Lnet/minecraft/server/MinecraftServer;Ldp;)V");
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ALOAD, 1));
        l.add(new VarInsnNode(ALOAD, 2));
        l.add(new MethodInsnNode(INVOKESTATIC, "HB", "worldCreated", "(Lnet/minecraft/server/MinecraftServer;Ldp;)Ldp;", false));
        l.add(new VarInsnNode(ASTORE, 2));
        ctor.instructions.insert(l);
        HBAsm.expect("world manager hook", HBAsm.beforeReturns(ctor, new HBAsm.Repl() {
            public InsnList make() {
                InsnList r = new InsnList();
                r.add(new VarInsnNode(ALOAD, 0));
                r.add(new MethodInsnNode(INVOKESTATIC, "HB", "worldManagerCreated", "(Ldm;)V", false));
                return r;
            }
        }), 1);
        return HBAsm.write(cn);
    }

    // ------------------------------------------------------------------ World (dj) -> HBWorldServer

    /** World methods holding the 128 limit; copied into HBWorldServer with the limit raised. */
    static final String[][] WORLD_METHODS = {
        {"a", "(III)I"}, {"a", "(IIIII)Z"}, {"b", "(IIII)Z"}, {"d", "(IIII)Z"}, {"c", "(III)I"},
        {"g", "(III)Z"}, {"m", "(III)Z"}, {"a", "(IIIIII)Z"}, {"e", "(II)I"}, {"k", "(III)I"},
        {"a", "(Lco;III)I"}, {"a", "(IIIZ)I"}, {"b", "(Lco;IIII)V"}, {"a", "(Llq;Z)V"}, {"f", "(II)I"},
    };

    static byte[] buildWorld(byte[] template, byte[] worldBytes, byte[] serverWorldBytes) throws Exception {
        ClassNode t = HBAsm.node(template);
        ClassNode w = HBAsm.node(worldBytes);
        ClassNode ws = HBAsm.node(serverWorldBytes);
        if (!t.superName.equals("dp") || !ws.superName.equals("dj")) throw new IllegalStateException("unexpected World classes");

        // WorldServer's own versions of these methods come first; their calls to World's version go to the copies.
        Set<String> wsPrivate = HBAsm.privateFields(ws);
        for (String[] nd : WORLD_METHODS) {
            MethodNode o = HBAsm.findMethod(ws, nd[0], nd[1]);
            if (o == null) continue;
            MethodNode c = HBAsm.copy(o);
            HBAsm.mirrorPrivateFields(c, "dp", dp.class, wsPrivate);
            for (AbstractInsnNode in : c.instructions.toArray())
                if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals("dp") && HBAsm.findMethod(ws, ((MethodInsnNode) in).name, ((MethodInsnNode) in).desc) != null
                        && (HBAsm.findMethod(ws, ((MethodInsnNode) in).name, ((MethodInsnNode) in).desc).access & ACC_PRIVATE) != 0)
                    throw new IllegalStateException("WorldServer." + c.name + c.desc + " calls a private method");
            t.methods.add(c);
        }

        final Set<String> privFields = new HashSet<String>(), privMethods = new HashSet<String>();
        for (FieldNode f : w.fields) if ((f.access & ACC_PRIVATE) != 0) privFields.add(f.name);
        for (MethodNode m : w.methods) if ((m.access & ACC_PRIVATE) != 0) privMethods.add(m.name + m.desc);
        HBAsm.PrivateMapper privates = new HBAsm.PrivateMapper() {
            public void map(MethodNode c) { remapWorldPrivates(c, privFields, privMethods); }
        };
        HBAsm.copyWorldMethods(t, w, WORLD_METHODS, HBAsm.constant(256), HBAsm.constant(255), "hb$dj$", privates);

        // Block ticking: keep vanilla's lower ticks and cave sounds; let snow/ice form above y=127.
        MethodNode tick = HBAsm.copy(HBAsm.method(w, "j", "()V"));
        HBAsm.expect("World snow height", HBAsm.replaceConst(tick, 128, HBAsm.constant(256)), 1);
        privates.map(tick);
        tick.name = "hb$vanillaTick";
        tick.access = 0;
        HBAsm.removeMethod(t, tick.name, tick.desc);
        t.methods.add(tick);
        return HBAsm.write(t);
    }

    static void remapWorldPrivates(MethodNode m, Set<String> privFields, Set<String> privMethods) {
        for (AbstractInsnNode in : m.instructions.toArray()) {
            if (in instanceof FieldInsnNode && ((FieldInsnNode) in).owner.equals("dj") && privFields.contains(((FieldInsnNode) in).name)) {
                FieldInsnNode f = (FieldInsnNode) in;
                String key = f.name + (f.getOpcode() == PUTFIELD ? "=" : "");
                MethodInsnNode r;
                if (key.equals("P")) r = new MethodInsnNode(INVOKESTATIC, "HB", "worldActiveChunks", "(Ldj;)Ljava/util/Set;", false);
                else if (key.equals("Q")) r = new MethodInsnNode(INVOKESTATIC, "HB", "worldAmbientTick", "(Ldj;)I", false);
                else if (key.equals("Q=")) r = new MethodInsnNode(INVOKESTATIC, "HB", "setWorldAmbientTick", "(Ldj;I)V", false);
                else throw new IllegalStateException("World." + m.name + m.desc + " uses private field " + f.name);
                m.instructions.set(in, r);
            } else if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals("dj")
                    && privMethods.contains(((MethodInsnNode) in).name + ((MethodInsnNode) in).desc)) {
                MethodInsnNode mi = (MethodInsnNode) in;
                if (mi.name.equals("g") && mi.desc.equals("(II)Z"))
                    m.instructions.set(in, new MethodInsnNode(INVOKEVIRTUAL, "HBWorldServer", "hb$chunkExists", "(II)Z", false));
                else throw new IllegalStateException("World." + m.name + m.desc + " uses private method " + mi.name + mi.desc);
            }
        }
    }
}
