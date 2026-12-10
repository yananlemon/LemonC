import org.junit.Test;
import site.ilemon.ir.*;
import site.ilemon.ir.Backpatcher.PatchList;

import static org.junit.Assert.*;

public class BackpatcherTest {
    @Test
    public void mergedChainsPatchEveryHoleIncludingEmptyInputs() {
        Backpatcher patches = new Backpatcher();
        IrInstruction first = new IrInstruction(IrOpcode.JMP);
        IrInstruction second = new IrInstruction(IrOpcode.BR_TRUE);
        PatchList chain = patches.merge(patches.empty(), patches.makelist(first, "entry#0"));
        chain = patches.merge(chain, patches.makelist(second, "entry#1"));
        assertNull(first.getLabelTarget());
        assertNull(second.getLabelTarget());
        patches.backpatch(chain, "end");
        assertEquals("end", first.getLabelTarget());
        assertEquals("end", second.getLabelTarget());
    }

    @Test(expected = IllegalStateException.class)
    public void rejectsDoubleBackpatch() {
        Backpatcher patches = new Backpatcher();
        PatchList list = patches.makelist(new IrInstruction(IrOpcode.JMP), "entry#0");
        patches.backpatch(list, "end");
        patches.backpatch(list, "end");
    }

    @Test(expected = IllegalStateException.class)
    public void rejectsMergedAliasReuse() {
        Backpatcher patches = new Backpatcher();
        PatchList list = patches.makelist(new IrInstruction(IrOpcode.JMP), "entry#0");
        patches.merge(list, patches.empty());
        patches.backpatch(list, "end");
    }

    @Test(expected = IllegalStateException.class)
    public void rejectsCrossFunctionChain() {
        new Backpatcher().backpatch(new Backpatcher().empty(), "end");
    }

    @Test(expected = IllegalStateException.class)
    public void rejectsCyclicMerge() {
        Backpatcher patches = new Backpatcher();
        PatchList list = patches.empty();
        patches.merge(list, list);
    }

    @Test(expected = IllegalStateException.class)
    public void rejectsUnpatchedJumpAtFunctionEnd() {
        Backpatcher patches = new Backpatcher();
        IrInstruction jump = new IrInstruction(IrOpcode.JMP);
        patches.makelist(jump, "entry#0");
        patches.verifyComplete(functionWith(jump));
    }

    @Test(expected = IllegalStateException.class)
    public void rejectsDirectTargetAssignmentBypassingChains() {
        IrInstruction jump = new IrInstruction(IrOpcode.JMP);
        jump.setLabelTarget("end");
        new Backpatcher().verifyComplete(functionWith(jump));
    }

    @Test(expected = IllegalStateException.class)
    public void rejectsTargetMutationAfterBackpatch() {
        Backpatcher patches = new Backpatcher();
        IrInstruction jump = new IrInstruction(IrOpcode.JMP);
        patches.backpatch(patches.makelist(jump, "entry#0"), "end");
        jump.setLabelTarget("entry");
        patches.verifyComplete(functionWith(jump));
    }

    @Test(expected = IllegalStateException.class)
    public void rejectsMissingDestinationBlock() {
        Backpatcher patches = new Backpatcher();
        IrInstruction jump = new IrInstruction(IrOpcode.JMP);
        patches.backpatch(patches.makelist(jump, "entry#0"), "missing");
        patches.verifyComplete(functionWith(jump));
    }

    @Test
    public void acceptsCompletelyPatchedFunction() {
        Backpatcher patches = new Backpatcher();
        IrInstruction jump = new IrInstruction(IrOpcode.JMP);
        patches.backpatch(patches.makelist(jump, "entry#0"), "end");
        patches.verifyComplete(functionWith(jump));
    }

    private IrFunction functionWith(IrInstruction jump) {
        IrFunction function = new IrFunction("main");
        IrBlock entry = new IrBlock("entry");
        entry.addInstruction(jump);
        function.addBlock(entry);
        IrBlock end = new IrBlock("end");
        end.addInstruction(new IrInstruction(IrOpcode.RET));
        function.addBlock(end);
        return function;
    }
}
