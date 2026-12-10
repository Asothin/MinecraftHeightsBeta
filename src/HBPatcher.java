import java.util.*;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

/**
 * Client patches (names are those of the Beta 1.7.3 client). The tools are in HBAsm.
 *
 * Two techniques:
 *  1. Classes not yet loaded when HeightsBeta starts (Chunk, ChunkCache, light updates,
 *     chunk loader, region cache, Teleporter, mob spawner, the multiplayer World) are patched
 *     in place and defined before the game first uses them.
 *  2. Classes already loaded (World, RenderGlobal, a few blocks/items) get a generated
 *     subclass whose objects replace the originals.
 */
final class HBPatcher implements Opcodes {
    /** Classes patched in place; they must not be loaded before HeightsBeta starts. */
    static final String[] IN_PLACE = {"lm", "ew", "st", "ld", "rj", "ur", "cq", "mm"};

    private HBPatcher() {}

    static void setup() throws Exception {
        HBAsm.setup(fd.class);
    }

    /** Push the world parameter and call a static HB hook taking (fd) and returning int. */
    static HBAsm.Repl worldHook(int worldLocal, String hook) {
        return HBAsm.hook(worldLocal, "HB", hook, "(Lfd;)I");
    }

    /** Local slot of the first World (fd) parameter. */
    static int worldLocal(MethodNode m) {
        int slot = HBAsm.paramLocal(m, "fd");
        if (slot < 0) throw new IllegalStateException(m.name + m.desc + " has no World parameter");
        return slot;
    }

    // ================================================================== core (at startup)

    static final class Prepared { String name; byte[] bytes; Prepared(String n, byte[] b) { name = n; bytes = b; } }

    /** Check, transform and define everything needed before any world exists. */
    static void patchCore() throws Exception {
        HBAsm.requireNotLoaded(IN_PLACE);
        List<Prepared> out = new ArrayList<Prepared>();
        out.add(new Prepared("HBWorld", buildWorld(HBAsm.bytes("heightsbeta/HBWorld.template"), HBAsm.bytes("fd.class"))));
        out.add(new Prepared("lm", patchChunk(HBAsm.bytes("lm.class"))));
        out.add(new Prepared("ew", patchChunkCache(HBAsm.bytes("ew.class"))));
        out.add(new Prepared("st", patchLightUpdate(HBAsm.bytes("st.class"))));
        out.add(new Prepared("ld", patchLoader(HBAsm.bytes("ld.class"))));
        out.add(new Prepared("rj", patchRegionCache(HBAsm.bytes("rj.class"))));
        out.add(new Prepared("ur", patchTeleporter(HBAsm.bytes("ur.class"))));
        out.add(new Prepared("cq", patchSpawner(HBAsm.bytes("cq.class"))));
        Prepared mp = null;
        try {
            mp = new Prepared("mm", patchWorldClient(HBAsm.bytes("mm.class"), HBAsm.bytes("fd.class")));
        } catch (Throwable t) {
            HB.warn("multiplayer support off: could not patch the multiplayer world (" + t + ")");
            if (HB.debug) t.printStackTrace();
        }
        for (Prepared p : out) {
            Class<?> c = HBAsm.define(p.name, p.bytes);
            if (p.name.equals("HBWorld")) HB.worldClass = c;
        }
        if (mp != null) {
            HBAsm.define(mp.name, mp.bytes);
            HB.mpPatched = true;
        }
    }

    // ------------------------------------------------------------------ Chunk (lm)

    static byte[] patchChunk(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        cn.fields.add(new FieldNode(ACC_PUBLIC, "hbU", "LHBUpper;", null, null));
        cn.fields.add(new FieldNode(ACC_PUBLIC, "hbErr", "Z", null, null));

        // 16 entity slices (one per 16 blocks of height) instead of 8
        MethodNode ctor = HBAsm.method(cn, "<init>", "(Lfd;II)V");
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
        routeHigh(cn, "a", "(Leb;III)I", 3, "getLight");
        routeHigh(cn, "a", "(Leb;IIII)V", 3, "setLight");
        routeHigh(cn, "c", "(IIII)I", 2, "getBlockLightValue");
        routeUpper(cn, "c", "(III)Z", "canSeeSky");
        routeUpper(cn, "b", "(II)I", "height");
        routeUpper(cn, "b", "()V", "generateHeightMap");
        routeUpper(cn, "c", "()V", "generateSkylightMap");
        return HBAsm.write(cn);
    }

