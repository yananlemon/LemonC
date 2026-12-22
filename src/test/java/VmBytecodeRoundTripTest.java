import org.junit.Test;
import site.ilemon.ast.Ast;
import site.ilemon.ir.AstToIrTranslator;
import site.ilemon.ir.IrProgram;
import site.ilemon.ir.IrToVmTranslator;
import site.ilemon.lexer.Lexer;
import site.ilemon.optimizer.AstOptimizer;
import site.ilemon.parser.Parser;
import site.ilemon.semantic.SemanticVisitor;
import site.ilemon.typedast.TypedAst;
import site.ilemon.vm.LemonVm;
import site.ilemon.vm.Script;
import site.ilemon.vm.VmBytecodeParser;
import site.ilemon.vm.VmBytecodeWriter;

import java.io.File;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * `.lbc` 文本字节码的往返一致性。
 *
 * <p>这是一条独立的验证轴：{@code compile -> emit .lbc -> parse -> run} 的输出必须与
 * 直接 {@code compile -> run} 相同。它能抓到双后端差分测试抓不到的一类错误——
 * 两个后端都从同一个 Script 出发，所以 Script 的序列化/反序列化缺陷对它们是不可见的。</p>
 */
public class VmBytecodeRoundTripTest {

    @Test
    public void lemonLexerMatchesJavaAfterBytecodeReload() throws Exception {
        Script lexer = VmBytecodeParser.parse(VmBytecodeWriter.write(
                compileToVmScript(new File("studio-native/Lexer.lemon")), "Lexer"));
        for (String root : new String[]{"examples", "studio-native"}) {
            try (java.util.stream.Stream<java.nio.file.Path> paths = java.nio.file.Files.walk(
                    java.nio.file.Paths.get(root))) {
                for (java.nio.file.Path path : (Iterable<java.nio.file.Path>) paths
                        .filter(p -> p.toString().endsWith(".lemon"))::iterator) {
                    checkLexer(lexer, path.toString(), new String(java.nio.file.Files.readAllBytes(path),
                            java.nio.charset.StandardCharsets.UTF_8));
                }
            }
        }
        for (String input : new String[]{"", "\uFEFFclass 中文_2\r\n/*a\nb*/ .5 0Xff 077 -2147483648",
                "x 08", "x 0x", "1e+", "x 2147483648", "foo 1.2.3", "x |", "/*",
                "a\n 'ab'", "'\\q'", "\"bad\\z\"", "\"open", "a @", "x &", "3abc"}) {
            checkLexer(lexer, input, input);
        }
    }

    private void checkLexer(Script script, String name, String source) {
        LemonVm vm = new LemonVm(script);
        vm.setTextReader(path -> {
            assertEquals("Lexer.lemon", path);
            return source;
        });
        String actual = vm.run();
        Lexer reference = new Lexer("Lexer", source);
        String error = null;
        try {
            reference.lexicalAnalysis();
        } catch (site.ilemon.exception.LexException ex) {
            error = ex.getMessage();
        }
        StringBuilder expected = new StringBuilder();
        for (site.ilemon.lexer.Token token : reference.getTokens()) {
            expected.append(token.getSourceSpan()).append(' ').append(token.getKind().name()).append(' ')
                    .append(token.getLexeme().replace("\\", "\\\\").replace("\n", "\\n")
                            .replace("\r", "\\r").replace("\t", "\\t")).append('\n');
        }
        if (error == null) {
            assertEquals(name, expected.toString(), actual);
        } else {
            java.util.regex.Matcher location = java.util.regex.Pattern.compile("line (\\d+), column (\\d+)").matcher(error);
            assertTrue(error, location.find());
            expected.append("ERROR ").append(location.group(1)).append(':').append(location.group(2)).append(' ');
            assertTrue(name + " " + error + " got " + actual, actual.startsWith(expected.toString()));
        }
    }

