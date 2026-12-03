package app.freeformwindow.sidebar;
interface ILauncher {
    String control(String action) = 0;
    int[] focusedFrame() = 1;
    String applyBounds(int id, in int[] geometry, boolean settled) = 2;
    String open(String component) = 3;
    void destroy() = 16777114;
}
