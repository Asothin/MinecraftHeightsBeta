import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import net.minecraft.client.Minecraft;

/**
 * Objects that already exist when HeightsBeta starts and are replaced by patched subclass
 * copies, once, at the title screen (before any world is open).
 */
final class HBSwaps implements Opcodes {
    private HBSwaps() {}

    /** RenderGlobal: 16 render sections tall instead of 8. Required. */
    static void renderGlobal(Minecraft mc) throws Exception {
        n old = mc.g;
        if (old.getClass() != n.class)
            throw new IllegalStateException("RenderGlobal was already replaced by " + old.getClass().getName());
        final int[] grid = {0}, joined = {0};
        Class<?> c = HBAsm.subclassCopy("n", "HBRenderGlobal", true, new HBAsm.MethodPatch() {
            public int apply(MethodNode m) {
                if (m.name.equals("a") && m.desc.equals("(Lsn;)V")) {
                    // World listener: entity added to the world (also how a world announces the player it just placed)
                    InsnList l = new InsnList();
                    l.add(new VarInsnNode(ALOAD, 1));
                    l.add(new MethodInsnNode(INVOKESTATIC, "HB", "entityJoined", "(Lsn;)V", false));
                    m.instructions.insert(l);
                    joined[0]++;
                    return 1;
                }
                if (!m.name.equals("a") || !m.desc.equals("()V")) return 0;
                int k = 0;
                for (AbstractInsnNode in : m.instructions.toArray()) {
                    AbstractInsnNode nx = in.getNext();
                    if (in.getOpcode() == BIPUSH && ((IntInsnNode) in).operand == 8 && nx instanceof FieldInsnNode
                            && nx.getOpcode() == PUTFIELD && ((FieldInsnNode) nx).owner.equals("n") && ((FieldInsnNode) nx).name.equals("q")) {
                        ((IntInsnNode) in).operand = HB.TALL / 16;
                        k++;
                    }
                }
                grid[0] += k;
                return k;
            }
        });
        HBAsm.expect("render grid height", grid[0], 1);
        HBAsm.expect("entity listener", joined[0], 1);
        mc.g = (n) HBMirror.cloneAs(old, c);
    }

    /** Gameplay limits at y=127/128 in blocks and items. Each one is optional. */
    static void gameplay() {
        try { itemBlocks(); } catch (Throwable t) { HB.warn("block placement stays limited to y=127 (" + t + ")"); }
        try { doorItems(); } catch (Throwable t) { HB.warn("doors stay limited to y=126 (" + t + ")"); }
        try { pistons(); } catch (Throwable t) { HB.warn("pistons stay limited to y=127 (" + t + ")"); }
        try { mushrooms(); } catch (Throwable t) { HB.warn("mushrooms above y=127 will pop off (" + t + ")"); }
        try { saplings(); } catch (Throwable t) { HB.warn("trees from saplings stay limited to y=127 (" + t + ")"); }
    }

    /** Patch every method with a World parameter: int constant `from` -> HB.<hook>(world). */
    static HBAsm.MethodPatch worldConst(final int from, final String hook) {
        return new HBAsm.MethodPatch() {
            public int apply(MethodNode m) {
                int w;
                try { w = HBPatcher.worldLocal(m); } catch (IllegalStateException e) { return 0; }
                return HBAsm.replaceConst(m, from, HBPatcher.worldHook(w, hook));
            }
        };
    }

    /**
     * ItemBlock refuses solid blocks at y=127; make that the world's top instead. Wool, logs,
     * leaves, slabs, pistons etc. use subclasses of ItemBlock that inherit the same placement
     * method, so each of those classes gets its own copy too.
     */
    static void itemBlocks() throws Exception {
        java.util.Map<Class<?>, Class<?>> copies = new java.util.HashMap<Class<?>, Class<?>>();
        int n = 0;
        for (int i = 0; i < gm.c.length; i++) {
            gm it = gm.c[i];
            if (!(it instanceof ck)) continue;
            Class<?> k = it.getClass();
            if (!copies.containsKey(k)) {
                Class<?> copy = null;
                try {
                    String base = k.getName().replace('.', '/');
                    copy = HBAsm.subclassCopy(base, "ck", "HBItemBlock" + (k == ck.class ? "" : "_" + copies.size()), false,
                            worldConst(127, "maxBlockY"));
                } catch (Throwable t) {
                    HB.warn(k.getName() + " keeps the y=127 placement limit (" + t + ")");
                }
                copies.put(k, copy);
            }
            Class<?> copy = copies.get(k);
            if (copy == null) continue;
            gm.c[i] = (gm) HBMirror.cloneAs(it, copy);
            HB.replaceStaticRefs(gm.class, it, gm.c[i]);
            n++;
        }
        if (HB.debug) HB.info("replaced " + n + " block items (" + copies.size() + " classes)");
    }

