import java.nio.file.*;
import site.ilemon.studio.StudioEngine;

public final class Bridge {
    public static void main(String[] args) throws Exception {
        String source = Files.readString(Path.of("source.lemon"));
        String input = Files.readString(Path.of("stdin.txt"));
        String result = StudioEngine.analyzeAndTraceJson(source, Boolean.parseBoolean(args[0]), 2000, input);
        Files.writeString(Path.of("trace.json"), result);
    }
}
