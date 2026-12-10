package site.ilemon.runtime;

import java.io.InputStream;
import java.util.Scanner;
import java.nio.charset.StandardCharsets;

/** A single execution's whitespace-delimited decimal input. */
public final class LemonInput {
    private final Scanner tokens;
    private int reads;
    private int lastValue;

    public LemonInput(InputStream input) {
        tokens = new Scanner(input, StandardCharsets.UTF_8.name());
        tokens.useDelimiter("[ \\t\\r\\n\\f]+");
    }

    public int readInt(int line, int column) {
        reads++;
        String where = "行 " + line + ", 列 " + column + " · 第 " + reads + " 次 readInt(): ";
        if (!tokens.hasNext()) throw new IllegalArgumentException(where + "输入已结束");
        String token = tokens.next();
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
