package site.ilemon.runtime;

public final class LemonRecords {
    private LemonRecords() {}

    public static String[] strings(int count) {
        String[] fields = new String[count];
        java.util.Arrays.fill(fields, "");
        return fields;
    }
}
