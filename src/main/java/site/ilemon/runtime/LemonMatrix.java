package site.ilemon.runtime;

/** Checked row-major layout shared by both backends. */
public final class LemonMatrix {
    private LemonMatrix() {}

    public static int checkedIndex(int index, int length) {
        if (index < 0 || index >= length)
            throw new IllegalArgumentException("数组索引越界: index=" + index + ", length=" + length);
        return index;
    }

    public static int size(int rows, int cols) {
        if (rows < 0 || cols < 0 || (long)rows * cols > Integer.MAX_VALUE)
            throw new IllegalArgumentException("二维数组尺寸无效: " + rows + " x " + cols);
        return rows * cols;
    }

    public static int index(int row, int col, int rows, int cols) {
        if (row < 0 || row >= rows || col < 0 || col >= cols)
            throw new IllegalArgumentException("二维数组下标越界: [" + row + "][" + col + "]，尺寸 " + rows + " x " + cols);
        return row * cols + col;
    }
}
