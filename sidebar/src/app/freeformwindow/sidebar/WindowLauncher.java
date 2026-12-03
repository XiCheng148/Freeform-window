package app.freeformwindow.sidebar;

import android.app.ActivityManager;
import android.app.TaskInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Binder;
import android.os.Build;
import android.os.Process;
import android.util.Log;
import android.view.Surface;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;

public final class WindowLauncher extends ILauncher.Stub {
    // DisplayManager 的系統旗標：移除虛擬顯示時，不把它的工作移到主螢幕。
    private static final int DESTROY_CONTENT_ON_REMOVAL = 1 << 8;
    private static final int TRUSTED_DISPLAY = 1 << 10;
    private static final int OWN_FOCUS = 1 << 14;
    private static final int FLOATING_LAUNCH_FLAGS =
            Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
    private final Context context;
    private final int callerUid;
    private int activeRequest = -1;
    private VirtualDisplay display;
    private Surface output;
    private Tasks sessionTasks;
    private MainWindowHandoff handoff;
    private int floatingTask = -1;
    private boolean watcherErrorLogged;
    private Object inputService;
    private Method inject, setDisplay;

    public WindowLauncher() {
        this(null);
    }

    public WindowLauncher(Context context) {
        this.context = context;
        callerUid = context == null ? -1 : context.getApplicationInfo().uid;
    }

