import org.junit.Test;
import site.ilemon.codegen.ByteCodeGenerator;
import site.ilemon.codegen.ast.Label;
import site.ilemon.ir.AstToIrTranslator;
import site.ilemon.ir.IrProgram;
import site.ilemon.ir.IrToJvmTranslator;
import site.ilemon.ir.IrToVmTranslator;
import site.ilemon.lexer.Lexer;
import site.ilemon.optimizer.AstOptimizer;
import site.ilemon.parser.Parser;
import site.ilemon.semantic.SemanticVisitor;
import site.ilemon.typedast.TypedAst;
import site.ilemon.vm.LemonVm;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.net.URLClassLoader;
import java.net.URL;
import java.lang.reflect.InvocationTargetException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class CoreRulesTest {
    @Test public void forDeclarationScope() throws Exception {
        String source = "class LoopScope { void main(){int sum=0;"
                + "for(int i=0;i<3;i++){for(int j=0;j<4;j++){if(j==1)continue;if(j==3)break;sum=sum+i+j;}}"
                + "for(int i=0;i<2;i++)sum++;int i=7;printf(\"%d %d\",sum,i);}}";
        checkBothModes(writeSource("LoopScope",source), "", "14 7");
    }

    @Test public void coreScopeLengthsAndIntegerLimits() throws Exception {
        File source = writeSource("CoreRules", "class CoreRules {struct P{int x;} void main(){"
                + "{P a;} {P a;a.x=2;printf(\"%d\",a.x);} {int a=4;printf(\"%d\",a);}"
                + "{int m[1][1];} {int m[1];m[0]=3;printf(\"%d\",m[0]);}"
                + "int n=0;int x[0];int y[1-1];int z[n];int min=-2147483648;"
                + "printf(\" %d%d%d %d\",x.length,y.length,z.length,min);}}");
        checkBothModes(source, "", "243 000 -2147483648");
    }

    @Test public void qualifiedReadsRemainAccessibleWhenShadowed() throws Exception {
        File source = writeSource("QualifiedReads","class QualifiedReads {int readInt(){return 77;}"
                + "void main(){std.io.readInt();int n=std.io.readInt();double d=std.io.readDouble();"
                + "char c=std.io.readChar();String s=std.io.readLine();"
                + "printf(\"%d %d %f %c %s\",readInt(),n,d,c,s);}}");
        checkBothModes(source, "1 42 1.5 L abc\n", "77 42 1.5 L abc");
    }

    private void checkBothModes(File source, String stdin, String expected) throws Exception {
        TypedAst.Program tree = new SemanticVisitor().analyze(new Parser(new Lexer(source)).parse()).getProgram();
        byte[] input = stdin.getBytes(StandardCharsets.UTF_8);
        for (boolean optimize : new boolean[]{false,true}) {
            IrProgram ir = new AstToIrTranslator().translate(optimize ? new AstOptimizer().optimize(tree) : tree);
            String text = site.ilemon.vm.VmBytecodeWriter.write(new IrToVmTranslator(ir).translate(),ir.getClassName());
            assertEquals(expected,new LemonVm(site.ilemon.vm.VmBytecodeParser.parse(text),
                    new java.io.ByteArrayInputStream(input), null).run());
            assertEquals(expected,runJvm(ir, input, false));
        }
    }

    @Test public void rejectInvalidParametersAndMagnitudes() {
        for (String member : new String[]{"void f(void x){}", "void f(int a,void x){}",
                "void f(){int n=2147483648;}", "void f(){int n=0-2147483648;}",
                "void f(){int n=-(2147483648);}", "void f(){int a;{int a;}}",
                "void f(){std.io.unknown();}", "void f(){std.io.readInt(1);}"}) {
            String json=site.ilemon.studio.StudioEngine.diagnosticsJson("class Check {"+member+"void main(){}}");
            assertTrue(member+json,json.contains("\"success\":false"));
        }
    }

    @Test public void addressAndValueAreEachEvaluatedOnce() throws Exception {
        File source = writeSource("Order", "class Order {int i(){printf(\"I\");return 0;}"
                + "int v(){printf(\"V\");return 42;} void main(){int a[1];int b[1][1];"
                + "a[i()]=v();b[i()][i()]=v();printf(\"%d %d\",a[0],b[0][0]);}}");
        checkBothModes(source, "", "IVIIV42 42");
    }

    @Test public void boundsFailBeforeRhsOnBothBackends() throws Exception {
        for (String body : new String[]{"int a[1];a[1]=say();","int a[1][1];a[0][1]=say();",
                "int a[0];a[0]=say();","P a[1];a[-1].x=say();"}) {
            File source = writeSource("BoundsOrder","class BoundsOrder {struct P{int x;}"
                    + "int say(){printf(\"SIDE\");return 1;}void main(){printf(\"start\");"+body+"}}");
            TypedAst.Program tree = new SemanticVisitor().analyze(new Parser(new Lexer(source)).parse()).getProgram();
            for (boolean optimize : new boolean[]{false,true}) {
                IrProgram ir = new AstToIrTranslator().translate(optimize ? new AstOptimizer().optimize(tree) : tree);
                LemonVm vm = new LemonVm(new IrToVmTranslator(ir).translate());
                try {vm.run();org.junit.Assert.fail(body);}
                catch (site.ilemon.vm.VmException ex) {assertTrue(ex.getMessage(),ex.getMessage().contains("越界"));}
                assertEquals("start",vm.getOutput());
                String result = runJvm(ir,new byte[0],true);
                assertTrue(result,result.equals("start"));
            }
        }
    }
    @org.junit.Rule public final org.junit.rules.TemporaryFolder folder = new org.junit.rules.TemporaryFolder();

    private File writeSource(String name, String program) throws Exception {
        File source = new File(folder.newFolder(),name + ".lemon");
        Files.write(source.toPath(),program.getBytes(StandardCharsets.UTF_8));
        return source;
    }

    // A fresh loader isolates static state and verifies deployment of runtime helpers.
    private String runJvm(IrProgram ir, byte[] input, boolean boundsError) throws Exception {
        site.ilemon.ir.IrVerifier.verify(ir);
        Label.resetCounter();
        File dir = folder.newFolder();
        ByteCodeGenerator generator = new ByteCodeGenerator(dir);
        generator.visit(new IrToJvmTranslator(ir).translate());
        jasmin.Main.main(new String[]{"-d",dir.getPath(),generator.getOutputFile().getPath()});
        InputStream in = System.in;
        PrintStream out = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (URLClassLoader loader = new URLClassLoader(new URL[]{dir.toURI().toURL()},null);
             PrintStream capture = new PrintStream(bytes,true,"UTF-8")) {
            System.setIn(new java.io.ByteArrayInputStream(input));
            System.setOut(capture);
            try {
                loader.loadClass(ir.getClassName()).getMethod("main",String[].class)
                        .invoke(null,(Object)new String[0]);
                if (boundsError) org.junit.Assert.fail("Expected an array bounds error");
            } catch (InvocationTargetException ex) {
                if (!boundsError) throw ex;
                assertTrue(ex.getCause().toString(),ex.getCause().toString().contains("越界"));
            }
        } finally {
            System.setIn(in);
            System.setOut(out);
        }
        return bytes.toString("UTF-8");
    }
}
