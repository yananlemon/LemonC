import org.junit.Test;
import static org.junit.Assert.*;
import site.ilemon.studio.StudioEngine;

public class VisualStateTest {
    @Test public void readAndWriteBeyondPreview() {
        String trace = StudioEngine.analyzeAndTraceJson(
                "class Large {void main(){int a[12][10];a[11][5]=42;printf(\"%d\",a[11][5]);}}",true,150);
        assertTrue(trace.contains("\"access\":115,\"write\":true,\"accessValue\":\"42\""));
        assertTrue(trace.contains("\"access\":115,\"write\":false,\"accessValue\":\"42\""));
        assertTrue(trace.contains("a$rows") && trace.contains("a$cols"));
    }

    @Test public void independentLiveState() {
        final String[] frame = {""};
        StudioEngine.DebugPrompt prompt = new StudioEngine.DebugPrompt(){
            public boolean shouldStop(int step,int pc,int line,int fp){return line==3;}
            public String read(int line,int ordinal){throw new AssertionError();}
            public void suspended(String data,String code){frame[0]=data;}
        };
        StudioEngine.analyzeAndTraceJson("class Stop {void main(){int a[66];\na[65]=31;\nprintf(\"%d\",a[65]);}}",
                true,3,"",prompt,null,true);
        assertTrue(frame[0].contains("\"tail\":[\"0\",\"31\"]"));
    }

    @Test public void repeatedCallsHaveDistinctIdentities() {
        String trace = StudioEngine.analyzeAndTraceJson("class Repeat {int f(int x){return x;} void main(){int n=f(1)+f(2);}}",false,200);
        java.util.regex.Matcher calls=java.util.regex.Pattern.compile("\"funcName\":\"f\",\"callStep\":(\\d+)").matcher(trace);
        java.util.Set<String> ids=new java.util.HashSet<>();
        while(calls.find())ids.add(calls.group(1));
        assertEquals(2,ids.size());
    }
}
