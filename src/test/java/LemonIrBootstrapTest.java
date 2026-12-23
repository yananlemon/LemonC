import org.junit.BeforeClass;
import org.junit.Test;
import site.ilemon.bootstrap.Bootstrap;
import site.ilemon.bootstrap.BootstrapIrReader;
import site.ilemon.ir.*;
import site.ilemon.vm.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Base64;
import static org.junit.Assert.*;

public class LemonIrBootstrapTest {
    private static final Path GENERATOR = Paths.get("studio-native/GenerateIR.lemon");
    private static Script compiler;
    private static String firstIr;
    private static String firstCode;

    private static String read(Path p) throws Exception {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @BeforeClass
    public static void buildCompiler() throws Exception {
        Script seed = Bootstrap.loadCompiler(GENERATOR);
        firstIr = Bootstrap.generate(seed, read(GENERATOR));
        firstCode = Bootstrap.bytecode(BootstrapIrReader.read(firstIr));
        compiler = VmBytecodeParser.parse(firstCode);
    }

    @Test
    public void reloadedCompilerReproducesItself() throws Exception {
        String next = Bootstrap.generate(compiler, read(GENERATOR));
        assertEquals(firstIr, next);
        assertEquals(firstCode, Bootstrap.bytecode(BootstrapIrReader.read(next)));
    }

    @Test
    public void sharedSemanticPassIsIdentical() throws Exception {
        String source = read(GENERATOR).replace("\r\n", "\n");
        String semantic = read(Paths.get("studio-native/Semantic.lemon")).replace("\r\n", "\n");
        String marker = "    // BEGIN SHARED SEMANTIC\n";
        assertEquals(semantic.substring(semantic.indexOf("    struct Check"), semantic.indexOf("    void main()")),
                source.substring(source.indexOf(marker) + marker.length(), source.indexOf("    // END SHARED SEMANTIC")));
    }

    private static IrProgram compile(String source) {
        return BootstrapIrReader.read(Bootstrap.generate(compiler, source));
    }

    private static LemonVm machine(String source) {
        IrProgram ir = compile(source);
        new IrToJvmTranslator(ir).translate();
        return new LemonVm(VmBytecodeParser.parse(Bootstrap.bytecode(ir)));
    }

    @Test
    public void compiledExamplesMatchManifest() throws Exception {
        for (String line : Files.readAllLines(Paths.get("examples/example-output-manifest.tsv"), StandardCharsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] row = line.split("\t", -1);
            String source = read(Paths.get("examples", row[0] + ".lemon"));
            String expected = new String(Base64.getDecoder().decode(row[1]), StandardCharsets.UTF_8);
            assertEquals(row[0], expected.replace("\r\n", "\n"), machine(source).run().replace("\r\n", "\n"));
        }
    }

    @Test
    public void evaluationOrderShortCircuitAndLoops() {
        String code = "class D {bool effect(){printf(\"bad\");return true;}"
                + "int arg(){printf(\"before\");return 7;}void main(){bool b=false;"
                + "if(b && effect())printf(\"bad\"); if(!b || effect())printf(\"x%d\",arg());"
                + "int i;for(i=0;i<4;i++){if(i==1)continue;while(true){break;}if(i==3)break;printf(\"%d\",i);}}}";
        assertEquals("xbefore702", machine(code).run());
    }

    @Test
    public void boundsCheckPrecedesRhsAndIndexRunsOnce() {
        String code = "class D {int pos(){printf(\"i\");return 2;}int rhs(){printf(\"bad\");return 5;}"
                + "void main(){int a[1];a[pos()]=rhs();}}";
        LemonVm vm = machine(code);
        assertThrows(VmException.class, vm::run);
        assertEquals("i", vm.getOutput());
    }

    @Test
    public void aggregatesEnumsAndStringsSurviveReload() throws Exception {
        assertEquals("Lemon 18 172.5", machine(read(Paths.get("studio-native/Students.lemon"))).run());
        assertEquals("2 x 3 = 18", machine(read(Paths.get("studio-native/Matrix.lemon"))).run());
        String program = "class D {enum K{None,A,B}struct T{K kind;String text;}"
                + "void set(T item){item.kind=K.B;item.text=\"  a\\\\b\\t\\n  \";}"
                + "void main(){T items[2];set(items[1]);if(items[1].kind==K.B)printf(\"%s\",items[1].text);}}";
        assertEquals("  a\\b\t\n  ",machine(program).run());
    }

    @Test
    public void errorsAndIncompleteIrAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> compile("class D{void main(){int x=false;}}"));
        assertThrows(IllegalArgumentException.class, () -> BootstrapIrReader.read("CLASS D\nFUNC main VOID\n"));
        assertThrows(RuntimeException.class, () -> BootstrapIrReader.read(
                "CLASS D\nFUNC main VOID\nLABEL start\nJMP missing\nEND\nDONE\n"));
    }
}