    /** Doors: ItemDoor asks BlockDoor.canPlaceBlockAt, which refuses y >= 127. */
    static void doorItems() throws Exception {
        final int[] calls = {0};
        Class<?> c = HBAsm.subclassCopy("hu", "HBItemDoor", false, new HBAsm.MethodPatch() {
            public int apply(MethodNode m) {
                int k = 0;
                for (AbstractInsnNode in : m.instructions.toArray()) {
                    if (in instanceof MethodInsnNode && in.getOpcode() == INVOKEVIRTUAL && ((MethodInsnNode) in).owner.equals("uu")
                            && ((MethodInsnNode) in).name.equals("a") && ((MethodInsnNode) in).desc.equals("(Lfd;III)Z")) {
                        m.instructions.set(in, new MethodInsnNode(INVOKESTATIC, "HB", "doorCanPlace", "(Luu;Lfd;III)Z", false));
                        k++;
                    }
                }
                calls[0] += k;
                return k;
            }
        });
        HBAsm.expect("door placement check", calls[0], 1);
        swapItems(hu.class, c);
    }

    static void pistons() throws Exception {
        swapBlocks(jq.class, HBAsm.subclassCopy("jq", "HBPiston", false, worldConst(127, "maxBlockY")));
    }

    static void mushrooms() throws Exception {
        swapBlocks(tl.class, HBAsm.subclassCopy("tl", "HBMushroom", false, worldConst(128, "height")));
    }

    /** Saplings grow trees through generator classes that stop at y=128; give them copies that don't. */
    static void saplings() throws Exception {
        final String[] gens = {"k", "ws", "yh"};
        for (String g : gens)
            HBAsm.renamedCopy(g, "HBTree_" + g, new HBAsm.MethodPatch() {
                public int apply(MethodNode m) { return HBAsm.replaceConst(m, 128, HBAsm.constant(HB.TALL)); }
            });
        Class<?> c = HBAsm.subclassCopy("he", "HBSapling", false, new HBAsm.MethodPatch() {
            public int apply(MethodNode m) {
                int k = 0;
                for (AbstractInsnNode in : m.instructions.toArray()) {
                    for (String g : gens) {
                        if (in instanceof TypeInsnNode && ((TypeInsnNode) in).desc.equals(g)) { ((TypeInsnNode) in).desc = "HBTree_" + g; k++; }
                        else if (in instanceof MethodInsnNode && ((MethodInsnNode) in).owner.equals(g)) { ((MethodInsnNode) in).owner = "HBTree_" + g; k++; }
                    }
                }
                return k;
            }
        });
        swapBlocks(he.class, c);
    }

    static void swapBlocks(Class<?> exact, Class<?> copy) throws Exception {
        for (int i = 0; i < uu.m.length; i++) {
            uu b = uu.m[i];
            if (b != null && b.getClass() == exact) {
                uu nb = (uu) HBMirror.cloneAs(b, copy);
                uu.m[i] = nb;
                HB.replaceStaticRefs(uu.class, b, nb);
            }
        }
    }

    static void swapItems(Class<?> exact, Class<?> copy) throws Exception {
        for (int i = 0; i < gm.c.length; i++) {
            gm it = gm.c[i];
            if (it != null && it.getClass() == exact) {
                gm ni = (gm) HBMirror.cloneAs(it, copy);
                gm.c[i] = ni;
                HB.replaceStaticRefs(gm.class, it, ni);
            }
        }
    }
}
