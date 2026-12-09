package app.freeformwindow.sidebar;

import android.app.ActivityManager;
import android.app.ActivityOptions;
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
import android.os.Bundle;
import android.os.Process;
import android.util.Log;
import android.view.Surface;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class WindowLauncher extends ILauncher.Stub {
    static final String PRIVATE_DISPLAY_NAME = "Freeform window private display";
    // DisplayManager 的系統旗標：移除虛擬顯示時，不把它的工作移到主螢幕。
    private static final int DESTROY_CONTENT_ON_REMOVAL = 1 << 8;
    // 隱藏旗標：App 要求橫屏時，系統直接旋轉這塊顯示，畫面轉 90° 畫進原本的 Surface。
    private static final int ROTATES_WITH_CONTENT = 1 << 7;
    private static final int TRUSTED_DISPLAY = 1 << 10;
    private static final int OWN_FOCUS = 1 << 14;
    private static final int FLOATING_LAUNCH_FLAGS =
            Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK;
    private final Context context;
    private final int callerUid;
    static final int MAX_WINDOWS = 4;
    /** The system tells no task's requested orientation, so it cannot be followed. */
    static final int ORIENTATION_UNSUPPORTED = -100;
    private static final int ORIENTATION_UNKNOWN = -2;
    private final Map<Integer, Session> sessions = new HashMap<>();
    private static final class Session {
        final Surface output;
        VirtualDisplay display;
        int displayId;
        Tasks tasks;
        MainWindowHandoff handoff;
        int taskId;
        int width, height, missing;
        boolean paused;
        boolean watcherErrorLogged;

        Session(Surface output) { this.output = output; }

        void release() {
            try { if (display != null) display.release(); }
            catch (RuntimeException ex) { Log.w("FreeformWindow", "Could not release private display", ex); }
            finally { if (output != null) output.release(); }
        }
    }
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
                                                        int dpi, String name, int appDisplayId) {
        if (context == null) {
            if (surface != null) surface.release();
            return "res:ui_could_not_access_shizuku_update_and_restart_shizuku";
        }
        if (Binder.getCallingUid() != callerUid) {
            if (surface != null) surface.release();
            return "res:ui_unauthorized_window_request";
        }
        ComponentName component = name == null ? null : ComponentName.unflattenFromString(name);
        if (Build.VERSION.SDK_INT == 33 && Process.myUid() == 0) {
            if (surface != null) surface.release();
            return "res:ui_android13_use_wireless_shizuku";
        }
        if (!validComponent(component) || request <= 0 ||
                appDisplayId != -1 || surface == null || !surface.isValid() ||
                !validSize(width, height, dpi)) {
            if (surface != null) surface.release();
            return "res:ui_invalid_app_or_window_size";
        }

        final long identity = Binder.clearCallingIdentity();
        java.lang.Process command = null;
        Session session = new Session(surface);
        boolean opened = false;
        try {
            if (sessions.containsKey(request) || sessions.size() >= MAX_WINDOWS) return "res:ui_window_limit_reached";
            Tasks tasks = new Tasks();
            TaskInfo before = tasks.focusedPhysical();
            // The same UID must create and start activities on the private display.
            // A wireless-debugging (shell) Shizuku process cannot query an app-owned private display.
            Context ownerContext = Process.myUid() == 2000
                    ? context.createPackageContext("com.android.shell", 0) : context;
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(component).setFlags(FLOATING_LAUNCH_FLAGS);
            int existing = tasks.reusableTask(component.getPackageName());
            DisplayManager manager = ownerContext.getSystemService(DisplayManager.class);
            int displayFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY | DESTROY_CONTENT_ON_REMOVAL
                    | ROTATES_WITH_CONTENT;
            // 未受信任的顯示可能把系統權限對話框與整個工作一起移回主畫面。
            if (Build.VERSION.SDK_INT >= 31 && ownerContext.checkPermission(
                    "android.permission.ADD_TRUSTED_DISPLAY", Process.myPid(), Process.myUid())
                    == PackageManager.PERMISSION_GRANTED) {
                displayFlags |= TRUSTED_DISPLAY;
                if (Build.VERSION.SDK_INT >= 34) displayFlags |= OWN_FOCUS;
            }
            session.display = manager.createVirtualDisplay(PRIVATE_DISPLAY_NAME, width, height, dpi,
                    session.output, displayFlags);
            if (session.display == null) return "res:ui_could_not_create_a_private_display";
            int displayId = session.display.getDisplay().getDisplayId();
            if (displayId <= 0) return "res:ui_no_independent_display_was_created";
            session.displayId = displayId;
            session.width = width;
            session.height = height;
            if (Build.VERSION.SDK_INT >= 29 && !ownerContext.getSystemService(ActivityManager.class)
                    .isActivityStartAllowedOnDisplay(ownerContext, displayId, intent)) {
                return "res:ui_the_system_does_not_allow_this_app_on_an_independent_display";
            }

            if (existing >= 0) {
                // 按工作 ID 還原最近使用的工作，保留原本的頁面，不再送出 Launcher Intent。
                if (!tasks.startRecent(existing, displayId)) return "res:ui_could_not_move_the_existing_app_into_a_window";
            } else {
                command = new ProcessBuilder("/system/bin/am", "start", "-W", "--user", "current",
                        "--display", Integer.toString(displayId),
                        "-f", "0x" + Integer.toHexString(FLOATING_LAUNCH_FLAGS),
                        "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
                        "-n", component.flattenToString()).redirectErrorStream(true).start();
                if (!command.waitFor(7, TimeUnit.SECONDS)) return "res:ui_opening_the_window_timed_out";
                if (command.exitValue() != 0) return "res:ui_this_app_or_system_does_not_allow_windowed_launch";
            }
            for (int i = 0; i < 8; i++) {
                for (TaskInfo task : tasks.onDisplay(displayId)) {
                    if (tasks.displayId.getInt(task) == displayId &&
                            (existing < 0 || task.taskId == existing) &&
                            tasks.belongsTo(task, component.getPackageName())) {
                        session.tasks = tasks;
                        session.taskId = task.taskId;
                        session.handoff = new MainWindowHandoff(component.getPackageName(), session.taskId,
                                before == null ? null : before.topActivity.getPackageName(),
                                before == null ? -1 : before.taskId);
                        sessions.put(request, session);
                        opened = true;
                        return "";
                    }
                }
                Thread.sleep(120);
            }
            return existing >= 0 ? "res:ui_the_system_did_not_move_the_existing_app_into_the_window"
                    : "res:ui_this_app_could_not_open_on_an_independent_display";
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return "res:ui_opening_the_window_was_interrupted";
        } catch (Exception ex) {
            Log.w("FreeformWindow", "Could not create or launch on a private display", ex);
            return "res:ui_could_not_open_the_window_check_that_shizuku_is_running";
        } finally {
            if (command != null) command.destroyForcibly();
            if (!opened) session.release();
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override public synchronized boolean shouldCloseForPhysicalLaunch(int request) {
        Session session = authorizedSession(request);
        if (session == null) return false;
        long identity = Binder.clearCallingIdentity();
        try {
            // App 按返回退到底、或被移到背景：顯示上已沒有可見的工作，連續三次就關掉這一格。
            // 熄屏時工作本來就不可見，不算 App 退到底。
            if (session.paused) return false;
            boolean shown = false;
            for (TaskInfo task : session.tasks.onDisplay(session.displayId)) {
                if (session.tasks.displayId.getInt(task) == session.displayId && session.tasks.visible(task)) {
                    shown = true;
                    break;
                }
            }
            session.missing = shown ? 0 : session.missing + 1;
            if (session.missing >= 3) return true;
            TaskInfo focused = null;
            boolean moved = false;
            for (TaskInfo task : session.tasks.physicalTasks()) {
                if (task.taskId == session.taskId) moved = true;
                if (focused == null && session.tasks.localFocus(task)) focused = task;
            }
            return session.handoff.onPhysicalTasks(moved,
                    focused == null ? null : focused.topActivity.getPackageName(),
                    focused == null ? -1 : focused.taskId);
        } catch (Exception ex) {
            if (!session.watcherErrorLogged) {
                session.watcherErrorLogged = true;
                Log.w("FreeformWindow", "Could not observe the physical foreground task", ex);
            }
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** What the window's app asks for now: an ActivityInfo.SCREEN_ORIENTATION_* value. */
    @Override public synchronized int requestedOrientation(int request) {
        Session session = authorizedSession(request);
        if (session == null || session.tasks == null) return ORIENTATION_UNKNOWN;
        long identity = Binder.clearCallingIdentity();
        try {
            for (TaskInfo task : session.tasks.onDisplay(session.displayId)) {
                if (task.taskId == session.taskId) return session.tasks.orientation(task);
            }
            return ORIENTATION_UNKNOWN;
        } catch (Exception ex) {
            if (!session.watcherErrorLogged) {
                session.watcherErrorLogged = true;
                Log.w("FreeformWindow", "Could not read the requested orientation", ex);
            }
            return ORIENTATION_UNKNOWN;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** Turns the window's display off while nobody can see the workspace, and back on. */
    @Override public synchronized void pauseVirtual(int request, boolean paused) {
        Session session = authorizedSession(request);
        if (session == null || session.display == null || session.paused == paused) return;
        if (!paused && (session.output == null || !session.output.isValid())) return;
        long identity = Binder.clearCallingIdentity();
        try {
            // 拿掉顯示的 Surface 等同關掉這塊螢幕：App 像鎖屏一樣暫停，不再渲染或解碼影片。
            session.display.setSurface(paused ? null : session.output);
            session.paused = paused;
            // 重新點亮後多給兩次檢查的時間，讓 App 回到可見狀態，免得被當成退到底而關掉。
            session.missing = paused ? 0 : -2;
        } catch (RuntimeException ex) {
            Log.w("FreeformWindow", "Could not pause or resume the private display", ex);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    @Override public synchronized void resizeVirtual(int request, int width, int height, int dpi) {
        Session session = authorizedSession(request);
        if (session == null || session.display == null || !validSize(width, height, dpi)) return;
        long identity = Binder.clearCallingIdentity();
        try {
            session.display.resize(width, height, dpi);
            session.width = width;
            session.height = height;
        }
        catch (RuntimeException ex) { Log.w("FreeformWindow", "Could not resize private display", ex); }
        finally { Binder.restoreCallingIdentity(identity); }
    }

    @Override public synchronized void forgetVirtual(int request) {
        Session session = authorizedSession(request);
        if (session == null) return;
        long identity = Binder.clearCallingIdentity();
        try { sessions.remove(request); session.release(); }
        finally { Binder.restoreCallingIdentity(identity); }
    }

    private Session authorizedSession(int request) {
        return Binder.getCallingUid() == callerUid ? sessions.get(request) : null;
    }

    @Override public synchronized void touchVirtual(int request, int action, float x, float y, long down, long time) {
        Session session = authorizedSession(request);
        if (session == null || !Float.isFinite(x) || !Float.isFinite(y) ||
                (action != 0 && action != 1 && action != 2 && action != 3)) return;
        // 顯示隨內容旋轉後，注入的座標要用旋轉後的邏輯座標；Surface 上的座標仍是原方向。
        int rotation = Surface.ROTATION_0;
        try { if (session.display != null) rotation = session.display.getDisplay().getRotation(); }
        catch (RuntimeException ignored) {}
        float w = session.width, h = session.height, lx = x, ly = y;
        if (rotation == Surface.ROTATION_90) { lx = y; ly = w - x; }
        else if (rotation == Surface.ROTATION_180) { lx = w - x; ly = h - y; }
        else if (rotation == Surface.ROTATION_270) { lx = h - y; ly = x; }
        android.view.MotionEvent event = android.view.MotionEvent.obtain(down, time, action, lx, ly, 0);
        long identity = Binder.clearCallingIdentity();
        try {
            ensureInput();
            event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            setDisplay.invoke(event, session.displayId);
            inject.invoke(inputService, event, 0);
        } catch (Exception ex) {
            Log.w("FreeformWindow", "Virtual touch could not be sent", ex);
        } finally {
            event.recycle();
            Binder.restoreCallingIdentity(identity);
        }
    }

    /** Sends a key, such as Back, to the app in the window. */
    @Override public synchronized void keyVirtual(int request, int keyCode) {
        Session session = authorizedSession(request);
        if (session == null || keyCode != android.view.KeyEvent.KEYCODE_BACK) return;
        long identity = Binder.clearCallingIdentity();
        try {
            ensureInput();
            long now = android.os.SystemClock.uptimeMillis();
            for (int action : new int[]{android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP}) {
                android.view.KeyEvent event = new android.view.KeyEvent(now, now, action, keyCode, 0, 0,
                        android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, android.view.InputDevice.SOURCE_KEYBOARD);
                setDisplay.invoke(event, session.displayId);
                inject.invoke(inputService, event, 0);
            }
        } catch (Exception ex) {
            Log.w("FreeformWindow", "Virtual key could not be sent", ex);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private void ensureInput() throws Exception {
        if (inputService != null) return;
        Class<?> manager;
        try { manager = Class.forName("android.hardware.input.InputManagerGlobal"); }
        catch (ClassNotFoundException ex) { manager = Class.forName("android.hardware.input.InputManager"); }
        Method method = manager.getMethod("injectInputEvent", android.view.InputEvent.class, int.class);
        // InputEvent 的方法，觸控和按鍵事件都能用。
        Method displaySetter = android.view.InputEvent.class.getMethod("setDisplayId", int.class);
        inputService = manager.getMethod("getInstance").invoke(null);
        inject = method;
        setDisplay = displaySetter;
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
        // 隱藏欄位：執行中要求的方向（新系統），否則退回清單裡宣告的方向。
        private final java.lang.reflect.Field requested = optional("requestedOrientation");
        private final java.lang.reflect.Field topInfo = optional("topActivityInfo");

        Tasks() throws Exception {}

        boolean visible(TaskInfo task) throws IllegalAccessException { return visible.getBoolean(task); }

        private static java.lang.reflect.Field optional(String name) {
            try { return TaskInfo.class.getField(name); }
            catch (NoSuchFieldException ex) { return null; }
        }

        int orientation(TaskInfo task) throws IllegalAccessException {
            if (requested != null) return requested.getInt(task);
            if (topInfo != null) {
                Object info = topInfo.get(task);
                return info instanceof ActivityInfo ? ((ActivityInfo) info).screenOrientation
                        : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
            }
            return ORIENTATION_UNSUPPORTED;
        }

        boolean belongsTo(TaskInfo task, String pkg) {
            ComponentName root = task.baseActivity;
            if (root == null && task.baseIntent != null) root = task.baseIntent.getComponent();
            return root != null && pkg.equals(root.getPackageName());
        }

        int reusableTask(String pkg) throws Exception {
            int currentUser = (Integer) Class.forName("android.app.ActivityManager")
                    .getMethod("getCurrentUser").invoke(null);
            java.lang.reflect.Field userId = TaskInfo.class.getField("userId");
            Object recent = serviceType.getMethod("getRecentTasks", int.class, int.class, int.class)
                    .invoke(service, 100, 0, currentUser);
            Iterable<?> list = (Iterable<?>) recent.getClass().getMethod("getList").invoke(recent);
            for (Object item : list) {
                TaskInfo task = (TaskInfo) item;
                if (userId.getInt(task) == currentUser && task.taskId >= 0 && belongsTo(task, pkg)) {
                    int id = displayId.getInt(task);
                    if (id <= 0) return task.taskId;
                }
            }
            // 也避免為從最近使用清單隱藏、但仍在主畫面執行的 App 開另一份。
            for (TaskInfo task : physicalTasks()) {
                if (userId.getInt(task) == currentUser && displayId.getInt(task) == 0
                        && belongsTo(task, pkg)) return task.taskId;
            }
            return -1;
        }

        boolean startRecent(int taskId, int display) throws Exception {
            Bundle options = ActivityOptions.makeBasic().setLaunchDisplayId(display).toBundle();
            int result = (Integer) serviceType.getMethod("startActivityFromRecents", int.class, Bundle.class)
                    .invoke(service, taskId, options);
            return result >= 0;
        }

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
        for (Session session : sessions.values()) session.release();
        sessions.clear();
        System.exit(0);
    }
}
