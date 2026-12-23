package site.ilemon.runtime;

import java.io.InputStream;
import java.util.Scanner;
import java.nio.charset.StandardCharsets;

/** A single execution's whitespace-delimited decimal input. */
public final class LemonInput {
    public interface Prompt { String read(int line, int ordinal);
        default String read(int line, int ordinal, String kind) { return read(line, ordinal); } }
    private final Prompt prompt;
    private final Scanner tokens;
    private int reads;
    private String lastValue;
    private boolean afterToken;

    public LemonInput(InputStream input) {
        this(input, null);
    }

    public LemonInput(InputStream input, Prompt prompt) {
        this.prompt = prompt;
        tokens = new Scanner(input, StandardCharsets.UTF_8.name());
        tokens.useDelimiter("[ \\t\\r\\n\\f]+");
    }

    private String next(String kind, int line, int column) {
        reads++;
        String value = null;
        if ("readLine".equals(kind)) {
            if (afterToken) tokens.skip("(?:[ \\t]*+(?:\\r\\n|\\n|\\r)|[ \\t]*+)");
            afterToken = false;
            if (tokens.hasNextLine()) value = tokens.nextLine();
        } else if (tokens.hasNext()) {
            value = tokens.next();
            afterToken = true;
        }
        if (value == null && prompt != null) value = prompt.read(line, reads, kind);
        if (value == null) throw invalid(kind, line, column, "输入已结束");
        lastValue = value;
        return value;
    }

    private IllegalArgumentException invalid(String kind, int line, int column, String message) {
        return new IllegalArgumentException("行 " + line + ", 列 " + column + " · 第 " + reads + " 次 " + kind + "(): " + message);
    }

    public int readInt(int line, int column) {
        String token = next("readInt", line, column);
        if (!token.matches("[+-]?[0-9]+")) throw invalid("readInt", line, column, "无效的十进制整数 " + token);
        try { return Integer.parseInt(token); }
        catch (NumberFormatException e) { throw invalid("readInt", line, column, "整数超出 32 位范围 " + token); }
    }

    public double readDouble(int line, int column) {
        String token = next("readDouble", line, column);
        if (token.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")) {
            double value = Double.parseDouble(token);
            if (Double.isFinite(value)) return value;
        }
        throw invalid("readDouble", line, column, "无效的有限小数 " + token);
    }

    public int readChar(int line, int column) {
        String token = next("readChar", line, column);
        if (token.length() != 1 || Character.isWhitespace(token.charAt(0)))
            throw invalid("readChar", line, column, "请输入单个非空白字符");
        return token.charAt(0);
    }

    public String readLine(int line, int column) { return next("readLine", line, column); }

    public String lastRead() { return "第 " + reads + " 次读取 → " + lastValue; }
}
