import java.nio.file.*;
import site.ilemon.studio.StudioEngine;

public final class Bridge {
    public static void main(String[] args) throws Exception {
        String source = Files.readString(Path.of("source.lemon"));
        String input = Files.readString(Path.of("stdin.txt"));
        java.io.BufferedReader responses = new java.io.BufferedReader(new java.io.InputStreamReader(System.in));
        StringBuilder pendingOutput = new StringBuilder();
        site.ilemon.runtime.LemonInput.Prompt prompt = args.length > 1 && args[1].equals("interactive") ? (line, ordinal) -> {
            if (pendingOutput.length() > 0) {
                String encoded = java.util.Base64.getEncoder().encodeToString(
                        pendingOutput.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                System.out.println("OUTPUT " + encoded);
                pendingOutput.setLength(0);
            }
            System.out.println("READ_INT " + line + " " + ordinal);
            System.out.flush();
            try { return responses.readLine(); }
            catch (java.io.IOException ex) { return null; }
        } : null;
        String result = StudioEngine.analyzeAndTraceJson(source, Boolean.parseBoolean(args[0]), 2000, input, prompt,
                prompt == null ? null : pendingOutput::append, true);
        Files.writeString(Path.of("trace.json"), result);
    }
}
