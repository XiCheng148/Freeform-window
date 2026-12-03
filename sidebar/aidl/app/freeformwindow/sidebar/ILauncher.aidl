package app.freeformwindow.sidebar;

import android.view.Surface;

interface ILauncher {
    oneway void touchVirtual(int request, int action, float x, float y, long down, long time) = 5;
    oneway void forgetVirtual(int request) = 6;
    String openVirtual(int request, in Surface output, int width, int height, int dpi, String component) = 7;
    oneway void resizeVirtual(int request, int width, int height, int dpi) = 8;
    boolean shouldCloseForPhysicalLaunch(int request) = 9;
    boolean isImeEditingVirtual(int request) = 10;
    void destroy() = 16777114;
}
