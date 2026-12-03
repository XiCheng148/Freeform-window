package app.freeformwindow.sidebar;

/** Tracks a user switching the same app from the private display to the physical display. */
final class MainWindowHandoff {
    private static final int NONE = -1;
    private final String packageName;
    private final int floatingTask;
    private int lastMainTarget;

    MainWindowHandoff(String packageName, int floatingTask, String initialPackage, int initialTask) {
        this.packageName = packageName;
        this.floatingTask = floatingTask;
        lastMainTarget = packageName.equals(initialPackage) ? initialTask : NONE;
    }

    boolean onPhysicalTasks(boolean floatingTaskOnPhysical, String focusedPackage, int focusedTask) {
        // Some apps move the very same Android task instead of creating a new one.
        if (floatingTaskOnPhysical || focusedTask == floatingTask) return true;
        // A transient lack of focus (lock screen, picker, or task animation) is not a switch.
        if (focusedPackage == null || focusedTask == NONE) return false;
        if (!packageName.equals(focusedPackage)) {
            lastMainTarget = NONE;
            return false;
        }
        return focusedTask != lastMainTarget;
    }
}