    @Override public synchronized String openVirtual(int request, Surface surface, int width, int height,
                                                        int dpi, String name) {
        if (context == null) {
            if (surface != null) surface.release();
            return "無法取得 Shizuku 服務環境，請更新並重新啟動 Shizuku";
        }
        if (Binder.getCallingUid() != callerUid) {
            if (surface != null) surface.release();
            return "未授權的小窗請求";
        }
        ComponentName component = name == null ? null : ComponentName.unflattenFromString(name);
        if (!validComponent(component) || request <= 0 || surface == null || !surface.isValid() ||
                !validSize(width, height, dpi)) {
            if (surface != null) surface.release();
            return "無法辨識 App 或小窗尺寸";
        }

        final long identity = Binder.clearCallingIdentity();
        java.lang.Process command = null;
        boolean opened = false;
        try {
            releaseDisplay();
            Tasks tasks = new Tasks();
            TaskInfo before = tasks.focusedPhysical();
            // The same UID must create and start activities on the private display.
            // A wireless-debugging (shell) Shizuku process cannot query an app-owned private display.
            Context ownerContext = Process.myUid() == 2000
                    ? context.createPackageContext("com.android.shell", 0) : context;
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(component).setFlags(FLOATING_LAUNCH_FLAGS);
            ActivityInfo entry;
            try {
                entry = ownerContext.getPackageManager().getActivityInfo(component, 0);
            } catch (PackageManager.NameNotFoundException ex) {
                return "找不到此 App 的啟動入口，請重新選擇";
            }
            // 這些入口即使用 MULTIPLE_TASK 也可能重用主畫面的工作。
            if (entry.launchMode == ActivityInfo.LAUNCH_SINGLE_TASK ||
                    entry.launchMode == ActivityInfo.LAUNCH_SINGLE_INSTANCE ||
                    entry.documentLaunchMode == ActivityInfo.DOCUMENT_LAUNCH_INTO_EXISTING) {
                for (TaskInfo task : tasks.physicalTasks()) {
                    if (tasks.displayId.getInt(task) != 0) continue;
                    String pkg = component.getPackageName();
                    if ((task.baseActivity != null && pkg.equals(task.baseActivity.getPackageName())) ||
                            (task.topActivity != null && pkg.equals(task.topActivity.getPackageName()))) {
                        return "此 App 已在主畫面或背景執行；請先從最近使用清單移除，再開小窗";
                    }
                }
            }
            output = surface;
            DisplayManager manager = ownerContext.getSystemService(DisplayManager.class);
            int displayFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY | DESTROY_CONTENT_ON_REMOVAL;
            // 未受信任的顯示可能把系統權限對話框與整個工作一起移回主畫面。
            if (Build.VERSION.SDK_INT >= 31 && ownerContext.checkPermission(
                    "android.permission.ADD_TRUSTED_DISPLAY", Process.myPid(), Process.myUid())
                    == PackageManager.PERMISSION_GRANTED) {
                displayFlags |= TRUSTED_DISPLAY;
                if (Build.VERSION.SDK_INT >= 34) displayFlags |= OWN_FOCUS;
            }
            display = manager.createVirtualDisplay("Freeform window private display", width, height, dpi,
                    output, displayFlags);
            if (display == null) return "系統無法建立私有顯示";
            int displayId = display.getDisplay().getDisplayId();
            if (displayId <= 0) return "系統未建立獨立顯示";
            if (Build.VERSION.SDK_INT >= 29 && !ownerContext.getSystemService(ActivityManager.class)
                    .isActivityStartAllowedOnDisplay(ownerContext, displayId, intent)) {
                return "系統不允許此 App 在獨立顯示上啟動";
            }

            // 在獨立顯示建立新工作，不把主螢幕既有的工作帶到前景。
            command = new ProcessBuilder("/system/bin/am", "start", "-W", "--user", "current",
                    "--display", Integer.toString(displayId),
                    "-f", "0x" + Integer.toHexString(FLOATING_LAUNCH_FLAGS),
                    "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
                    "-n", component.flattenToString()).redirectErrorStream(true).start();
            if (!command.waitFor(7, TimeUnit.SECONDS)) return "小窗開啟逾時";
            if (command.exitValue() != 0) return "此 App 或系統不允許在小窗啟動";
            for (int i = 0; i < 8; i++) {
                for (TaskInfo task : tasks.onDisplay(displayId)) {
                    if (tasks.displayId.getInt(task) == displayId &&
                            task.baseActivity != null &&
                            component.getPackageName().equals(task.baseActivity.getPackageName())) {
                        sessionTasks = tasks;
                        floatingTask = task.taskId;
                        handoff = new MainWindowHandoff(component.getPackageName(), floatingTask,
                                before == null ? null : before.topActivity.getPackageName(),
                                before == null ? -1 : before.taskId);
                        activeRequest = request;
                        opened = true;
                        return "";
                    }
                }
                Thread.sleep(120);
            }
            return "系統或此 App 未允許在獨立顯示上開啟小窗";
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return "小窗開啟已中斷";
        } catch (Exception ex) {
            Log.w("FreeformWindow", "Could not create or launch on a private display", ex);
            return "無法開啟小窗；請確認 Shizuku 仍在執行";
        } finally {
            if (command != null) command.destroyForcibly();
            if (!opened) {
                if (output == surface) releaseDisplay();
                else surface.release();
            }
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override public synchronized boolean shouldCloseForPhysicalLaunch(int request) {
        if (!ownsRequest(request) || handoff == null) return false;
        long identity = Binder.clearCallingIdentity();
        try {
            TaskInfo focused = null;
            boolean moved = false;
            for (TaskInfo task : sessionTasks.physicalTasks()) {
                if (task.taskId == floatingTask) moved = true;
                if (focused == null && sessionTasks.localFocus(task)) focused = task;
            }
            return handoff.onPhysicalTasks(moved,
                    focused == null ? null : focused.topActivity.getPackageName(),
                    focused == null ? -1 : focused.taskId);
        } catch (Exception ex) {
            if (!watcherErrorLogged) {
                watcherErrorLogged = true;
                Log.w("FreeformWindow", "Could not observe the physical foreground task", ex);
            }
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override public synchronized void resizeVirtual(int request, int width, int height, int dpi) {
        if (!ownsRequest(request) || !validSize(width, height, dpi)) return;
        long identity = Binder.clearCallingIdentity();
        try { display.resize(width, height, dpi); }
        catch (RuntimeException ex) { Log.w("FreeformWindow", "Could not resize private display", ex); }
        finally { Binder.restoreCallingIdentity(identity); }
    }

    @Override public synchronized void forgetVirtual(int request) {
        if (!ownsRequest(request)) return;
        long identity = Binder.clearCallingIdentity();
        try { releaseDisplay(); }
        finally { Binder.restoreCallingIdentity(identity); }
    }

    private boolean ownsRequest(int request) {
        return Binder.getCallingUid() == callerUid && request > 0 && request == activeRequest && display != null;
    }

    @Override public boolean isImeEditingVirtual(int request) {
        final int target;
        synchronized (this) {
            if (!ownsRequest(request)) return false;
            target = display.getDisplay().getDisplayId();
        }
        java.lang.Process command = null;
        try {
            command = new ProcessBuilder("/system/bin/dumpsys", "-t", "1", "input_method",
                    "--dump-priority", "CRITICAL")
                    .redirectErrorStream(true).start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(command.getInputStream()))) {
                return ImeTarget.isEditing(reader, target);
            }
        } catch (java.io.IOException ex) {
            return false;
        } finally {
            if (command != null) command.destroy();
        }
    }

    @Override public synchronized void touchVirtual(int request, int action, float x, float y, long down, long time) {
        if (!ownsRequest(request) || !Float.isFinite(x) || !Float.isFinite(y) ||
                (action != 0 && action != 1 && action != 2 && action != 3)) return;
        android.view.MotionEvent event = android.view.MotionEvent.obtain(down, time, action, x, y, 0);
        long identity = Binder.clearCallingIdentity();
        try {
            if (inputService == null) {
                Class<?> manager = Class.forName("android.hardware.input.InputManagerGlobal");
                Method method = manager.getMethod("injectInputEvent", android.view.InputEvent.class, int.class);
                Method displaySetter = android.view.MotionEvent.class.getMethod("setDisplayId", int.class);
                inputService = manager.getMethod("getInstance").invoke(null);
                inject = method;
                setDisplay = displaySetter;
            }
            event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            setDisplay.invoke(event, display.getDisplay().getDisplayId());
            inject.invoke(inputService, event, 0);
        } catch (Exception ex) {
            Log.w("FreeformWindow", "Virtual touch could not be sent", ex);
        } finally {
            event.recycle();
            Binder.restoreCallingIdentity(identity);
        }
    }

    private void releaseDisplay() {
        activeRequest = -1;
        sessionTasks = null;
        handoff = null;
        floatingTask = -1;
        watcherErrorLogged = false;
        if (display != null) {
            try { display.release(); }
            catch (RuntimeException ex) { Log.w("FreeformWindow", "Could not release private display", ex); }
            display = null;
        }
        if (output != null) {
            output.release();
            output = null;
        }
    }

    private static boolean validSize(int width, int height, int dpi) {
        return width > 0 && width <= 8192 && height > 0 && height <= 8192 && dpi > 0 && dpi <= 1600;
    }

    private static boolean validComponent(ComponentName component) {
        return component != null && !component.getPackageName().equals("app.freeformwindow.sidebar")
                && component.getPackageName().matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
                && component.getClassName().matches("[A-Za-z0-9_.$]+");
    }

    private static final class Tasks {
        final Class<?> serviceType = Class.forName("android.app.IActivityTaskManager");
        final Object service = Class.forName("android.app.ActivityTaskManager")
                .getMethod("getService").invoke(null);
        final Method getTasks = serviceType.getMethod("getTasks", int.class, boolean.class,
                boolean.class, int.class);
        private final java.lang.reflect.Field focused = TaskInfo.class.getField("isFocused");
        private final java.lang.reflect.Field visible = TaskInfo.class.getField("isVisible");
        private final java.lang.reflect.Field displayId = TaskInfo.class.getField("displayId");

        Tasks() throws Exception {}

        Iterable<TaskInfo> physicalTasks() throws Exception {
            return onDisplay(0);
        }

        @SuppressWarnings("unchecked")
        Iterable<TaskInfo> onDisplay(int id) throws Exception {
            return (Iterable<TaskInfo>) getTasks.invoke(service, 32, false, false, id);
        }

        boolean localFocus(TaskInfo task) throws IllegalAccessException {
            return displayId.getInt(task) == 0 && focused.getBoolean(task)
                    && visible.getBoolean(task) && task.topActivity != null;
        }

        TaskInfo focusedPhysical() throws Exception {
            for (TaskInfo task : physicalTasks()) if (localFocus(task)) return task;
            return null;
        }
    }

    @Override public synchronized void destroy() {
        releaseDisplay();
        System.exit(0);
    }
}
