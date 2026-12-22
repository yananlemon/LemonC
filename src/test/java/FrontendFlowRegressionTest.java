import org.junit.Test;
import site.ilemon.lexer.*;
import site.ilemon.parser.*;
import site.ilemon.semantic.*;
import site.ilemon.exception.LexException;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.File;
import static org.junit.Assert.*;

public class FrontendFlowRegressionTest {
    private SemanticResult analyze(String body) throws Exception {
        Path dir = Files.createTempDirectory("lemon-flow-");
        Path source = dir.resolve("Flow.lemon");
        try {
            Files.write(source, ("class Flow { " + body + " }").getBytes(StandardCharsets.UTF_8));
            return SemanticVisitor.collecting().analyze(new Parser(new Lexer(source.toFile())).parse());
        } finally { Files.deleteIfExists(source); Files.deleteIfExists(dir); }
    }

    @Test public void loopVariableIsNotVisibleAfterFor() throws Exception {
        SemanticResult result = analyze("void main(){for(int i=0;i<2;i++){}printf(\"%d\",i);}");
        assertFalse(result.isSuccess());
        assertTrue(result.getDiagnostics().toString().contains("i"));
    }

    @Test public void continueEdgesMustInitializeUpdateReads() throws Exception {
        SemanticResult result = analyze("void main(){int x; int i=0; for(i=0;i<2;i=x){if(i==0){continue;}x=2;}}");
        assertFalse(result.isSuccess());
        assertTrue(result.getDiagnostics().toString(), result.getDiagnostics().toString().contains("x"));
    }
    @Test public void everyContinuePathCanInitializeUpdate() throws Exception {
        assertTrue(analyze("void main(){int x;int i=0;for(i=0;i<2;i=x){if(i==0){x=1;continue;}x=2;}}").isSuccess());
    }
    @Test public void breakDoesNotFeedTheForUpdate() throws Exception {
        assertTrue(analyze("void main(){int x;int i=0;for(i=0;i<2;i=x){if(i==0){break;}x=2;}}").isSuccess());
    }
    @Test public void allBreakPathsMustInitializeLoopExitReads() throws Exception {
        assertFalse(analyze("void f(bool b){int x;while(true){if(b){break;}x=1;break;}printf(\"%d\",x);}void main(){}").isSuccess());
    }
    @Test public void nestedBreakDoesNotExitTheOuterLoop() throws Exception {
        assertTrue(analyze("int f(){while(true){while(true){break;}return 1;}}void main(){}").isSuccess());
    }
    @Test public void unreachableAssignmentCannotInitializeAReachableRead() throws Exception {
        assertFalse(analyze("void main(){int x;while(true){break;x=1;}printf(\"%d\",x);}").isSuccess());
    }
    @Test public void deadCodeStillChecksNamesAndTypes() throws Exception {
        assertFalse(analyze("void main(){return;missing=1;}").isSuccess());
        assertFalse(analyze("void main(){return;int x=true;}").isSuccess());
    }
    @Test public void possiblyZeroIterationLoopCannotGuaranteeAssignmentOrReturn() throws Exception {
        assertFalse(analyze("void f(bool b){int x;while(b){x=1;}printf(\"%d\",x);}void main(){}").isSuccess());
        assertFalse(analyze("int f(bool b){while(b){return 1;}}void main(){}").isSuccess());
    }
    @Test public void infiniteLoopNeedNotFallThroughANonVoidMethod() throws Exception {
        assertTrue(analyze("int f(){for(;;){}}void main(){}").isSuccess());
    }
    @Test public void shortCircuitedReadsAreUnreachableButStillTypeChecked() throws Exception {
        assertTrue(analyze("void main(){bool x;bool a=false && x;bool b=true || x;}").isSuccess());
        assertFalse(analyze("void main(){bool x;bool a=true && x;}").isSuccess());
        assertFalse(analyze("void main(){bool a=false && 1;}").isSuccess());
    }
    @Test public void malformedNumbersFailInLexer() throws Exception {
        for (String literal : new String[]{"1abc", "1.0ff", "1e2x", "1.2.3", "1e+", "1.\u0661"}) {
            Path file = Files.createTempFile("number-", ".lemon");
            try {
                Files.write(file, literal.getBytes(StandardCharsets.UTF_8));
                try { new Lexer(file.toFile()).lexicalAnalysis(); fail(literal); }
                catch (LexException expected) { assertTrue(expected.getMessage().contains("line 1")); }
            } finally { Files.deleteIfExists(file); }
        }
    }
    @Test public void integerBoundaryAndFloatingOverflowHaveDefinedBehavior() throws Exception {
        assertTrue(analyze("void main(){int x=-2147483647-1;float f=1e50f;double d=1e400;}").isSuccess());
    }
}
