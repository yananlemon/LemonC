package site.ilemon.runtime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class LemonFiles {
    private LemonFiles() {}

    public static String readText(String path) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(
                    java.nio.ByteBuffer.wrap(Files.readAllBytes(Paths.get(path)))).toString();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Cannot read UTF-8 file " + path + ": " + ex.getMessage(), ex);
        }
    }
}
