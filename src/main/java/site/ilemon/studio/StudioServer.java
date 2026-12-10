package site.ilemon.studio;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Embedded HTTP &amp; Desktop App Host for LemonC Teaching Studio v2.0.
 */
public final class StudioServer {

    public static final int DEFAULT_PORT = 8088;

    private static final String SHOWCASE_PROGRAM =
            "class StudioShowcase {\n"
            + "    int fib(int n) {\n"
            + "        int result;\n"
            + "        if (n < 3) {\n"
            + "            result = 1;\n"
            + "        } else {\n"
            + "            result = fib(n - 1) + fib(n - 2);\n"
            + "        }\n"
            + "        return result;\n"
            + "    }\n\n"
            + "    void main() {\n"
            + "        int folded;\n"
            + "        int i;\n"
            + "        int sum;\n"
            + "        double promoted;\n"
            + "        int arr[4];\n\n"
            + "        folded = (2 + 3) * 4 + 0;\n"
            + "        promoted = 0.0d + 0.1;\n"
            + "        sum = 0;\n\n"
            + "        for (i = 0; i < 4; i = i + 1) {\n"
            + "            arr[i] = fib(i + 1);\n"
            + "            sum = sum + arr[i];\n"
            + "        }\n\n"
            + "        if (sum > 5 && true) {\n"
            + "            printf(\"folded=%d,sum=%d,p=%f\\n\", folded, sum, promoted);\n"
            + "        }\n"
            + "    }\n"
            + "}\n";

    private final HttpServer server;
    private final String host;
    private final int port;
    private final File examplesDir;

    public StudioServer(int port) throws IOException {
        this("127.0.0.1", port, new File("examples"));
    }

    public StudioServer(int port, File examplesDir) throws IOException {
        this("127.0.0.1", port, examplesDir);
    }

    public StudioServer(String host, int port, File examplesDir) throws IOException {
        this.host = (host == null || host.trim().isEmpty()) ? "0.0.0.0" : host.trim();
        this.examplesDir = examplesDir;
        InetSocketAddress addr = "0.0.0.0".equals(this.host)
                ? new InetSocketAddress(port)
                : new InetSocketAddress(this.host, port);
        this.server = HttpServer.create(addr, 0);
        this.port = this.server.getAddress().getPort();
        registerRoutes();
    }

    public int getPort() {
        return port;
    }

