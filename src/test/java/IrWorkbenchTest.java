import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.file.*;
import java.util.regex.Pattern;
import site.ilemon.studio.StudioEngine;

public class IrWorkbenchTest {
    private String ir(String code) {
        String json=StudioEngine.analyzeAndTraceJson(code,false,250);
        assertTrue(json.contains("\"success\":true"));
        return json.substring(json.indexOf("\"irFunctions\""),json.indexOf("\"alternateIr\""));
    }

    @Test public void branchMergeAndFold() throws Exception {
        String code=new String(Files.readAllBytes(Paths.get("studio-native/Flow.lemon")),"UTF-8");
        for(boolean opt:new boolean[]{false,true}){
            String json=StudioEngine.analyzeAndTraceJson(code,opt,500);
            String current=json.substring(json.indexOf("\"irFunctions\""),json.indexOf("\"alternateIr\""));
            String alt=json.substring(json.indexOf("\"alternateIr\""),json.indexOf("\"jvmMethods\""));
            assertTrue(json.contains("\"output\":\"43 113\""));
            assertTrue(current.contains("\"definitions\":[-1]"));
            assertTrue(Pattern.compile("\"definitions\":\\[\\d+,\\d+\\]").matcher(current).find());
            assertTrue((opt?current:alt).contains("MOV_INT 20"));
            assertTrue((opt?alt:current).contains("ADD_INT 2, 3"));
        }
    }

    @Test public void overwriteKillsOldDefinition(){
        String data=ir("class Replace {void main(){int x=3;x=7;printf(\"%d\",x);}}");
        assertTrue(data,data.contains("\"definitions\":[2]"));
        assertFalse(data.contains("\"definitions\":[0,2]"));
    }

    @Test public void loopBackEdge(){
        String data=ir("class Cycle {void main(){int i=0;while(i<3){i++;}printf(\"%d\",i);}}");
        assertTrue(data,Pattern.compile("\"definitions\":\\[0,\\d+\\]").matcher(data).find());
    }

    @Test public void comparisonDoesNotRunTwice(){
        int[] reads={0};
        String json=StudioEngine.analyzeAndTraceJson("class Once {void main(){printf(\"%d\",readInt());}}",
                true,100,"",(line,ordinal)->{reads[0]++;return "42";},null,true);
        assertEquals(1,reads[0]);
        assertTrue(json.contains("\"output\":\"42\""));
    }
}
