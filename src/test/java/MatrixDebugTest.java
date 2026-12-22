import org.junit.Test;
import site.ilemon.studio.StudioEngine;
import static org.junit.Assert.*;

public class MatrixDebugTest {
    @Test public void rejectWrongRankAndTypes() {
        for (String body : new String[]{"int a[2][2];a[1]=5;", "int a[2];a[0][0]=5;",
                "int a[2][true];", "int a[2][2];a[1][false]=2;", "int a[2];take(a);",
                "int a[2][2];flat(a);", "int a[1][2][3];"}) {
            String json = StudioEngine.diagnosticsJson("class Check {void take(int x[][]){}void flat(int x[]){}void main(){"+body+"}}");
            assertTrue(body,json.contains("\"success\":false"));
        }
    }

    @Test public void independentBounds() {
        for (String body : new String[]{"int a[2][3];a[0][3]=2;", "int a[2][3];a[1][-1]=2;",
                "int a[2][3];int v=a[2][0];","int a[-1][-1];","int a[65536][65536];"}) {
            String json = StudioEngine.analyzeAndTraceJson("class Check {void main(){"+body+"}}",true,100);
            assertTrue(body+json,json.contains("\"stage\":\"RUNTIME\"") && json.contains("二维数组"));
        }
    }

    @Test public void stopsBeforeLateInput() {
        final boolean[] stopped = {false};
        StudioEngine.DebugPrompt debug = new StudioEngine.DebugPrompt(){
            public boolean shouldStop(int step,int pc,int line,int fp){return line==4 && !stopped[0];}
            public void suspended(String frame,String code){
                assertTrue(frame,frame.contains("\"running\":true") && frame.contains("\"stdout\":\"\""));
                assertTrue(code.contains("vmInstructions"));
                assertTrue(code.contains("jvmLines") && code.contains("typedAst") && code.contains("lbcLines"));
                assertFalse(code.contains("vmTrace"));
                stopped[0]=true;
            }
            public String read(int line,int ordinal){assertTrue(stopped[0]);return "37";}
        };
        String json = StudioEngine.analyzeAndTraceJson("class Late {\nvoid main(){int i;\nfor(i=0;i<1000;i++){}\nint n=readInt();\nprintf(\"%d\",n);}}",
                false,20,"",debug,null,true);
        assertTrue(stopped[0] && json.contains("\"output\":\"37\""));
    }

    @Test public void lateFaultPreservesFrame() {
        String json = StudioEngine.analyzeAndTraceJson("class Fail {\nvoid main(){int i;int a[2][2];\nfor(i=0;i<1000;i++){}\na[0][2]=5;}}",
                true,20,"",null,null,true);
        assertTrue(json.contains("\"traceTruncated\":true"));
        String frames=json.substring(json.indexOf("\"steps\":["),json.lastIndexOf("\"stepCount\""));
        assertTrue(frames.contains("二维数组下标越界") && frames.contains("\"startLine\":4"));
    }
}
