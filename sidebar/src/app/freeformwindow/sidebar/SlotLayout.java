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
}
