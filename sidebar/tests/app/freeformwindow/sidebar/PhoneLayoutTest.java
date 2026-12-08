package app.freeformwindow.sidebar;

public final class PhoneLayoutTest {
    public static void main(String[] args) {
        check(1068, 1900, 2400.0 / 1080, 16);  // portrait, limited by the width
        check(1068, 900, 2400.0 / 1080, 16);   // portrait, limited by the height
        check(2368, 900, 1080.0 / 2400, 16);   // landscape
        check(1400, 1500, 2160.0 / 1080, 12);  // wider screen, 2:1
        check(800, 1200, 2.0, 0);
        System.out.println("PhoneLayout: every window has the phone's shape, no overlap");
    }

    private static void check(int width, int maxHeight, double ratio, int gap) {
        int[][] w = SlotLayout.phone(width, maxHeight, 3, gap, ratio);
        if (w.length != 4) fail("expected 4 windows, got " + w.length);
        int height = w[0][3];
        if (height > maxHeight) fail("grid is " + height + " tall, only " + maxHeight + " allowed");
        if (w[3][3] != height) fail("the slot column does not end with the main window");
        for (int i = 0; i < w.length; i++) {
            int[] a = w[i];
            if (a[0] < 0 || a[1] < 0 || a[2] > width || a[3] > height || a[2] <= a[0] || a[3] <= a[1]) {
                fail("window " + i + " is outside the area");
            }
            double shape = (double) (a[3] - a[1]) / (a[2] - a[0]);
            if (Math.abs(shape - ratio) / ratio > 0.03) {
                fail("window " + i + " has shape " + shape + " instead of " + ratio);
            }
            for (int j = i + 1; j < w.length; j++) {
                int[] b = w[j];
                if (a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]) fail("windows " + i + " and " + j + " overlap");
            }
        }
    }

    private static void fail(String message) { throw new AssertionError(message); }
}
