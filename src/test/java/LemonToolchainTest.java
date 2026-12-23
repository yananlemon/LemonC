import org.junit.BeforeClass;
import org.junit.Test;
import site.ilemon.bootstrap.Bootstrap;
import site.ilemon.bootstrap.BootstrapIrReader;
import site.ilemon.bootstrap.LemonToolchain;
import site.ilemon.vm.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import static org.junit.Assert.*;

public class LemonToolchainTest {
    private static LemonToolchain compiler;
    private static String frontSource, backSource, front, back;

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    @BeforeClass
    public static void bootstrap() throws Exception {
        frontSource = read("studio-native/GenerateIR.lemon");
        backSource = read("studio-native/EmitLbc.lemon");
        Script seed = Bootstrap.loadCompiler(Paths.get("studio-native/GenerateIR.lemon"));
        String seedFront = Bootstrap.bytecode(BootstrapIrReader.read(Bootstrap.generate(seed, frontSource)));
        String seedBack = Bootstrap.bytecode(BootstrapIrReader.read(Bootstrap.generate(seed, backSource)));
        LemonToolchain initial = new LemonToolchain(seedFront, seedBack);
        front = initial.compile(frontSource);
        back = initial.compile(backSource);
        compiler = new LemonToolchain(front, back);
    }

    @Test public void forDeclarationScope() throws Exception {
        String source = "class LoopScope { void main(){int sum=0;"
                + "for(int i=0;i<3;i++){for(int j=0;j<4;j++){if(j==1)continue;if(j==3)break;sum=sum+i+j;}}"
                + "for(int i=0;i<2;i++)sum++;int i=7;printf(\"%d %d\",sum,i);}}";
        assertEquals("14 7", run(source));
        assertThrows(IllegalArgumentException.class, () ->
                compiler.compile("class Leak{void main(){for(int i=0;i<2;i++){}printf(\"%d\",i);}}"));
    }

    @Test public void bothProgramsReproduceTheirBytecode() {
        assertEquals(front, compiler.compile(frontSource));
        assertEquals(back, compiler.compile(backSource));
    }

    private String run(String text) {
        return new LemonVm(VmBytecodeParser.parse(compiler.compile(text))).run();
    }

    @Test public void entireManifestUsesLemonBackend() throws Exception {
        int count = 0;
        for (String row : Files.readAllLines(Paths.get("examples/example-output-manifest.tsv"))) {
            if (row.isEmpty() || row.startsWith("#")) continue;
            String[] parts = row.split("\t", -1);
            String expected = new String(Base64.getDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            assertEquals(parts[0], expected.replace("\r\n","\n"), run(read("examples/" + parts[0] + ".lemon")).replace("\r\n","\n"));
            count++;
        }
        assertTrue(count >= 87);
    }

    @Test public void arraysRecordsAndLiterals() throws Exception {
        assertEquals("Lemon 18 172.5", run(read("studio-native/Students.lemon")));
        assertEquals("2 x 3 = 18", run(read("studio-native/Matrix.lemon")));
        assertEquals("255 63 -2147483648 1.5 2.0 \"\\\t 中",run("class D {void main(){"
                + "printf(\"%d %d %d %f %f %s\",0xff,077,-2147483648,1.5f,2d,\"\\\"\\\\\\t 中\");}}"));
    }

    @Test public void semanticFailureStopsBeforeEmission() {
        assertThrows(IllegalArgumentException.class, () -> compiler.compile("class D{void main(){int x=false;}}"));
    }
}
