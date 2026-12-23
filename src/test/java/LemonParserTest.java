import org.junit.BeforeClass;
import org.junit.Test;
import site.ilemon.ir.AstToIrTranslator;
import site.ilemon.ir.IrToVmTranslator;
import site.ilemon.lexer.Lexer;
import site.ilemon.optimizer.AstOptimizer;
import site.ilemon.parser.Parser;
import site.ilemon.semantic.SemanticVisitor;
import site.ilemon.vm.*;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class LemonParserTest {
    private static String bytecode;

    @BeforeClass
    public static void compileParser() throws Exception {
        Parser parser = new Parser(new Lexer(new File("studio-native/Parser.lemon")));
        SemanticVisitor semantic = new SemanticVisitor();
        semantic.visit(parser.parse());
        Script script = new IrToVmTranslator(new AstToIrTranslator().translate(
                new AstOptimizer().optimize(semantic.getTypedProgram()))).translate();
        bytecode = VmBytecodeWriter.write(script, "Parser");
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String parse(String source) {
        LemonVm vm = new LemonVm(VmBytecodeParser.parse(bytecode));
        vm.setTextReader(path -> {
            assertEquals("Parser.lemon", path);
            return source;
        });
        return vm.run();
    }

    @Test
    public void sharedLexerIsIdentical() throws Exception {
        String lexer = read(Paths.get("studio-native/Lexer.lemon"));
        String parser = read(Paths.get("studio-native/Parser.lemon"));
        int methods = lexer.indexOf("    String tokenName");
        assertEquals(lexer.substring(lexer.indexOf("    enum TokenKind"), methods),
                between(parser, "TYPES"));
        assertEquals(lexer.substring(methods, lexer.indexOf("    void main()")),
                between(parser, "LEXER"));
    }

    private String between(String source, String section) {
        String start = "    // BEGIN SHARED " + section + "\n";
        return source.substring(source.indexOf(start) + start.length(), source.indexOf("    // END SHARED " + section));
    }

    @Test
    public void allExamplesAndBothFrontEndsHaveConnectedTrees() throws Exception {
        for (String folder : new String[]{"examples", "studio-native"}) {
            try (Stream<Path> files = Files.walk(Paths.get(folder))) {
                for (Path file : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".lemon"))::iterator) {
                    String text = read(file);
                    Lexer lexer = new Lexer("Input", text);
                    lexer.lexicalAnalysis();
                    String result = parse(text);
                    assertTrue(file + ": " + result.substring(0, Math.min(90, result.length())), result.startsWith("AST "));
                    String[] lines = result.split("\n");
                    int count = lines.length - 1;
                    assertEquals(file.toString(), "AST root=1 nodes=" + count + " tokens=" + (lexer.getTokens().size() - 1), lines[0]);
                    assertTrue(lines[1].startsWith("1 Program 2 0 "));
                    Deque<Integer> pending = new ArrayDeque<>();
                    pending.push(1);
                    Set<Integer> reached = new HashSet<>();
                    while (!pending.isEmpty()) {
                        int id = pending.pop();
                        assertTrue(file + " repeated node " + id, reached.add(id));
                        String[] fields = lines[id].split(" ", 6);
                        assertEquals(id, Integer.parseInt(fields[0]));
                        for (int k = 2; k <= 3; k++) {
                            int ref = Integer.parseInt(fields[k]);
                            if (ref != 0) pending.push(ref);
                        }
                    }
                    assertEquals(file.toString(), count, reached.size());
                }
            }
        }
    }

    @Test
    public void precedenceAndAssociativityAreInTheTree() {
        String result = parse("class D {void main(){int x=9-3-2*4;}}");
        String[] lines = result.split("\n");
        assertTrue(result, result.startsWith("AST "));
        int local = 1;
        while (!lines[local].contains(" Local ")) local++;
        int minus = ref(lines, ref(lines, local, 2), 3);
        int left = ref(lines, minus, 2);
        int right = ref(lines, left, 3);
        assertTrue(lines[minus].endsWith(" -"));
        assertTrue(lines[left].endsWith(" -"));
        assertTrue(lines[right].endsWith(" *"));
        assertTrue(lines[ref(lines, left, 2)].endsWith(" 9"));
        assertTrue(lines[ref(lines, right, 2)].endsWith(" 2"));
    }

    private int ref(String[] lines, int id, int field) {
        return Integer.parseInt(lines[id].split(" ", 6)[field]);
    }

    @Test
    public void failsAtFirstInvalidTokenAndLimitsRecursion() {
        String start = "class D {void main(){\n";
        assertEquals("ERROR 2:9 expected expression\n", parse(start + "int x = ;}}"));
        assertEquals("LEX ERROR 2:1 illegal character\n", parse(start + "@}}"));
        for (String text : new String[]{"", "class", "class D {", "enum E {} class D {}",
                "struct S { int x } class D {}", "class D {void f(int x,){}}",
                start + "if (1 < 2 < 3) {} }}", start + "x = f(1,);}}", start + "int a[;}}",
                start + "return 1 }}", start + "for(;;)", start + "}} extra", start + "Unknown a;}}"}) {
            assertTrue(text, parse(text).startsWith("ERROR "));
        }
        assertTrue(parse(start + "int x=" + String.join("", Collections.nCopies(180, "(")) + "1;}}")
                .contains("nesting limit"));
    }
}
