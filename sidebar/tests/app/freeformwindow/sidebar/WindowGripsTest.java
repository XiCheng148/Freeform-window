package app.freeformwindow.sidebar;

import static app.freeformwindow.sidebar.WindowGrips.*;

public final class WindowGripsTest {
    public static void main(String[] args) {
        check(600, 450, 26, 40, 10, 8);
        check(180, 240, 26, 40, 10, 8);
        check(6, 8, 26, 40, 10, 8);
        if (ALL.length != 8) throw new AssertionError("Expected all sides and corners");
        System.out.println("WindowGrips: four reachable diagonal targets with no edge overlap");
    }

    private static void check(int w, int h, int gutter, int title, int inset, int topStrip) {
        int inner = Math.min(inset, Math.min(w, h) / 3);
        int[] diagonal = {LEFT | TOP, RIGHT | TOP, LEFT | BOTTOM, RIGHT | BOTTOM};
        int[] x = {gutter, gutter + w - 1, gutter, gutter + w - 1};
        int[] y = {title, title, title + h - 1, title + h - 1};
        for (int i = 0; i < diagonal.length; i++) {
            Area corner = area(diagonal[i], w, h, gutter, title, inset, topStrip);
            if (!contains(corner, x[i], y[i]) || corner.width != gutter + inner ||
                    corner.height != gutter + inner) {
                throw new AssertionError("Unreachable corner " + diagonal[i]);
            }
            for (int edge : new int[]{LEFT, TOP, RIGHT, BOTTOM}) {
                Area side = area(edge, w, h, gutter, title, inset, topStrip);
                if (overlaps(corner, side)) throw new AssertionError("Adjacent side covers a corner");
            }
        }
        for (int grip : ALL) {
            Area a = area(grip, w, h, gutter, title, inset, topStrip);
            if (a.x < 0 || a.y < 0 || a.x + a.width > w + 2 * gutter ||
                    a.y + a.height > h + title + gutter || a.width <= 0 || a.height <= 0) {
                throw new AssertionError("Invalid hit target " + grip);
            }
        }
    }

    private static boolean contains(Area a, int x, int y) {
        return a.x <= x && x < a.x + a.width && a.y <= y && y < a.y + a.height;
    }

    private static boolean overlaps(Area a, Area b) {
        return a.x < b.x + b.width && b.x < a.x + a.width &&
                a.y < b.y + b.height && b.y < a.y + a.height;
    }
}
