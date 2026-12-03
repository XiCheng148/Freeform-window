package app.freeformwindow.sidebar;

/** Pixel bounds of the invisible resize controls, relative to the floating overlay. */
final class WindowGrips {
    static final int LEFT = 1;
    static final int TOP = 2;
    static final int RIGHT = 4;
    static final int BOTTOM = 8;
    static final int[] ALL = {LEFT, TOP, RIGHT, BOTTOM,
            LEFT | TOP, RIGHT | TOP, LEFT | BOTTOM, RIGHT | BOTTOM};

    static final class Area {
        final int x, y, width, height;
        Area(int x, int y, int width, int height) {
            this.x = x; this.y = y; this.width = width; this.height = height;
        }
    }

    private WindowGrips() {}

    static boolean diagonal(int grip) {
        return (grip & (LEFT | RIGHT)) != 0 && (grip & (TOP | BOTTOM)) != 0;
    }

    static Area area(int grip, int width, int height, int gutter, int header, int inset, int topStrip) {
        int cornerInset = Math.min(inset, Math.min(width, height) / 3);
        if (diagonal(grip)) {
            int size = gutter + cornerInset;
            int x = (grip & LEFT) != 0 ? 0 : gutter + width - cornerInset;
            int y = (grip & TOP) != 0 ? header - gutter : header + height - cornerInset;
            return new Area(x, y, size, size);
        }
        if ((grip & (LEFT | RIGHT)) != 0) {
            int x = grip == LEFT ? 0 : gutter + width;
            return new Area(x, header + cornerInset, gutter, height - 2 * cornerInset);
        }
        int y = grip == TOP ? header - topStrip : header + height;
        return new Area(gutter + cornerInset, y, width - 2 * cornerInset, grip == TOP ? topStrip : gutter);
    }
}
