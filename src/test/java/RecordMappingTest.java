import org.junit.Test;
import static org.junit.Assert.*;
import site.ilemon.studio.StudioEngine;
import java.nio.file.Files;
import java.nio.file.Paths;

public class RecordMappingTest {
    @Test public void rejectsBadFieldsAndSignatures() {
        for (String body : new String[]{"A a;a.y=1;","A a;a.x=true;","B b;take(b);","A a[2];take(a);",
                "A a; a[0].x=1;", "A a;A a;","A a[true];","A a[2];a.x=1;", "A a;int n=a;"}) {
            String json=StudioEngine.diagnosticsJson("class Bad {struct A{int x;}struct B{int x;}void take(A a){}void main(){"+body+"}}");
            assertTrue(body,json.contains("\"success\":false"));
        }
        assertTrue(StudioEngine.diagnosticsJson("class Bad {struct A{int x;int x;}void main(){}}").contains("重复字段"));
    }

    @Test public void indexedArgumentChecksBoundsBeforeBody() {
        String json=StudioEngine.analyzeAndTraceJson("class Bad {struct A{int x;}void take(A a){printf(\"bad\");}void main(){A a[2];take(a[2]);}}",true,100);
        assertTrue(json.contains("\"stage\":\"RUNTIME\""));
        assertTrue(json.contains("\"output\":\"\""));
    }

    @Test public void countsContinueBeyondTraceWindow() {
        String json=StudioEngine.analyzeAndTraceJson("class Count {void main(){int i;for(i=0;i<1200;i++){printf(\"\");}}}",
                false,10,"",null,null,true);
        int start=json.indexOf("\"flowCounts\":[");
        assertTrue(start>=0);
        String counts=json.substring(start,json.indexOf("]",start));
        assertTrue(counts,counts.contains("\"count\":1200}") && counts.contains("\"count\":1201}"));
        assertTrue(json.contains("\"traceTruncated\":true"));
    }

    @Test public void bothAssemblyMapsAndPatchesHaveOrigins() throws Exception {
        String code = new String(Files.readAllBytes(Paths.get("studio-native/Students.lemon")), "UTF-8");
        for(boolean opt:new boolean[]{false,true}){
            String json=StudioEngine.analyzeAndTraceJson(code,opt,500);
            assertTrue(json.contains("\"output\":\"Lemon 18 172.5\""));
            for (String key:new String[]{"jvmLines","lbcLines","backpatchTrace"}) {
                int start=json.indexOf("\""+key+"\":[");
                assertTrue(key,start>=0);
                String entries=json.substring(start,json.indexOf("}]",start));
                assertTrue(key,entries.contains("\"startLine\":15,"));
                if(!key.equals("backpatchTrace"))assertTrue(entries.contains("\"startLine\":25,"));
            }
        }
    }
}