    /** this + all parameters -> HBChunk.target(lm, ...) -> return. */
    static InsnList delegate(MethodNode m, String target) {
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ALOAD, 0));
        int slot = 1;
        for (Type t : Type.getArgumentTypes(m.desc)) {
            l.add(new VarInsnNode(t.getOpcode(ILOAD), slot));
            slot += t.getSize();
        }
        Type ret = Type.getReturnType(m.desc);
        l.add(new MethodInsnNode(INVOKESTATIC, "HBChunk", target, "(Llm;" + m.desc.substring(1), false));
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
        l.add(new FieldInsnNode(GETFIELD, "lm", "hbU", "LHBUpper;"));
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
        l.add(new FieldInsnNode(GETFIELD, "lm", "hbU", "LHBUpper;"));
        l.add(new JumpInsnNode(IFNULL, skip));
        l.add(delegate(m, target));
        l.add(skip);
        m.instructions.insert(l);
    }

    // ------------------------------------------------------------------ ChunkCache (ew), light updates (st)

    static byte[] patchChunkCache(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        HBAsm.expect("ChunkCache.getBlockId", HBAsm.replaceConst(HBAsm.method(cn, "a", "(III)I"), 128, HBAsm.constant(256)), 1);
        HBAsm.expect("ChunkCache.getLightValue", HBAsm.replaceConst(HBAsm.method(cn, "a", "(IIIZ)I"), 128, HBAsm.constant(256)), 1);
        HBAsm.expect("ChunkCache.getBlockMetadata", HBAsm.replaceConst(HBAsm.method(cn, "e", "(III)I"), 128, HBAsm.constant(256)), 1);
        return HBAsm.write(cn);
    }

    static byte[] patchLightUpdate(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        MethodNode m = HBAsm.method(cn, "a", "(Lfd;)V");
        HBAsm.expect("light update height", HBAsm.replaceConst(m, 128, worldHook(1, "height")), 1);
        HBAsm.expect("light update top", HBAsm.replaceConst(m, 127, worldHook(1, "maxBlockY")), 1);
        return HBAsm.write(cn);
    }

    // ------------------------------------------------------------------ chunk loader (ld), region cache (rj)

    static byte[] patchLoader(byte[] b) {
        ClassNode cn = HBAsm.node(b);

        MethodNode load = HBAsm.method(cn, "a", "(Lfd;II)Llm;");
        int rootVar = -1, hooks = 0;
        for (AbstractInsnNode in : load.instructions.toArray()) {
            if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals("as") && ((MethodInsnNode) in).desc.equals("(Ljava/io/DataInput;)Lnu;")
                    && in.getNext() instanceof VarInsnNode && in.getNext().getOpcode() == ASTORE) {
                rootVar = ((VarInsnNode) in.getNext()).var;
            }
            if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals("lm") && ((MethodInsnNode) in).name.equals("i")
                    && ((MethodInsnNode) in).desc.equals("()V") && in.getPrevious() instanceof VarInsnNode && rootVar >= 0) {
                int chunkVar = ((VarInsnNode) in.getPrevious()).var;
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, 0));
                l.add(new FieldInsnNode(GETFIELD, "ld", "a", "Ljava/io/File;"));
                l.add(new VarInsnNode(ALOAD, 1));
                l.add(new VarInsnNode(ALOAD, chunkVar));
                l.add(new VarInsnNode(ALOAD, rootVar));
                l.add(new MethodInsnNode(INVOKESTATIC, "HBStorage", "afterLoad", "(Ljava/io/File;Lfd;Llm;Lnu;)V", false));
                load.instructions.insert(in, l);
                hooks++;
            }
        }
        HBAsm.expect("chunk load hook", hooks, 1);

        MethodNode save = HBAsm.method(cn, "a", "(Lfd;Llm;)V");
        hooks = 0;
        for (AbstractInsnNode in : save.instructions.toArray()) {
            if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals("to") && ((MethodInsnNode) in).desc.equals("(Llm;Lfd;Lnu;)V")
                    && in.getPrevious() instanceof VarInsnNode) {
                int levelVar = ((VarInsnNode) in.getPrevious()).var;
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, 0));
                l.add(new FieldInsnNode(GETFIELD, "ld", "a", "Ljava/io/File;"));
                l.add(new VarInsnNode(ALOAD, 1));
                l.add(new VarInsnNode(ALOAD, 2));
                l.add(new VarInsnNode(ALOAD, levelVar));
                l.add(new MethodInsnNode(INVOKESTATIC, "HBStorage", "beforeWrite", "(Ljava/io/File;Lfd;Llm;Lnu;)V", false));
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

    // ------------------------------------------------------------------ Teleporter (ur), mob spawner (cq)

    static byte[] patchTeleporter(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        MethodNode entry = HBAsm.method(cn, "a", "(Lfd;Lsn;)V");
        LabelNode go = new LabelNode();
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ALOAD, 1));
        l.add(new VarInsnNode(ALOAD, 2));
        l.add(new MethodInsnNode(INVOKESTATIC, "HB", "deferTeleport", "(Lfd;Lsn;)Z", false));
        l.add(new JumpInsnNode(IFEQ, go));
        l.add(new InsnNode(RETURN));
        l.add(go);
        entry.instructions.insert(l);
        // search/build from the world's top instead of y=127 (the 128 here is the horizontal search radius: untouched)
        HBAsm.expect("Teleporter search", HBAsm.replaceConst(HBAsm.method(cn, "b", "(Lfd;Lsn;)Z"), 127, worldHook(1, "maxBlockY")), 1);
        HBAsm.expect("Teleporter build", HBAsm.replaceConst(HBAsm.method(cn, "c", "(Lfd;Lsn;)Z"), 127, worldHook(1, "maxBlockY")), 2);
        return HBAsm.write(cn);
    }

    static byte[] patchSpawner(byte[] b) {
        ClassNode cn = HBAsm.node(b);
        HBAsm.expect("mob spawn height", HBAsm.replaceConst(HBAsm.method(cn, "a", "(Lfd;II)Lwf;"), 128, new HBAsm.Repl() {
            public InsnList make() {
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, 0));
                l.add(new VarInsnNode(ILOAD, 1));
                l.add(new VarInsnNode(ILOAD, 2));
                l.add(new MethodInsnNode(INVOKESTATIC, "HB", "spawnRange", "(Lfd;II)I", false));
                return l;
            }
        }), 1);
        HBAsm.expect("sleep spawn height", HBAsm.replaceConst(HBAsm.method(cn, "a", "(Lfd;Ljava/util/List;)Z"), 128, worldHook(0, "height")), 4);
        return HBAsm.write(cn);
    }

    // ------------------------------------------------------------------ World (fd) -> HBWorld

    /** World methods holding the 128 limit; copied into HBWorld (and the multiplayer World) with the limit raised. */
    static final String[][] WORLD_METHODS = {
        {"a", "(III)I"}, {"a", "(IIIII)Z"}, {"c", "(IIII)Z"}, {"e", "(IIII)Z"}, {"e", "(III)I"},
        {"i", "(III)Z"}, {"o", "(III)Z"}, {"a", "(IIIIII)Z"}, {"e", "(II)I"}, {"m", "(III)I"},
        {"a", "(Leb;III)I"}, {"a", "(IIIZ)I"}, {"b", "(Leb;IIII)V"}, {"a", "(Lsn;Z)V"},
    };

    static byte[] buildWorld(byte[] template, byte[] worldBytes) {
        ClassNode t = HBAsm.node(template);
        ClassNode w = HBAsm.node(worldBytes);
        final Set<String> privFields = new HashSet<String>(), privMethods = new HashSet<String>();
        for (FieldNode f : w.fields) if ((f.access & ACC_PRIVATE) != 0) privFields.add(f.name);
        for (MethodNode m : w.methods) if ((m.access & ACC_PRIVATE) != 0) privMethods.add(m.name + m.desc);
        HBAsm.PrivateMapper privates = new HBAsm.PrivateMapper() {
            public void map(MethodNode c) { remapWorldPrivates(c, privFields, privMethods, "HBWorld"); }
        };
        HBAsm.copyWorldMethods(t, w, WORLD_METHODS, HBAsm.constant(256), HBAsm.constant(255), "hb$fd$", privates);
        // Block ticking: keep vanilla's lower ticks and cave sounds; let snow/ice form above y=127.
        MethodNode tick = HBAsm.copy(HBAsm.method(w, "n", "()V"));
        HBAsm.expect("World snow height", HBAsm.replaceConst(tick, 128, HBAsm.constant(256)), 1);
        privates.map(tick);
        tick.name = "hb$vanillaTick";
        tick.access = 0;
        HBAsm.removeMethod(t, tick.name, tick.desc);
        t.methods.add(tick);
        return HBAsm.write(t);
    }

    /** A copy outside World can't use World's private members; route the few that the copies use. */
    static void remapWorldPrivates(MethodNode m, Set<String> privFields, Set<String> privMethods, String owner) {
        for (AbstractInsnNode in : m.instructions.toArray()) {
            if (in instanceof FieldInsnNode && ((FieldInsnNode) in).owner.equals("fd") && privFields.contains(((FieldInsnNode) in).name)) {
                FieldInsnNode f = (FieldInsnNode) in;
                String key = f.name + (f.getOpcode() == PUTFIELD ? "=" : "");
                MethodInsnNode r;
                if (key.equals("P")) r = new MethodInsnNode(INVOKESTATIC, "HB", "worldActiveChunks", "(Lfd;)Ljava/util/Set;", false);
                else if (key.equals("Q")) r = new MethodInsnNode(INVOKESTATIC, "HB", "worldAmbientTick", "(Lfd;)I", false);
                else if (key.equals("Q=")) r = new MethodInsnNode(INVOKESTATIC, "HB", "setWorldAmbientTick", "(Lfd;I)V", false);
                else throw new IllegalStateException("World." + m.name + m.desc + " uses private field " + f.name);
                m.instructions.set(in, r);
            } else if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals("fd")
                    && privMethods.contains(((MethodInsnNode) in).name + ((MethodInsnNode) in).desc)) {
                MethodInsnNode mi = (MethodInsnNode) in;
                if (mi.name.equals("f") && mi.desc.equals("(II)Z"))
                    m.instructions.set(in, new MethodInsnNode(INVOKEVIRTUAL, owner, "hb$chunkExists", "(II)Z", false));
                else throw new IllegalStateException("World." + m.name + m.desc + " uses private method " + mi.name + mi.desc);
            }
        }
    }

    // ------------------------------------------------------------------ multiplayer World (mm)

    /** this.hbTall ? tall : low, inline (the multiplayer World is tall only on a HeightsBeta server's Overworld). */
    static HBAsm.Repl tallOr(final int tall, final int low) {
        return new HBAsm.Repl() {
            public InsnList make() {
                InsnList l = new InsnList();
                LabelNode lowL = new LabelNode(), end = new LabelNode();
                l.add(new VarInsnNode(ALOAD, 0));
                l.add(new FieldInsnNode(GETFIELD, "mm", "hbTall", "Z"));
                l.add(new JumpInsnNode(IFEQ, lowL));
                l.add(new IntInsnNode(SIPUSH, tall));
                l.add(new JumpInsnNode(GOTO, end));
                l.add(lowL);
                l.add(new IntInsnNode(SIPUSH, low));
                l.add(end);
                return l;
            }
        };
    }

    static byte[] patchWorldClient(byte[] b, byte[] worldBytes) {
        ClassNode cn = HBAsm.node(b);
        ClassNode w = HBAsm.node(worldBytes);
        if (!cn.superName.equals("fd")) throw new IllegalStateException("mm extends " + cn.superName);
        cn.fields.add(new FieldNode(ACC_PUBLIC, "hbTall", "Z", null, null));
        cn.fields.add(new FieldNode(ACC_PUBLIC, "hbNet", "Lnb;", null, null));

        // set hbTall when created (also on dimension changes, which make a new mm on the same connection)
        MethodNode ctor = HBAsm.method(cn, "<init>", "(Lnb;JI)V");
        HBAsm.expect("multiplayer World constructor", HBAsm.beforeReturns(ctor, new HBAsm.Repl() {
            public InsnList make() {
                InsnList l = new InsnList();
                l.add(new VarInsnNode(ALOAD, 0));
                l.add(new VarInsnNode(ALOAD, 1));
                l.add(new MethodInsnNode(INVOKESTATIC, "HBMp", "created", "(Lmm;Lnb;)V", false));
                return l;
            }
        }), 1);

        final Set<String> privFields = new HashSet<String>(), privMethods = new HashSet<String>();
        for (FieldNode f : w.fields) if ((f.access & ACC_PRIVATE) != 0) privFields.add(f.name);
        for (MethodNode m : w.methods) if ((m.access & ACC_PRIVATE) != 0) privMethods.add(m.name + m.desc);
        HBAsm.copyWorldMethods(cn, w, WORLD_METHODS, tallOr(256, 128), tallOr(255, 127), "hb$fd$", new HBAsm.PrivateMapper() {
            public void map(MethodNode c) { remapWorldPrivates(c, privFields, privMethods, "mm"); }
        });

        // chunk (un)load marks the whole column for re-render
        HBAsm.expect("multiplayer chunk refresh height", HBAsm.replaceConst(HBAsm.method(cn, "a", "(IIZ)V"), 128, tallOr(256, 128)), 1);

        // boolean hb$chunkExists(int, int) { return this.v.a(x, z); }
        MethodNode ce = new MethodNode(0, "hb$chunkExists", "(II)Z", null, null);
        ce.instructions.add(new VarInsnNode(ALOAD, 0));
        ce.instructions.add(new FieldInsnNode(GETFIELD, "fd", "v", "Lcl;"));
        ce.instructions.add(new VarInsnNode(ILOAD, 1));
        ce.instructions.add(new VarInsnNode(ILOAD, 2));
        ce.instructions.add(new MethodInsnNode(INVOKEINTERFACE, "cl", "a", "(II)Z", true));
        ce.instructions.add(new InsnNode(IRETURN));
        cn.methods.add(ce);

        // Chunk data for y >= 128 (sent only by a HeightsBeta server) goes to HBMp.upperData.
        if (HBAsm.findMethod(cn, "a", "(IIIIII[B)V") != null) throw new IllegalStateException("mm already overrides setChunkData");
        MethodNode sd = new MethodNode(ACC_PUBLIC, "a", "(IIIIII[B)V", null, null);
        LabelNode vanilla = new LabelNode();
        InsnList l = sd.instructions;
        l.add(new VarInsnNode(ILOAD, 2));
        l.add(new IntInsnNode(SIPUSH, 128));
        l.add(new JumpInsnNode(IF_ICMPLT, vanilla));
        l.add(new VarInsnNode(ALOAD, 0));
        for (int i = 1; i <= 6; i++) l.add(new VarInsnNode(ILOAD, i));
        l.add(new VarInsnNode(ALOAD, 7));
        l.add(new MethodInsnNode(INVOKESTATIC, "HBMp", "upperData", "(Lmm;IIIIII[B)V", false));
        l.add(new InsnNode(RETURN));
        l.add(vanilla);
        l.add(new VarInsnNode(ALOAD, 0));
        for (int i = 1; i <= 6; i++) l.add(new VarInsnNode(ILOAD, i));
        l.add(new VarInsnNode(ALOAD, 7));
        l.add(new MethodInsnNode(INVOKESPECIAL, "fd", "a", "(IIIIII[B)V", false));
        l.add(new InsnNode(RETURN));
        cn.methods.add(sd);
        return HBAsm.write(cn);
    }
}
