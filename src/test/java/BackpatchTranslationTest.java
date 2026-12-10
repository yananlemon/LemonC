import org.junit.Test;
import site.ilemon.ir.*;
import site.ilemon.lexer.Lexer;
import site.ilemon.parser.Parser;
import site.ilemon.semantic.SemanticVisitor;
import site.ilemon.typedast.TypedAst;
import site.ilemon.vm.LemonVm;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.*;

public class BackpatchTranslationTest {
    @Test
    public void everyJumpHasAMakelistEventAndResolvedDestination() throws Exception {
        AstToIrTranslator translator = new AstToIrTranslator(true);
        IrProgram ir = translator.translate(parse("void main(){int i=0;while(i<3){i++;"
                + "if(i==1){continue;}else if(i==2){break;}}bool a=true;bool b=false;"
                + "bool c=!(a&&b)||b;if(c){printLine();}}"));
        IrVerifier.verify(ir);
        int jumps = 0;
        for (IrFunction function : ir.getFunctions()) {
            for (IrBlock block : function.getBlocks()) {
                for (IrInstruction instruction : block.getInstructions()) {
                    if (instruction.getOpcode() == IrOpcode.JMP || instruction.getOpcode() == IrOpcode.BR_TRUE
                            || instruction.getOpcode() == IrOpcode.BR_FALSE) {
                        jumps++;
                        assertNotNull(instruction.getLabelTarget());
                    }
                    assertNotEquals(IrOpcode.NOT, instruction.getOpcode());
                }
            }
        }
        int makelists = 0;
        for (String event : translator.getBackpatchTrace()) if (event.contains("makelist ")) makelists++;
        assertEquals(jumps, makelists);
        assertTrue(translator.getBackpatchTrace().toString().contains("merge "));
        assertTrue(translator.getBackpatchTrace().toString().contains("backpatch "));
    }

    @Test
    public void constantsUseSingleChainsWithoutDeadReadsOrCalls() throws Exception {
        AstToIrTranslator translator = new AstToIrTranslator(true);
        IrProgram ir = translator.translate(parse("bool bad(){printf(\"BAD\");return true;}"
                + "void main(){bool uninitialized;bool x=false&&uninitialized;"
                + "bool y=true||bad();if(true){printf(\"ok\");}else{bad();}"
                + "while(false){bad();}for(;false;){bad();}}"));
        IrVerifier.verify(ir);
        assertEquals("ok", new LemonVm(new IrToVmTranslator(ir).translate()).run());
        IrFunction main = ir.getFunctions().get(1);
        for (IrBlock block : main.getBlocks()) {
            for (IrInstruction instruction : block.getInstructions()) {
                assertNotEquals(IrOpcode.CALL, instruction.getOpcode());
                assertNotEquals(IrOpcode.BR_TRUE, instruction.getOpcode());
            }
        }
        assertTrue(translator.getBackpatchTrace().toString().contains("makelist"));
    }

    @Test
    public void emptyInfiniteLoopHasNoSyntheticReturnOrUnresolvedExit() throws Exception {
        IrProgram ir = new AstToIrTranslator(true).translate(parse(
                "int forever(){for(;;){continue;}}void main(){}"));
        IrVerifier.verify(ir);
        for (IrBlock block : ir.getFunctions().get(0).getBlocks()) {
            for (IrInstruction instruction : block.getInstructions()) {
                assertNotEquals(IrOpcode.RET, instruction.getOpcode());
            }
        }
    }

    @Test
    public void traceIsOptionalDeterministicAndResetBetweenPrograms() throws Exception {
        TypedAst.Program typed = parse("void main(){if(true){printLine();}}");
        AstToIrTranslator quiet = new AstToIrTranslator();
        quiet.translate(typed);
        assertTrue(quiet.getBackpatchTrace().isEmpty());
        AstToIrTranslator traced = new AstToIrTranslator(true);
        String firstGraph = IrGraphPrinter.print(traced.translate(typed));
        List<String> firstTrace = traced.getBackpatchTrace();
        String secondGraph = IrGraphPrinter.print(traced.translate(typed));
        assertEquals(firstGraph, secondGraph);
        assertEquals(firstTrace, traced.getBackpatchTrace());
        assertTrue(firstGraph.contains("digraph LemonIR"));
        assertTrue(firstGraph.contains(" -> "));
    }

    private TypedAst.Program parse(String body) throws Exception {
        Path dir = Files.createTempDirectory("backpatch-test-");
        Path file = dir.resolve("Patch.lemon");
        try {
            Files.write(file, ("class Patch {" + body + "}").getBytes(StandardCharsets.UTF_8));
            return new SemanticVisitor().analyze(new Parser(new Lexer(file.toFile())).parse()).getProgram();
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(dir);
        }
    }
}
