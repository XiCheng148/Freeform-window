package app.freeformwindow.sidebar;

import static app.freeformwindow.sidebar.SlotLayout.window;

/** Tiled windows cover the screen without overlapping, in portrait and landscape. */
public final class SlotLayoutTest {
    public static void main(String[] args) {
        check(1080, 2400, 4, 12, 280, 302);
        check(2400, 1080, 4, 12, 280, 816);
        check(1080, 2400, 2, 12, 280, 302);
        check(1080, 2400, 1, 12, 280, 0);
        check(360, 640, 4, 6, 96, 100);
        check(240, 400, 4, 6, 96, 96);
        System.out.println("SlotLayout: one main window and a slot column, no overlap");
    }

    private static void check(int width, int height, int count, int gap, int minSide, int expectedSide) {
        int side = count > 1 ? SlotLayout.sideWidth(width, height, minSide) : 0;
        if (side != expectedSide) throw new AssertionError("side " + side + " != " + expectedSide);
        int[][] bounds = new int[count][];
        for (int slot = 0; slot < count; slot++) bounds[slot] = window(0, 0, width, height, count, slot, gap, minSide);
        for (int i = 0; i < count; i++) {
            if (bounds[i][2] <= bounds[i][0] || bounds[i][3] <= bounds[i][1]) {
                throw new AssertionError("Empty window " + i + " of " + count);
            }
            for (int j = i + 1; j < count; j++) {
                if (overlaps(bounds[i], bounds[j])) throw new AssertionError("Windows " + i + " and " + j + " overlap");
            }
        }
        int[] main = bounds[0];
        if (main[0] != 0 || main[1] != 0) throw new AssertionError("Main window is not at the top left");
        if (count > 1) {
            // The main window keeps the left edge, the slots keep the right edge, and the gap
            // between them is the only width nothing covers.
            if (bounds[1][2] != width) throw new AssertionError("Slot column does not reach the right edge");
            if (bounds[1][0] - main[2] != gap) throw new AssertionError("Wrong gap between the columns");
            for (int slot = 2; slot < count; slot++) {
                if (bounds[slot][1] != bounds[slot - 1][3] + gap) throw new AssertionError("Wrong gap between slots");
            }
            if (bounds[count - 1][3] != height) throw new AssertionError("Slot column does not reach the bottom edge");
        } else if (main[2] != width || main[3] != height) {
            throw new AssertionError("A single window does not fill the screen");
        }
    }

    private static boolean overlaps(int[] a, int[] b) {
        return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }
}
