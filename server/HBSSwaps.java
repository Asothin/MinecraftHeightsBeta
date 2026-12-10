import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/**
 * Blocks and items that already exist when HeightsBeta starts and are replaced by patched
 * subclass copies, once, after all mods have loaded (server names; see the client's HBSwaps).
 */
final class HBSSwaps implements Opcodes {
    private HBSSwaps() {}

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
                int w = HBAsm.paramLocal(m, "dj");
                if (w < 0) return 0;
                return HBAsm.replaceConst(m, from, HBSPatcher.worldHook(w, hook));
            }
        };
    }

    /** ItemBlock (and each of its subclasses) refuses solid blocks at y=127; make that the world's top. */
    static void itemBlocks() throws Exception {
        java.util.Map<Class<?>, Class<?>> copies = new java.util.HashMap<Class<?>, Class<?>>();
        int n = 0;
        for (int i = 0; i < ej.c.length; i++) {
            ej it = ej.c[i];
            if (!(it instanceof bk)) continue;
            Class<?> k = it.getClass();
            if (!copies.containsKey(k)) {
                Class<?> copy = null;
                try {
                    String base = k.getName().replace('.', '/');
                    copy = HBAsm.subclassCopy(base, "bk", "HBItemBlock" + (k == bk.class ? "" : "_" + copies.size()), false,
                            worldConst(127, "maxBlockY"));
                } catch (Throwable t) {
                    HB.warn(k.getName() + " keeps the y=127 placement limit (" + t + ")");
                }
                copies.put(k, copy);
            }
            Class<?> copy = copies.get(k);
            if (copy == null) continue;
            ej.c[i] = (ej) HBMirror.cloneAs(it, copy);
            HB.replaceStaticRefs(ej.class, it, ej.c[i]);
            n++;
        }
        if (HB.debug) HB.info("replaced " + n + " block items (" + copies.size() + " classes)");
    }

    /** Doors: ItemDoor asks BlockDoor.canPlaceBlockAt, which refuses y >= 127. */
    static void doorItems() throws Exception {
        final int[] calls = {0};
        Class<?> c = HBAsm.subclassCopy("fg", "HBItemDoor", false, new HBAsm.MethodPatch() {
            public int apply(MethodNode m) {
                int k = 0;
                for (AbstractInsnNode in : m.instructions.toArray()) {
                    if (in instanceof MethodInsnNode && in.getOpcode() == INVOKEVIRTUAL && ((MethodInsnNode) in).owner.equals("na")
                            && ((MethodInsnNode) in).name.equals("a") && ((MethodInsnNode) in).desc.equals("(Ldj;III)Z")) {
                        m.instructions.set(in, new MethodInsnNode(INVOKESTATIC, "HB", "doorCanPlace", "(Lna;Ldj;III)Z", false));
                        k++;
                    }
                }
                calls[0] += k;
                return k;
            }
        });
        HBAsm.expect("door placement check", calls[0], 1);
        swapItems(fg.class, c);
    }

    static void pistons() throws Exception {
        swapBlocks(gi.class, HBAsm.subclassCopy("gi", "HBPiston", false, worldConst(127, "maxBlockY")));
    }

    static void mushrooms() throws Exception {
        swapBlocks(md.class, HBAsm.subclassCopy("md", "HBMushroom", false, worldConst(128, "height")));
    }

    /** Saplings grow trees through generator classes that stop at y=128; give them copies that don't. */
    static void saplings() throws Exception {
        final String[] gens = {"h", "on", "pn"};
        for (String g : gens)
            HBAsm.renamedCopy(g, "HBTree_" + g, new HBAsm.MethodPatch() {
                public int apply(MethodNode m) { return HBAsm.replaceConst(m, 128, HBAsm.constant(HB.TALL)); }
            });
        Class<?> c = HBAsm.subclassCopy("eu", "HBSapling", false, new HBAsm.MethodPatch() {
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
        swapBlocks(eu.class, c);
    }

    static void swapBlocks(Class<?> exact, Class<?> copy) throws Exception {
        for (int i = 0; i < na.m.length; i++) {
            na b = na.m[i];
            if (b != null && b.getClass() == exact) {
                na nb = (na) HBMirror.cloneAs(b, copy);
                na.m[i] = nb;
                HB.replaceStaticRefs(na.class, b, nb);
            }
        }
    }

    static void swapItems(Class<?> exact, Class<?> copy) throws Exception {
        for (int i = 0; i < ej.c.length; i++) {
            ej it = ej.c[i];
            if (it != null && it.getClass() == exact) {
                ej ni = (ej) HBMirror.cloneAs(it, copy);
                ej.c[i] = ni;
                HB.replaceStaticRefs(ej.class, it, ni);
            }
        }
    }
}