    public String getUrl() {
        String displayHost = "0.0.0.0".equals(host) ? "127.0.0.1" : host;
        return "http://" + displayHost + ":" + port + "/";
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    private void registerRoutes() {
        server.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String path = exchange.getRequestURI().getPath();
                if ("/".equals(path) || "/index.html".equals(path)) {
                    byte[] html = loadStudioHtml();
                    sendBytes(exchange, 200, "text/html; charset=utf-8", html);
                    return;
                }
                sendText(exchange, 404, "text/plain; charset=utf-8", "Not found: " + path);
            }
        });

        server.createContext("/api/examples", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String json = buildExamplesJson();
                sendText(exchange, 200, "application/json; charset=utf-8", json);
            }
        });

        server.createContext("/api/compile", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendText(exchange, 405, "application/json; charset=utf-8", "{\"error\":\"POST required\"}");
                    return;
                }
                String body = readStreamUtf8(exchange.getRequestBody());
                String source = extractJsonString(body, "source");
                if (source == null) {
                    source = SHOWCASE_PROGRAM;
                }
                boolean optimize = extractJsonBoolean(body, "optimize", true);
                int maxSteps = extractJsonInt(body, "maxSteps", StudioEngine.DEFAULT_MAX_TRACE_STEPS);

                String responseJson = StudioEngine.analyzeAndTraceJson(source, optimize, maxSteps);
                sendText(exchange, 200, "application/json; charset=utf-8", responseJson);
            }
        });
    }

    private String buildExamplesJson() {
        Map<String, String> items = new LinkedHashMap<String, String>();
        items.put("StudioShowcase.lemon", SHOWCASE_PROGRAM);

        List<String> priority = Arrays.asList(
                "Fib.lemon",
                "OptimizationTest.lemon",
                "BackpatchDemo.lemon",
                "LanguageFeatureTest.lemon",
                "NestedLoops.lemon",
                "NaNCompareTest.lemon",
                "ArrayParamTest.lemon"
        );

        if (examplesDir != null && examplesDir.isDirectory()) {
            for (String name : priority) {
                File f = new File(examplesDir, name);
                if (f.isFile()) {
                    try {
                        items.put(name, readFileUtf8(f));
                    } catch (IOException ignored) {
                    }
                }
            }
            File[] files = examplesDir.listFiles();
            if (files != null) {
                Arrays.sort(files, new Comparator<File>() {
                    @Override
                    public int compare(File a, File b) {
                        return a.getName().compareToIgnoreCase(b.getName());
                    }
                });
                for (File f : files) {
                    if (f.isFile() && f.getName().endsWith(".lemon") && !items.containsKey(f.getName())) {
                        try {
                            items.put(f.getName(), readFileUtf8(f));
                        } catch (IOException ignored) {
                        }
                    }
                }
            }
        }

        JsonBuilder json = new JsonBuilder();
        json.beginObject();
        json.key("examples").beginArray();
        for (Map.Entry<String, String> entry : items.entrySet()) {
            json.beginObject();
            json.field("name", entry.getKey());
            json.field("source", entry.getValue());
            json.endObject();
        }
        json.endArray();
        json.endObject();
        return json.toString();
    }

    private byte[] loadStudioHtml() throws IOException {
        File devFile = new File("src/main/resources/studio/index.html");
        if (devFile.isFile()) {
            try (InputStream in = new FileInputStream(devFile)) {
                return readAllBytes(in);
            }
        }
        try (InputStream in = StudioServer.class.getResourceAsStream("/studio/index.html")) {
            if (in != null) {
                return readAllBytes(in);
            }
        }
        return "<html><body><h1>LemonC Studio resource not found</h1></body></html>"
                .getBytes(StandardCharsets.UTF_8);
    }

    public static void launchDesktopWindow(String url) {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) {
            List<String> candidates = Arrays.asList(
                    "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
                    "C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe",
                    "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe"
            );
            for (String exe : candidates) {
                if (new File(exe).isFile()) {
                    try {
                        new ProcessBuilder(exe, "--app=" + url, "--window-size=1600,960").start();
                        return;
                    } catch (IOException ignored) {
                    }
                }
            }
        }
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (Exception ignored) {
        }
    }

    private static void sendText(HttpExchange exchange, int status, String contentType, String text)
            throws IOException {
        sendBytes(exchange, status, contentType, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void sendBytes(HttpExchange exchange, int status, String contentType, byte[] data)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, data.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(data);
        }
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static String readStreamUtf8(InputStream in) throws IOException {
        return new String(readAllBytes(in), StandardCharsets.UTF_8);
    }

    private static String readFileUtf8(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            return readStreamUtf8(in);
        }
    }

    // Minimal JSON field extractors for POST /api/compile body
    static String extractJsonString(String json, String key) {
        if (json == null) return null;
        String needle = "\"" + key + "\"";
        int keyIdx = json.indexOf(needle);
        if (keyIdx < 0) return null;
        int colon = json.indexOf(':', keyIdx + needle.length());
        if (colon < 0) return null;
        int i = colon + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
        if (i >= json.length() || json.charAt(i) != '"') return null;
        i++;
        StringBuilder sb = new StringBuilder();
        while (i < json.length()) {
            char c = json.charAt(i++);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\' && i < json.length()) {
                char esc = json.charAt(i++);
                switch (esc) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        if (i + 4 <= json.length()) {
                            String hex = json.substring(i, i + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            i += 4;
                        }
                        break;
                    default: sb.append(esc); break;
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    static boolean extractJsonBoolean(String json, String key, boolean fallback) {
        if (json == null) return fallback;
        String needle = "\"" + key + "\"";
        int keyIdx = json.indexOf(needle);
        if (keyIdx < 0) return fallback;
        int colon = json.indexOf(':', keyIdx + needle.length());
        if (colon < 0) return fallback;
        String rest = json.substring(colon + 1).trim();
        if (rest.startsWith("true")) return true;
        if (rest.startsWith("false")) return false;
        return fallback;
    }

    static int extractJsonInt(String json, String key, int fallback) {
        if (json == null) return fallback;
        String needle = "\"" + key + "\"";
        int keyIdx = json.indexOf(needle);
        if (keyIdx < 0) return fallback;
        int colon = json.indexOf(':', keyIdx + needle.length());
        if (colon < 0) return fallback;
        int i = colon + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
        int start = i;
        while (i < json.length() && (Character.isDigit(json.charAt(i)) || json.charAt(i) == '-')) i++;
        if (start == i) return fallback;
        try {
            return Integer.parseInt(json.substring(start, i));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public static void main(String[] args) throws Exception {
        String host = "0.0.0.0";
        int port = DEFAULT_PORT;
        boolean openWindow = true;
        for (int i = 0; i < args.length; i++) {
            if ("--port".equals(args[i]) && i + 1 < args.length) {
                port = Integer.parseInt(args[++i]);
            } else if ("--host".equals(args[i]) && i + 1 < args.length) {
                host = args[++i];
            } else if ("--no-open".equals(args[i])) {
                openWindow = false;
            }
        }
        StudioServer studio = new StudioServer(host, port, new File("examples"));
        studio.start();
        System.out.println("LemonC Teaching Studio v2.0 running at " + studio.getUrl() + " (bound to " + host + ":" + studio.getPort() + ")");
        if (openWindow) {
            launchDesktopWindow(studio.getUrl());
        }
        Thread.currentThread().join();
    }
}
