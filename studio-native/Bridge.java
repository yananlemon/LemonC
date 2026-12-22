import java.nio.file.*;
import site.ilemon.studio.StudioEngine;

public final class Bridge {
    public static void main(String[] args) throws Exception {
        if ("check".equals(args[0])) {
            String text = new String(System.in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            System.out.write(StudioEngine.diagnosticsJson(text).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return;
        }
        String source = Files.readString(Path.of("source.lemon"));
        String input = Files.readString(Path.of("stdin.txt"));
        java.io.BufferedReader responses = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder pendingOutput = new StringBuilder();
        site.ilemon.runtime.LemonInput.Prompt prompt = args.length > 1 && args[1].equals("interactive") ? new StudioEngine.DebugPrompt() {
            final java.util.Set<Integer> breaks = new java.util.HashSet<>();
            final Path pause = Path.of("pause.request");
            String mode = args.length > 2 ? args[2] : "continue";
            int previousLine = -1, previousPc = -1, previousFp = -1;
            int originLine, originFp, originPc;
            boolean first = true;
            { setBreaks(args.length > 3 ? args[3] : ""); }

            void setBreaks(String csv) {
                breaks.clear();
                for (String s : csv.split(",")) if (!s.isEmpty()) breaks.add(Integer.parseInt(s));
            }

            public boolean shouldStop(int step, int pc, int line, int fp) {
                boolean boundary = line > 0 && (line != previousLine || fp != previousFp || pc <= previousPc);

                // Returning into the same call expression is not a new line hit.
                boolean returning = fp < previousFp;
                previousLine = line; previousFp = fp; previousPc = pc;
                boolean stop = boundary && !returning && breaks.contains(line);
                if ((step & 4095) == 0 && Files.exists(pause)) stop = true;
                switch (mode) {
                    case "instruction": stop = true; break;
                    case "into": stop |= boundary; break;
                    case "over": stop |= line > 0 && (fp < originFp || fp == originFp && (line != originLine || pc <= originPc)); break;
                    case "out": stop |= line > 0 && fp < originFp; break;
                }
                if (stop) { originLine = line; originFp = fp; originPc = pc; }
                return stop;
            }

            public void suspended(String frame, String instructions) {
                try {
                    Files.deleteIfExists(pause);
                    if (first) Files.writeString(Path.of("instructions.json"), instructions);
                    first = false;
                    Files.writeString(Path.of("paused.json"), frame);
                    System.out.println("PAUSED");
                    System.out.flush();
                    String command = responses.readLine();
                    if (command == null) throw new java.io.EOFException("Debugger disconnected");
                    String[] fields = command.split(" ", 2);
                    mode = fields[0];
                    setBreaks(fields.length == 2 ? fields[1] : "");
                } catch (java.io.IOException ex) { throw new java.io.UncheckedIOException(ex); }
            }

            public String read(int line, int ordinal) { return read(line, ordinal, "readInt"); }
            public String read(int line, int ordinal, String kind) {
                if (pendingOutput.length() > 0) {
                    String encoded = java.util.Base64.getEncoder().encodeToString(
                            pendingOutput.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    System.out.println("OUTPUT " + encoded);
                    pendingOutput.setLength(0);
                }
                System.out.println(kind + " " + line + " " + ordinal);
                System.out.flush();
                try { return responses.readLine(); }
                catch (java.io.IOException ex) { return null; }
            }
        } : null;
        String result = StudioEngine.analyzeAndTraceJson(source, Boolean.parseBoolean(args[0]), 2000, input, prompt,
                prompt == null ? null : pendingOutput::append, true);
        Files.writeString(Path.of("trace.json"), result);
    }
}
