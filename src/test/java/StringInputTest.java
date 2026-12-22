import org.junit.Test;
import site.ilemon.runtime.LemonInput;
import site.ilemon.studio.StudioEngine;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class StringInputTest {
    private LemonInput input(String data) {
        return new LemonInput(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)));
    }

    @Test public void linesAndTokens() {
        LemonInput in = input("23\r\n  张 三\r\n\n-1.5E2 Z rest of line\n");
        assertEquals(23, in.readInt(1,1));
        assertEquals("  张 三", in.readLine(1,1));
        assertEquals("", in.readLine(1,1));
        assertEquals(-150, in.readDouble(1,1), 0);
        assertEquals('Z', in.readChar(1,1));
        assertEquals("rest of line", in.readLine(1,1));
        assertThrows(IllegalArgumentException.class, () -> in.readLine(1,1));
    }

    @Test public void invalidInput() {
        for (String s : new String[]{"NaN","1e400","1.2x","Infinity"})
            assertThrows(IllegalArgumentException.class, () -> input(s).readDouble(1,1));
        assertThrows(IllegalArgumentException.class, () -> input("abc").readChar(1,1));
    }

    @Test public void checkDoesNotExecute() {
        String json = StudioEngine.diagnosticsJson("class Check {void main(){String s=readLine();while(true){}}}");
        assertTrue(json, json.contains("\"success\":true"));
        assertFalse(json.contains("vmTrace"));
    }

    @Test public void typeErrors() {
        for (String body : new String[]{"String s; int n=s.length;", "String s; char c=s[0];",
                "String s=\"x\"; s[0]='b';", "String s=4;", "printf(\"%s\",1);",
                "String s=\"x\"; char c=s[true];", "String s=\"x\"+1;"}) {
            String json = StudioEngine.diagnosticsJson("class Check {void main(){"+body+"}}");
            assertTrue(json, json.contains("\"stage\":\"SEMANTIC\""));
        }
    }

    @Test public void boundsError() {
        String json = StudioEngine.analyzeAndTraceJson("class Check {void main(){String s=\"\";char c=s[0];}}",true,100);
        assertTrue(json, json.contains("字符串下标越界"));
    }
}
