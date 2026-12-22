import org.junit.Assert;
import org.junit.Test;
import site.ilemon.studio.StudioEngine;
import site.ilemon.studio.StudioServer;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class StudioEngineTest {

    @Test
    public void nextTokenProvidesDecodedValuesWithoutPrinting() throws Exception {
        String lexer = new String(java.nio.file.Files.readAllBytes(
                java.nio.file.Paths.get("studio-native/Lexer.lemon")), StandardCharsets.UTF_8);
        String program = lexer.substring(0, lexer.indexOf("    void main()")) +
                "void main(){ Cursor c; Token t; init(c); String input=\"  '\\\\n' 12\";"
                + "nextToken(input,c,t); if(t.kind!=TokenKind.CharLiteral || t.word!=\"\\n\" || t.column!=3) return;"
                + "nextToken(input,c,t); if(t.kind!=TokenKind.Num || t.word!=\"12\" || t.column!=8) return;"
                + "nextToken(input,c,t); if(t.kind==TokenKind.EOF) printf(\"ok\"); }}";
        String trace = StudioEngine.analyzeAndTraceJson(program, true, 10, "", null, null, true);
        Assert.assertTrue(trace.contains("\"output\":\"ok\""));
    }

    @Test
    public void enumNamesMustMatchEvenWithEqualOrdinals() {
        for (String body : new String[]{"A a=B.X;", "A a=0;", "int x=A.X;", "A a=A.Z;",
                "if(A.X==B.X){}", "if(A.X<A.Y){}", "int x=A.X+1;", "A a[2];a[1]=B.X;",
                "B b[1];take(b);", "A a=A.X; a++;", "A a; if(a==A.X){}"}) {
            String trace = StudioEngine.diagnosticsJson("class Demo {enum A{X,Y} enum B{X} void take(A a[]){} void main(){"
                    + body + "}}");
            Assert.assertTrue(body, trace.contains("\"success\":false"));
        }
        for (String decl : new String[]{"enum A{}", "enum A{X,X}", "enum A{X} enum A{Y}",
                "enum A{X} struct A{int x;}", "struct A{int x;} enum A{X}", "enum A{X=3}"}) {
            Assert.assertTrue(decl, StudioEngine.diagnosticsJson("class Demo {" + decl + "void main(){}}")
                    .contains("\"success\":false"));
        }
    }

    @Test
    public void longSourcePreviewPreservesOutput() {
        String source = "class Demo {void main(){String s=std.file.readText(\"Demo.lemon\"); printf(\"%d\",s.length);}}//"
                + new String(new char[500]).replace('\0','x');
        String trace = StudioEngine.analyzeAndTraceJson(source, true, 100);
        Assert.assertTrue(trace.contains("(length=" + source.length() + ")"));
        Assert.assertTrue(trace.contains("\"output\":\"" + source.length() + "\""));
    }

    @Test
    public void studioOnlyReadsItsOwnSourceBuffer() {
        String source = "class Demo { void main(){ String text=std.file.readText(\"Demo.lemon\");"
                + "printf(\"%s\",std.str.substring(text,6,10)); } }";
        for (boolean optimize : new boolean[]{false, true}) {
            String trace = StudioEngine.analyzeAndTraceJson(source, optimize, 200, "");
            Assert.assertTrue(trace.contains("\"output\":\"Demo\""));
            String denied = StudioEngine.analyzeAndTraceJson(
                    source.replace("Demo.lemon", "../pom.xml"), optimize, 200, "");
            Assert.assertTrue(denied.contains("Studio only exposes Demo.lemon"));
        }
    }

    @Test
    public void readIntPreservesOrderAndShortCircuiting() {
        String source = "class Input { void main(){ int x = readInt()-readInt();"
                + "x=x+0*readInt(); if(false && readInt()>0){printf(\"bad\");}"
                + "printf(\"%d %d\",x,readInt()); } }";
        for (boolean optimize : new boolean[]{false,true}) {
            String trace = StudioEngine.analyzeAndTraceJson(source, optimize, 200, "7 4 99 8");
            Assert.assertTrue(trace.contains("\"output\":\"3 8\""));
            Assert.assertTrue(trace.contains("第 4 次读取 → 8"));
            String error = StudioEngine.analyzeAndTraceJson(source, optimize, 200, "7");
            Assert.assertTrue(error.contains("输入已结束"));
        }
    }

    @Test
    public void testAnalyzeAndTraceProducesAstFoldDiffAndVmStackHeapSnapshots() {
        String source =
                "class Demo {\n"
                + "    int fib(int n) {\n"
                + "        int result;\n"
                + "        if (n < 3) {\n"
                + "            result = 1;\n"
                + "        } else {\n"
                + "            result = fib(n - 1) + fib(n - 2);\n"
                + "        }\n"
                + "        return result;\n"
                + "    }\n"
                + "    void main() {\n"
                + "        int a;\n"
                + "        int arr[3];\n"
                + "        a = (2 + 3) * 4;\n"
                + "        arr[0] = fib(4);\n"
                + "        printf(\"a=%d,f=%d\\n\", a, arr[0]);\n"
                + "    }\n"
                + "}\n";

        String json = StudioEngine.analyzeAndTraceJson(source, true, 500);
        Assert.assertTrue(json.contains("\"success\":true"));
        Assert.assertTrue(json.contains("\"irVerified\":true"));
        Assert.assertTrue(json.contains("\"folded\":true"));
        Assert.assertTrue(json.contains("\"foldedFrom\":{"));
        Assert.assertTrue(json.contains("param n (v0)"));
        Assert.assertTrue(json.contains("local result (v1)"));
        Assert.assertTrue(json.contains("@Heap#0"));
        Assert.assertTrue(json.contains("\"output\":\"a=20,f=3\\n\""));
        Assert.assertTrue(json.contains(".limit stack"));
        Assert.assertTrue(json.contains(".func main"));
    }

    @Test
    public void testAnalyzeAndTraceCapturesDiagnosticsOnInvalidCode() {
        String badSource =
                "class Bad {\n"
                + "    void main() {\n"
                + "        int x;\n"
                + "        if (1 < 2 < 3) {\n"
                + "            printf(\"%d\", y);\n"
                + "        }\n"
                + "    }\n"
                + "}\n";

        String json = StudioEngine.analyzeAndTraceJson(badSource, true, 200);
        Assert.assertTrue(json.contains("\"success\":false"));
        Assert.assertTrue(json.contains("\"stage\":\"PARSER\""));
        Assert.assertTrue(json.contains("关系运算符不可连用"));
    }

    @Test
    public void testStudioServerHttpEndpoints() throws Exception {
        StudioServer server = new StudioServer(0);
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getPort();

            // 1. GET /
            HttpURLConnection indexConn = (HttpURLConnection) new URL(baseUrl + "/").openConnection();
            Assert.assertEquals(200, indexConn.getResponseCode());
            String html = readUtf8(indexConn.getInputStream());
            Assert.assertTrue(html.contains("LemonC Teaching Studio"));

            // 2. GET /api/examples
            HttpURLConnection exConn = (HttpURLConnection) new URL(baseUrl + "/api/examples").openConnection();
            Assert.assertEquals(200, exConn.getResponseCode());
            String exJson = readUtf8(exConn.getInputStream());
            Assert.assertTrue(exJson.contains("StudioShowcase.lemon"));

            // 3. POST /api/compile
            HttpURLConnection compConn = (HttpURLConnection) new URL(baseUrl + "/api/compile").openConnection();
            compConn.setRequestMethod("POST");
            compConn.setDoOutput(true);
            compConn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            String payload = "{\"source\":\"class Mini { void main() { printf(\\\"ok=%d\\\", 2 + 3); } }\",\"optimize\":true,\"maxSteps\":100}";
            try (OutputStream os = compConn.getOutputStream()) {
                os.write(payload.getBytes(StandardCharsets.UTF_8));
            }
            Assert.assertEquals(200, compConn.getResponseCode());
            String compJson = readUtf8(compConn.getInputStream());
            Assert.assertTrue(compJson.contains("\"success\":true"));
            Assert.assertTrue(compJson.contains("\"output\":\"ok=5\""));
        } finally {
            server.stop();
        }
    }

    private static String readUtf8(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[2048];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
