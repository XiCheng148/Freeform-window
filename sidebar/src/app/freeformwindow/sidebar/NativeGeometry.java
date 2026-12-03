package app.freeformwindow.sidebar;

final class NativeGeometry {
    static { System.loadLibrary("freeform_geometry"); }
    private NativeGeometry() {}
    static native int[] transform(int[] start, int[] screen, int dx, int dy, int grip,
                                  int x, int y, int displayDpi, boolean settle);
}
