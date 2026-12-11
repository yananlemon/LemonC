package site.ilemon.runtime;

import java.io.InputStream;
import java.util.Scanner;
import java.nio.charset.StandardCharsets;

/** A single execution's whitespace-delimited decimal input. */
public final class LemonInput {
    public interface Prompt { String read(int line, int ordinal); }
    private final Prompt prompt;
    private final Scanner tokens;
    private int reads;
    private int lastValue;

    public LemonInput(InputStream input) {
        this(input, null);
    }

    public LemonInput(InputStream input, Prompt prompt) {
        this.prompt = prompt;
        tokens = new Scanner(input, StandardCharsets.UTF_8.name());
        tokens.useDelimiter("[ \\t\\r\\n\\f]+");
    }

    public int readInt(int line, int column) {
        reads++;
        String where = "行 " + line + ", 列 " + column + " · 第 " + reads + " 次 readInt(): ";
        String token = tokens.hasNext() ? tokens.next() : (prompt == null ? null : prompt.read(line, reads));
        if (token == null) throw new IllegalArgumentException(where + "输入已结束");
        if (!token.matches("[+-]?[0-9]+"))
            throw new IllegalArgumentException(where + "无效的十进制整数 " + token);
        try {
            lastValue = Integer.parseInt(token);
            return lastValue;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(where + "整数超出 32 位范围 " + token);
        }
    }

    public String lastRead() { return "第 " + reads + " 次读取 → " + lastValue; }
}
