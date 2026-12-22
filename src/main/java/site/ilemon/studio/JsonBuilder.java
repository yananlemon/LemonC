package site.ilemon.studio;

/**
 * Zero-dependency JSON builder for LemonC Teaching Studio API responses.
 */
public final class JsonBuilder {
    private final StringBuilder sb = new StringBuilder();
    private final boolean[] needsCommaStack = new boolean[64];
    private int depth = 0;

    int length() { return sb.length(); }
    String closedObjectPrefix(int end) { return sb.substring(0,end) + "}"; }

    public JsonBuilder beginObject() {
        beforeValue();
        sb.append('{');
        pushScope();
        return this;
    }

    public JsonBuilder endObject() {
        popScope();
        sb.append('}');
        return this;
    }

    public JsonBuilder beginArray() {
        beforeValue();
        sb.append('[');
        pushScope();
        return this;
    }

    public JsonBuilder endArray() {
        popScope();
        sb.append(']');
        return this;
    }

    public JsonBuilder key(String name) {
        if (depth > 0 && needsCommaStack[depth - 1]) {
            sb.append(',');
        }
        if (depth > 0) {
            needsCommaStack[depth - 1] = false;
        }
        appendEscapedString(sb, name);
        sb.append(':');
        return this;
    }

    public JsonBuilder value(String val) {
        beforeValue();
        if (val == null) {
            sb.append("null");
        } else {
            appendEscapedString(sb, val);
        }
        return this;
    }

    public JsonBuilder value(int val) {
        beforeValue();
        sb.append(val);
        return this;
    }

    public JsonBuilder value(long val) {
        beforeValue();
        sb.append(val);
        return this;
    }

    public JsonBuilder value(double val) {
        beforeValue();
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            appendEscapedString(sb, String.valueOf(val));
        } else {
            sb.append(val);
        }
        return this;
    }

    public JsonBuilder value(boolean val) {
        beforeValue();
        sb.append(val ? "true" : "false");
        return this;
    }

    public JsonBuilder nullValue() {
        beforeValue();
        sb.append("null");
        return this;
    }

    public JsonBuilder field(String name, String val) {
        return key(name).value(val);
    }

    public JsonBuilder field(String name, int val) {
        return key(name).value(val);
    }

    public JsonBuilder field(String name, long val) {
        return key(name).value(val);
    }

    public JsonBuilder field(String name, double val) {
        return key(name).value(val);
    }

    public JsonBuilder field(String name, boolean val) {
        return key(name).value(val);
    }

    private void pushScope() {
        if (depth < needsCommaStack.length) {
            needsCommaStack[depth] = false;
        }
        depth++;
    }

    private void popScope() {
        if (depth > 0) {
            depth--;
        }
        if (depth > 0) {
            needsCommaStack[depth - 1] = true;
        }
    }

    private void beforeValue() {
        if (depth > 0) {
            if (needsCommaStack[depth - 1]) {
                sb.append(',');
            }
            needsCommaStack[depth - 1] = true;
        }
    }

    public static void appendEscapedString(StringBuilder out, String s) {
        out.append('"');
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"':
                        out.append("\\\"");
                        break;
                    case '\\':
                        out.append("\\\\");
                        break;
                    case '\b':
                        out.append("\\b");
                        break;
                    case '\f':
                        out.append("\\f");
                        break;
                    case '\n':
                        out.append("\\n");
                        break;
                    case '\r':
                        out.append("\\r");
                        break;
                    case '\t':
                        out.append("\\t");
                        break;
                    default:
                        if (c < 0x20) {
                            out.append(String.format("\\u%04x", (int) c));
                        } else {
                            out.append(c);
                        }
                        break;
                }
            }
        }
        out.append('"');
    }

    @Override
    public String toString() {
        return sb.toString();
    }
}
