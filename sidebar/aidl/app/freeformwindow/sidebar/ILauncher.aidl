package app.freeformwindow.sidebar;
interface ILauncher {
    String openVirtual(int displayId, String component) = 4;
    oneway void touchVirtual(int displayId, int action, float x, float y, long down, long time) = 5;
    oneway void forgetVirtual(int displayId) = 6;
    void destroy() = 16777114;
}
