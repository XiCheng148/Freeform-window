package app.freeformwindow.sidebar;

/**
 * Where each tiled window goes: one main window on the left and a column of slots on the right.
 * Windows never overlap, so nothing can hide behind anything else.
 */
final class SlotLayout {
    private SlotLayout() {}

    /** Width of the slot column: narrower in portrait, wider in landscape, never more than half. */
    static int sideWidth(int width, int height, int minSide) {
        int share = width * (height >= width ? 28 : 34) / 100;
        return Math.min(Math.max(minSide, share), Math.max(1, width / 2));
    }

    /**
     * Bounds of {@code slot} (0 is the main window) among {@code count} tiled windows, title bars
     * included. Every window gets its own share of {@code [left, top, right, bottom)} with
     * {@code gap} between neighbours.
     */
    static int[] window(int left, int top, int right, int bottom, int count, int slot, int gap, int minSide) {
        int width = Math.max(1, right - left);
        int height = Math.max(1, bottom - top);
        right = left + width;
        bottom = top + height;
        if (count <= 1) return new int[]{left, top, right, bottom};
        int side = sideWidth(width, height, minSide);
        int mainRight = Math.max(left + 1, right - side - gap);
        if (slot <= 0) return new int[]{left, top, mainRight, bottom};
        int slots = count - 1;
        int index = Math.min(slot - 1, slots - 1);
        int each = Math.max(1, (height - gap * (slots - 1)) / slots);
        int slotTop = top + index * (each + gap);
        int slotBottom = index == slots - 1 ? bottom : Math.min(bottom, slotTop + each);
        return new int[]{mainRight + gap, slotTop, right, slotBottom};
    }

    /**
     * Every window shaped like the phone itself: {@code ratio} is the screen's height / width.
     * The main window is exactly as tall as the {@code slots} stacked beside it. The grid is as
     * wide as {@code width} allows but no taller than {@code maxHeight}, centred horizontally and
     * starting at 0. Returns the main window first, then the slots from top to bottom, each as
     * {left, top, right, bottom}.
     */
    static int[][] phone(int width, int maxHeight, int slots, int gap, double ratio) {
        width = Math.max(1, width);
        maxHeight = Math.max(1, maxHeight);
        slots = Math.max(1, slots);
        if (!(ratio > 0)) ratio = 2;
        // main * ratio = slots * side * ratio + (slots - 1) * gap, main + gap + side = width
        double side = (width - gap - (slots - 1) * gap / ratio) / (slots + 1);
        double main = width - gap - side;
        double height = main * ratio;
        if (height > maxHeight) {
            height = maxHeight;
            main = height / ratio;
            side = (height - (slots - 1) * gap) / (slots * ratio);
        }
        int h = Math.max(1, (int) Math.floor(height));
        int mainW = Math.max(1, (int) Math.round(main));
        int sideW = Math.max(1, (int) Math.round(side));
        int left = Math.max(0, (width - (mainW + gap + sideW)) / 2);
        int[][] out = new int[slots + 1][];
        out[0] = new int[]{left, 0, Math.min(width, left + mainW), h};
        int sideLeft = left + mainW + gap;
        int each = Math.max(1, (h - gap * (slots - 1)) / slots);
        for (int i = 0; i < slots; i++) {
            int top = i * (each + gap);
            int bottom = i == slots - 1 ? h : Math.min(h, top + each);
            out[i + 1] = new int[]{Math.min(width - 1, sideLeft), top, Math.min(width, sideLeft + sideW), bottom};
        }
        return out;
    }
}
