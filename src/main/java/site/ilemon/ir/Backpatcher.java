package site.ilemon.ir;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Function-local, destructive linked patch lists. Merge is O(1); each hole is patched once. */
public final class Backpatcher {
    private final Map<IrInstruction, Hole> holes = new IdentityHashMap<IrInstruction, Hole>();
    private final Consumer<String> trace;
    private int nextListId;

    public Backpatcher() { this(null); }

    public Backpatcher(Consumer<String> trace) { this.trace = trace; }

    private static final class Hole {
        private final IrInstruction instruction;
        private Hole next;
        private String target;
        private Hole(IrInstruction instruction) { this.instruction = instruction; }
    }

    public static final class PatchList {
        private final Backpatcher owner;
        private final int id;
        private final Hole head;
        private final Hole tail;
        private boolean consumed;

        private PatchList(Backpatcher owner, Hole head, Hole tail) {
            this.owner = owner;
            this.id = owner.nextListId++;
            this.head = head;
            this.tail = tail;
        }

        public boolean isEmpty() { owner.requireLive(this); return head == null; }
    }

    public PatchList empty() {
        PatchList list = new PatchList(this, null, null);
        log("empty L" + list.id + " = []");
        return list;
    }

    public PatchList makelist(IrInstruction instruction, String location) {
        if (!isJump(instruction) || instruction.getLabelTarget() != null || holes.containsKey(instruction)) {
            throw new IllegalStateException("makelist requires a fresh unresolved jump");
        }
        Hole hole = new Hole(instruction);
        holes.put(instruction, hole);
        PatchList list = new PatchList(this, hole, hole);
        log("makelist L" + list.id + " = [" + location + " " + instruction.getOpcode() + " -> ?]");
        return list;
    }

    /** Consumes both inputs: callers cannot reuse an alias of a merged chain. */
    public PatchList merge(PatchList left, PatchList right) {
        requireLive(left);
        requireLive(right);
        if (left == right) throw new IllegalStateException("Cannot merge a patch list with itself");
        if (left.tail != null) left.tail.next = right.head;
        PatchList merged = new PatchList(this, left.head != null ? left.head : right.head,
                right.tail != null ? right.tail : left.tail);
        left.consumed = true;
        right.consumed = true;
        log("merge L" + left.id + " + L" + right.id + " -> L" + merged.id);
        return merged;
    }

    public void backpatch(PatchList list, String target) {
        requireLive(list);
        if (target == null || target.isEmpty()) throw new IllegalArgumentException("Missing patch target");
        for (Hole hole = list.head; hole != null; hole = hole.next) {
            if (hole.target != null || hole.instruction.getLabelTarget() != null) {
                throw new IllegalStateException("Jump has already been patched");
            }
        }
        for (Hole hole = list.head; hole != null; hole = hole.next) {
            hole.instruction.setLabelTarget(target);
            hole.target = target;
        }
        list.consumed = true;
        log("backpatch L" + list.id + " -> " + target);
    }

    /** Rejects missing/double/bypassed patches and targets outside this function. */
    public void verifyComplete(IrFunction function) {
        Set<String> labels = new HashSet<String>();
        Set<IrInstruction> seen = Collections.newSetFromMap(new IdentityHashMap<IrInstruction, Boolean>());
        for (IrBlock block : function.getBlocks()) labels.add(block.getLabel());
        for (IrBlock block : function.getBlocks()) {
            for (IrInstruction instruction : block.getInstructions()) {
                if (!isJump(instruction)) continue;
                Hole hole = holes.get(instruction);
                if (hole == null || hole.target == null || !hole.target.equals(instruction.getLabelTarget())
                        || !labels.contains(hole.target) || !seen.add(instruction)) {
                    throw new IllegalStateException("Invalid or bypassed backpatch in " + function.getName());
                }
            }
        }
        if (seen.size() != holes.size()) throw new IllegalStateException("Detached pending jump");
        log("complete " + function.getName() + ": " + seen.size() + " jumps patched exactly once");
    }

    private void requireLive(PatchList list) {
        if (list == null || list.owner != this || list.consumed) {
            throw new IllegalStateException("Patch list belongs to another function or was already consumed");
        }
    }

    private static boolean isJump(IrInstruction instruction) {
        return instruction.getOpcode() == IrOpcode.JMP || instruction.getOpcode() == IrOpcode.BR_TRUE
                || instruction.getOpcode() == IrOpcode.BR_FALSE;
    }

    private void log(String event) { if (trace != null) trace.accept(event); }
}
