package com.electrosat.launcher;

import java.nio.charset.StandardCharsets;

/** Draws a text of up to 213 bytes as a QR code (versions 1 to 10, medium error correction). */
final class QrCode {
    static final int MAX_BYTES = 213;
    // For each version: all codewords, blocks, and error correction codewords in each block.
    private static final int[] TOTAL = {0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346};
    private static final int[] BLOCKS = {0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5};
    private static final int[] CHECK = {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[][] ALIGN = {{}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34}, {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}};

    private final int version;
    private final int size;
    private final boolean[][] dark;   // [row][column]
    private final boolean[][] fixed;

    /** True is a dark square. Null when the text is too long. */
    static boolean[][] of(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        for (int version = 1; version <= 10; version++) {
            int room = TOTAL[version] - BLOCKS[version] * CHECK[version];
            if (data.length + (version < 10 ? 2 : 3) <= room) return new QrCode(version, codewords(data, version, room)).dark;
        }
        return null;
    }

    private QrCode(int version, byte[] codewords) {
        this.version = version;
        size = 17 + 4 * version;
        dark = new boolean[size][size];
        fixed = new boolean[size][size];
        patterns();
        place(codewords);
    }

    /* ---------- the data and its error correction ---------- */

    private static byte[] codewords(byte[] text, int version, int room) {
        byte[] data = new byte[room];
        int bit = put(data, 0, 4, 4); // bytes
        bit = put(data, bit, text.length, version < 10 ? 8 : 16);
        for (byte value : text) bit = put(data, bit, value & 255, 8);
        int used = (Math.min(bit + 4, room * 8) + 7) / 8;
        for (int i = used; i < room; i++) data[i] = (byte) ((i - used) % 2 == 0 ? 0xEC : 0x11);

        int blocks = BLOCKS[version];
        int check = CHECK[version];
        int small = room / blocks;
        int large = room % blocks; // this many blocks, the last ones, hold one more
        byte[][] parts = new byte[blocks][];
        byte[][] checks = new byte[blocks][];
        int[] divisor = divisor(check);
        for (int i = 0, from = 0; i < blocks; i++) {
            int length = small + (i >= blocks - large ? 1 : 0);
            parts[i] = java.util.Arrays.copyOfRange(data, from, from + length);
            checks[i] = remainder(parts[i], divisor);
            from += length;
        }
        byte[] out = new byte[TOTAL[version]];
        int next = 0;
        for (int i = 0; i <= small; i++) for (byte[] part : parts) if (i < part.length) out[next++] = part[i];
        for (int i = 0; i < check; i++) for (byte[] part : checks) out[next++] = part[i];
        return out;
    }

    private static int put(byte[] into, int at, int value, int bits) {
        for (int i = bits - 1; i >= 0; i--, at++) if ((value >> i & 1) != 0) into[at >> 3] |= (byte) (128 >> (at & 7));
        return at;
    }

    private static int multiply(int a, int b) {
        int product = 0;
        for (int i = 7; i >= 0; i--) {
            product = product << 1 ^ (product >> 7) * 0x11D;
            product ^= (b >> i & 1) * a;
        }
        return product;
    }

    private static int[] divisor(int degree) {
        int[] result = new int[degree];
        result[degree - 1] = 1;
        for (int i = 0, root = 1; i < degree; i++, root = multiply(root, 2)) {
            for (int j = 0; j < degree; j++) result[j] = multiply(result[j], root) ^ (j + 1 < degree ? result[j + 1] : 0);
        }
        return result;
    }

    private static byte[] remainder(byte[] data, int[] divisor) {
        byte[] result = new byte[divisor.length];
        for (byte value : data) {
            int factor = (value ^ result[0]) & 255;
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < result.length; i++) result[i] ^= (byte) multiply(divisor[i], factor);
        }
        return result;
    }

    /* ---------- the squares ---------- */

    private void set(int row, int column, boolean value) {
        dark[row][column] = value;
        fixed[row][column] = true;
    }

    private void patterns() {
        for (int i = 0; i < size; i++) {
            set(6, i, i % 2 == 0);
            set(i, 6, i % 2 == 0);
        }
        corner(3, 3);
        corner(3, size - 4);
        corner(size - 4, 3);
        int[] at = ALIGN[version];
        for (int row : at) for (int column : at) {
            boolean taken = row == 6 && column == 6 || row == 6 && column == size - 7 || row == size - 7 && column == 6;
            if (taken) continue;
            for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) set(row + y, column + x, Math.max(Math.abs(x), Math.abs(y)) != 1);
        }
        // Medium error correction and mask 0, which are both zeros, so only the fixed mask of the format is left.
        int format = 0x5412;
        for (int i = 0; i < 15; i++) {
            boolean value = (format >> i & 1) != 0;
            if (i < 6) set(i, 8, value); else if (i < 8) set(i + 1, 8, value); else if (i == 8) set(8, 7, value); else set(8, 14 - i, value);
            if (i < 8) set(8, size - 1 - i, value); else set(size - 15 + i, 8, value);
        }
        set(size - 8, 8, true);
        if (version >= 7) {
            int rest = version;
            for (int i = 0; i < 12; i++) rest = rest << 1 ^ (rest >> 11) * 0x1F25;
            int bits = version << 12 | rest;
            for (int i = 0; i < 18; i++) {
                boolean value = (bits >> i & 1) != 0;
                set(size - 11 + i % 3, i / 3, value);
                set(i / 3, size - 11 + i % 3, value);
            }
        }
    }

    private void corner(int row, int column) {
        for (int y = -4; y <= 4; y++) for (int x = -4; x <= 4; x++) {
            int distance = Math.max(Math.abs(x), Math.abs(y));
            if (row + y >= 0 && row + y < size && column + x >= 0 && column + x < size) set(row + y, column + x, distance != 2 && distance != 4);
        }
    }

    private void place(byte[] data) {
        int bit = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            boolean up = (right + 1 & 2) == 0;
            for (int step = 0; step < size; step++) for (int side = 0; side < 2; side++) {
                int row = up ? size - 1 - step : step;
                int column = right - side;
                if (fixed[row][column]) continue;
                boolean value = bit < data.length * 8 && (data[bit >> 3] >> 7 - (bit & 7) & 1) != 0;
                bit++;
                dark[row][column] = value ^ (row + column) % 2 == 0;
            }
        }
    }
}
