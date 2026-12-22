import org.junit.BeforeClass;
import org.junit.Test;
import site.ilemon.ir.AstToIrTranslator;
import site.ilemon.ir.IrToVmTranslator;
import site.ilemon.lexer.Lexer;
import site.ilemon.optimizer.AstOptimizer;
import site.ilemon.parser.Parser;
import site.ilemon.semantic.SemanticVisitor;
import site.ilemon.vm.LemonVm;
import site.ilemon.vm.Script;
import site.ilemon.vm.VmBytecodeParser;
import site.ilemon.vm.VmBytecodeWriter;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.stream.Stream;
import static org.junit.Assert.*;

public class LemonSemanticTest {
    private static Script analyzer;

    @BeforeClass
    public static void compileAnalyzer() throws Exception {
        SemanticVisitor semantic = new SemanticVisitor();
        semantic.visit(new Parser(new Lexer(new File("studio-native/Semantic.lemon"))).parse());
        Script script = new IrToVmTranslator(new AstToIrTranslator().translate(
                new AstOptimizer().optimize(semantic.getTypedProgram()))).translate();
        analyzer = VmBytecodeParser.parse(VmBytecodeWriter.write(script, "Semantic"));
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private String check(String text) {
        LemonVm vm = new LemonVm(analyzer);
        vm.setTextReader(path -> {
            assertEquals("Semantic.lemon", path);
            return text;
        });
        return vm.run();
    }

    @Test
    public void sharedParserStaysInSync() throws Exception {
        String parser = read(Paths.get("studio-native/Parser.lemon"));
        String semantic = read(Paths.get("studio-native/Semantic.lemon"));
        String begin = "    // BEGIN SHARED PARSER\n";
        assertEquals(parser.substring(parser.indexOf("    // BEGIN SHARED TYPES"), parser.indexOf("    // Serialize the tree")),
                semantic.substring(semantic.indexOf(begin) + begin.length(), semantic.indexOf("    // END SHARED PARSER")));
    }

    @Test
    public void corpusAgreesWithJavaFrontEnd() throws Exception {
        for (String dir : new String[]{"examples", "studio-native"}) {
            try (Stream<Path> files = Files.walk(Paths.get(dir))) {
                for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".lemon"))::iterator) {
                    SemanticVisitor reference = SemanticVisitor.collecting();
                    reference.visit(new Parser(new Lexer(file.toFile())).parse());
                    String result = check(read(file));
                    assertTrue(file + " " + result, result.startsWith(reference.passOrNot()
                            ? "SEMANTIC OK " : "SEMANTIC ERROR "));
                    if (file.endsWith("SemanticFail.lemon")) assertEquals("SEMANTIC ERROR 6:13 outside loop\n", result);
                }
            }
        }
    }

    private String wrap(String body) {
        return "class D { enum Color{Red,Blue} enum Other{Red} struct Point{int x;String name;}"
                + "int get(int x){return x;} void use(Point a){} void grid(int a[][]){}"
                + "void main(){bool b=true;\n" + body + "}}";
    }

    @Test
    public void rejectsInvalidProgramsWithLocations() {
        for (String body : new String[]{
                "int x=x;", "int x; x++;", "int x; if(b)x=1; printf(\"%d\",x);",
                "int x; while(b){x=2;} get(x);", "int x;while(true){if(b)break;x=1;break;}get(x);",
                "int x;for(;;x++){if(b)continue;x=1;}", "int x; {int x;}", "{int x=0;} get(x);",
                "if(1){}", "if(false && unknown){}", "break;", "continue;", "return 1;",
                "noSuch();", "get();", "get(1,2);", "get(false);", "int x=grid();", "int x=print();",
                "int x=readDouble();", "bool x=1;", "String s=\"abc\";s[0]='a';", "char c=99;",
                "int a[true];", "int a[2];a[false]=1;", "int a[2];grid(a);", "int a[2][3];get(a[0]);",
                "int a[2];a.length=0;", "int a[2];a[1+0]++;", "int a[2];int z=a.rows;",
                "Color c=Other.Red;", "Color c=Color.Unknown;", "if(Color.Red==Other.Red){}",
                "Point p; p.z=0;", "Point p;p.x=false;", "Point p;Point q;p=q;", "Point ps[3];use(ps);",
                "int x=1;printf(\"%s\",x);", "printf(\"%d\");", "printf(\"%%\");", "printf(\"x\",1);",
                "std.file.readText(1);", "std.str.substring(\"a\",0);", "std.io.readInt(3);",
                "int x=1.5%2;", "bool x=1&&true;", "int x=-true;", "Point p;int x=use(p);"
        }) {
            String result = check(wrap(body));
            assertTrue(body + " " + result, result.startsWith("SEMANTIC ERROR 2:"));
        }
        assertEquals("SEMANTIC ERROR 2:5 undeclared variable missing\n", check(wrap("get(missing);")));
        for (String methods : new String[]{"void f(){}", "int main(){return 1;}", "void main(int x){}",
                "void main(){}void main(){}", "int f(bool b){if(b)return 1;}void main(){}",
                "int f(){return false;}void main(){}", "void f(int x,int x){}void main(){}",
                "enum K{A,A}void main(){}", "struct P{int x;bool x;}void main(){}"}) {
            String result = check("class D {" + methods + "}");
            assertTrue(methods + " " + result, result.startsWith("SEMANTIC ERROR "));
        }
    }

    @Test
    public void reachablePathsAndNominalTypes() {
        for (String body : new String[]{
                "int x;if(b)x=1;else return; get(x);", "int x;if(true)x=1;get(x);",
                "int x;while(true){if(b){x=1;break;}else continue;}get(x);",
                "int x;for(;;){while(b){break;}x=1;break;}get(x);",
                "int x;bool test=false && x==1;", "{int x=0;get(x);}{bool x=true;}",
                "Point ps[3];ps[1].x=3;use(ps[1]);", "int a[2][3]; grid(a);get(a.cols);",
                "String s=\"ab\"; char x=s[0]; double y=x; printf(\"%c %f\",x,y);",
                "Color c=Color.Red; if(c==Color.Blue) return;", "int i;for(i=0;i<10;i++)get(i);"
        }) {
            String result = check(wrap(body));
            assertTrue(body + " " + result, result.startsWith("SEMANTIC OK "));
        }
        String forward = "class D {void main(){even(3);} bool odd(int n){return n!=0 && even(n-1);}"
                + "bool even(int n){return n==0 || odd(n-1);}}";
        assertTrue(check(forward).contains("methods=3"));
        assertTrue(check("class D {void main(){int x=std.io.readInt();}bool readInt(){return true;}}")
                .startsWith("SEMANTIC OK "));
    }
}