    @Test
    public void reloadedReadIntConsumesOneSignedDecimalPerInstruction() throws Exception {
        Script compiled = compileToVmScript(new File("studio-native/InputSort.lemon"));
        String code = VmBytecodeWriter.write(compiled, "InputSort");
        assertTrue(code.contains("ReadInt"));
        Script script = VmBytecodeParser.parse(code);
        java.io.InputStream input = new java.io.ByteArrayInputStream("2 +008 -3".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("-3 8", new LemonVm(script, input).run().trim());
    }

    @Test
    public void everyExampleSurvivesAnLbcRoundTrip() throws Exception {
        TreeSet<String> examples = listRootExamples();
        assertTrue("应能找到示例程序", examples.size() > 0);

        for (String example : examples) {
            Script direct = compileToVmScript(example);
            String expected = normalize(new LemonVm(direct).run());

            Script reparsed = VmBytecodeParser.parse(
                    VmBytecodeWriter.write(compileToVmScript(example), example));
            String actual = normalize(new LemonVm(reparsed).run());

            assertEquals(".lbc 往返后输出不一致: " + example, expected, actual);
        }
    }

    @Test
    public void emittedTextIsStableAcrossTwoEmissions() throws Exception {
        String first = VmBytecodeWriter.write(compileToVmScript("Fib"), "Fib");
        String second = VmBytecodeWriter.write(compileToVmScript("Fib"), "Fib");

        assertEquals("同一程序两次发射应逐字节相同", first, second);
    }

    @Test
    public void emittedTextDistinguishesStackSlotsFromImmediates() throws Exception {
        // .lbc 用拼写区分二者：裸整数是栈槽位，'#' 前缀是立即数。
        // 写错方向会把 "存入字面量 15" 变成 "从槽位 15 拷贝"，且往返后仍能解析成功，
        // 所以这条断言直接盯住拼写。
        String lbc = VmBytecodeWriter.write(compileToVmScript("HelloWorld"), "HelloWorld");

        assertTrue(lbc, lbc.contains("#15"));
        assertTrue("函数引用应带 _ 前缀: " + lbc, lbc.contains("_add"));
        assertTrue("返回值寄存器应写作 _RetVal: " + lbc, lbc.contains("_RetVal"));
        assertTrue("应有 .func/.end 包裹: " + lbc, lbc.contains(".func main") && lbc.contains(".end"));
    }

    @Test
    public void roundTripPreservesJumpTargetsInLoops() throws Exception {
        // 跳转目标在 Script 里是绝对 PC，在 .lbc 里是函数内标签。
        // 这一步是发射器唯一需要“反解析”的地方，所以单独用带循环的程序盯一下。
        Script direct = compileToVmScript("NestedLoops");
        String lbc = VmBytecodeWriter.write(compileToVmScript("NestedLoops"), "NestedLoops");

        assertTrue("应生成函数内标签: " + lbc, lbc.matches("(?s).*\\bL\\d+:.*"));
        assertEquals(normalize(new LemonVm(direct).run()),
                normalize(new LemonVm(VmBytecodeParser.parse(lbc)).run()));
    }

    private TreeSet<String> listRootExamples() {
        File[] files = new File("examples").listFiles((dir, name) -> name.endsWith(".lemon"));
        TreeSet<String> examples = new TreeSet<String>();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                examples.add(name.substring(0, name.lastIndexOf('.')));
            }
        }
        return examples;
    }

    private Script compileToVmScript(String name) throws Exception {
        return compileToVmScript(new File("examples/" + name + ".lemon"));
    }

    private Script compileToVmScript(File source) throws Exception {
        Lexer lexer = new Lexer(source);
        Parser parser = new Parser(lexer);
        Ast.Program.Base program = parser.parse();

        SemanticVisitor semantic = new SemanticVisitor();
        semantic.visit(program);

        TypedAst.Program typedProgram = new AstOptimizer().optimize(semantic.getTypedProgram());
        IrProgram irProgram = new AstToIrTranslator().translate(typedProgram);
        return new IrToVmTranslator(irProgram).translate();
    }

    private String normalize(String value) {
        return value.replace("\r\n", "\n").replace("\r", "\n");
    }
}
