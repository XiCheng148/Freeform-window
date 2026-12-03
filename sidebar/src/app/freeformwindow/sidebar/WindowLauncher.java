package app.freeformwindow.sidebar;

import android.app.TaskInfo;
import android.content.ComponentName;
import android.graphics.Rect;
import android.util.Log;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;

public final class WindowLauncher extends ILauncher.Stub {
    private static final int FULLSCREEN = 1;
    private static final int FREEFORM = 5;
    private static final int STANDARD_ACTIVITY = 1;
    private final ArrayDeque<Integer> minimized = new ArrayDeque<>();

    @Override public synchronized String control(String action) {
        try {
            Tasks tasks = new Tasks();
            if ("restore".equals(action)) return restore(tasks);
            TaskInfo task = tasks.focused();
            ComponentName top = task == null ? null : task.topActivity;
            if (top == null || tasks.activityType(task) != STANDARD_ACTIVITY ||
                    (Integer) TaskInfo.class.getField("displayId").get(task) != 0 ||
                    top.getPackageName().equals("app.freeformwindow.sidebar") ||
                    top.getPackageName().equals("com.android.systemui")) {
                return "請先開啟要操作的 App";
            }
            int mode = tasks.mode(task);
            if ("shrink".equals(action) && mode == FREEFORM) return "目前的 App 已是小窗";
            if ("shrink".equals(action) ? mode != FULLSCREEN : mode != FREEFORM) {
                return "請先將目前的 App 切換成小窗";
            }
            int[] children = (int[]) task.getClass().getField("childTaskIds").get(task);
            if (children != null && (children.length > 1 ||
                    (children.length == 1 && children[0] != task.taskId))) {
                return "此視窗包含多個工作，無法單獨操作";
            }
            switch (action) {
                case "shrink":
                    Rect original = tasks.bounds(task);
                    if (original.isEmpty()) return "無法取得目前視窗大小";
                    Rect small = new Rect(original);
                    small.inset(original.width() / 6, original.height() / 5);
                    tasks.resize(task, FREEFORM, small);
                    return tasks.waitFor(task.taskId, FREEFORM) ? "" : "系統未將目前的 App 切換為小窗";
                case "maximize":
                    tasks.resize(task, FULLSCREEN, null);
                    return tasks.waitFor(task.taskId, FULLSCREEN) ? "" : "系統未將小窗切換為全螢幕";
                case "minimize":
                    tasks.reorder(task, false);
                    for (int attempt = 0; attempt < 5; attempt++) {
                        TaskInfo moved = tasks.find(task.taskId);
                        if (moved != null && !(Boolean) TaskInfo.class.getField("isVisible").get(moved)) {
                            minimized.remove(task.taskId);
                            minimized.addFirst(task.taskId);
                            return "";
                        }
                        Thread.sleep(100);
                    }
                    return "系統未將小窗移到背景";
                case "close":
                    if ((Boolean) tasks.serviceType.getMethod("removeTask", int.class)
                            .invoke(tasks.service, task.taskId)) {
                        minimized.remove(task.taskId);
                        return "";
                    }
                    return "系統未關閉此小窗";
                default:
                    return "無法辨識視窗操作";
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return "視窗操作已中斷";
        } catch (Exception ex) {
            Throwable cause = ex instanceof InvocationTargetException && ex.getCause() != null ? ex.getCause() : ex;
            Log.w("FreeformWindow", "Could not control task: " + action, cause);
            return cause instanceof SecurityException ? "系統未授權視窗操作"
                    : "此 Android 版本不支援這項視窗操作";
        }
    }

    @Override public synchronized int[] focusedFrame() {
        try {
            Tasks tasks = new Tasks();
            TaskInfo task = tasks.focused();
            if (!eligible(tasks, task) || tasks.mode(task) != FREEFORM) return null;
            Rect frame = tasks.bounds(task);
            return frame.isEmpty() ? null : new int[]{task.taskId, frame.left, frame.top, frame.right, frame.bottom};
        } catch (Exception ex) {
            return null;
        }
    }

    @Override public synchronized String applyBounds(int id, int[] geometry, boolean settled) {
        if (geometry == null || geometry.length != 5 || geometry[2] <= geometry[0] ||
                geometry[3] <= geometry[1] || geometry[4] < 120 || geometry[4] > 1280) return "視窗尺寸無效";
        try {
            Tasks tasks = new Tasks();
            TaskInfo task = tasks.focused();
            if (task == null || task.taskId != id || !eligible(tasks, task) || tasks.mode(task) != FREEFORM) {
                return "目前的小窗已變更";
            }
            tasks.adjust(task, new Rect(geometry[0], geometry[1], geometry[2], geometry[3]),
                    settled ? geometry[4] : -1);
            return "";
        } catch (Exception ex) {
            Log.w("FreeformWindow", "Could not change window bounds", ex);
            return "系統未接受視窗尺寸";
        }
    }

    @Override public synchronized String open(String name) {
        ComponentName component = name == null ? null : ComponentName.unflattenFromString(name);
        if (component == null || component.getPackageName().equals("app.freeformwindow.sidebar")
                || !component.getPackageName().matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+") ||
                !component.getClassName().matches("[A-Za-z0-9_.$]+")) return "無法辨識 App";
        java.lang.Process proc = null;
        try {
            proc = new ProcessBuilder("/system/bin/am", "start", "--user", "current",
                    "--windowingMode", "5", "-a", "android.intent.action.MAIN",
                    "-c", "android.intent.category.LAUNCHER", "-n", component.flattenToString())
                    .redirectErrorStream(true).start();
            if (!proc.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) return "開啟 App 逾時";
            if (proc.exitValue() != 0) return "系統無法開啟此 App";
            for (int i=0; i<5; i++) {
                Tasks tasks = new Tasks();
                TaskInfo task = tasks.focused();
                if (eligible(tasks, task) &&
                        component.getPackageName().equals(task.topActivity.getPackageName())) {
                    if (tasks.mode(task) == FREEFORM) return "";
                    if (tasks.mode(task) == FULLSCREEN) return control("shrink");
                }
                Thread.sleep(120);
            }
            return "系統未將此 App 開成小窗";
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return "已中斷開啟 App";
        } catch (Exception ex) {
            Log.w("FreeformWindow", "Could not open an app", ex);
            return "系統無法開啟此 App";
        } finally {
            if (proc != null) proc.destroyForcibly();
        }
    }

    private static boolean eligible(Tasks tasks, TaskInfo task) throws Exception {
        ComponentName top = task == null ? null : task.topActivity;
        if (top == null || tasks.activityType(task) != STANDARD_ACTIVITY ||
                (Integer) TaskInfo.class.getField("displayId").get(task) != 0 ||
                top.getPackageName().equals("app.freeformwindow.sidebar") ||
                top.getPackageName().equals("com.android.systemui")) return false;
        int[] children = (int[]) task.getClass().getField("childTaskIds").get(task);
        return children == null || children.length == 0 ||
                (children.length == 1 && children[0] == task.taskId);
    }

    private String restore(Tasks tasks) throws Exception {
        while (!minimized.isEmpty()) {
            int id = minimized.peekFirst();
            TaskInfo task = tasks.find(id);
            if (task == null || tasks.mode(task) != FREEFORM) {
                minimized.removeFirst();
                continue;
            }
            tasks.reorder(task, true);
            for (int i = 0; i < 5; i++) {
                TaskInfo visible = tasks.find(id);
                if (visible != null && (Boolean) TaskInfo.class.getField("isVisible").get(visible)) {
                    minimized.removeFirst();
                    return "";
                }
                Thread.sleep(100);
            }
            return "系統未將小窗帶到前景";
        }
        return "沒有可還原的小窗";
    }

    private static final class Tasks {
        final Class<?> serviceType = Class.forName("android.app.IActivityTaskManager");
        final Object service = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
        final Class<?> transaction = Class.forName("android.window.WindowContainerTransaction");
        final Class<?> tokenType = Class.forName("android.window.WindowContainerToken");
        final Method getTasks = serviceType.getMethod("getTasks", int.class, boolean.class, boolean.class, int.class);

        Tasks() throws Exception {}
        TaskInfo focused() throws Exception {
            return (TaskInfo) serviceType.getMethod("getFocusedRootTaskInfo").invoke(service);
        }
        TaskInfo find(int id) throws Exception {
            for (Object entry : (Iterable<?>) getTasks.invoke(service, 50, false, false, 0)) {
                TaskInfo current = (TaskInfo) entry;
                if (current.taskId == id) return current;
            }
            return null;
        }
        boolean waitFor(int id, int expected) throws Exception {
            for (int attempt = 0; attempt < 5; attempt++) {
                TaskInfo current = find(id);
                if (current != null && mode(current) == expected) return true;
                Thread.sleep(100);
            }
            return false;
        }
        private Object windowConfig(TaskInfo task) throws Exception {
            Object config = TaskInfo.class.getField("configuration").get(task);
            return config.getClass().getField("windowConfiguration").get(config);
        }
        private Object getConfigValue(TaskInfo task, String method) throws Exception {
            Object config = windowConfig(task);
            return config.getClass().getMethod(method).invoke(config);
        }
        int mode(TaskInfo t) throws Exception { return (Integer) getConfigValue(t, "getWindowingMode"); }
        int activityType(TaskInfo t) throws Exception { return (Integer) getConfigValue(t, "getActivityType"); }
        Rect bounds(TaskInfo t) throws Exception { return (Rect) getConfigValue(t, "getBounds"); }
        private Object token(TaskInfo task) throws Exception {
            Object token = TaskInfo.class.getField("token").get(task);
            if (token == null) throw new IllegalStateException("Missing task token");
            return token;
        }
        void resize(TaskInfo task, int mode, Rect bounds) throws Exception {
            Object change = transaction.getConstructor().newInstance();
            Object token = token(task);
            transaction.getMethod("setWindowingMode", tokenType, int.class).invoke(change, token, mode);
            transaction.getMethod("setBounds", tokenType, Rect.class).invoke(change, token, bounds);
            if (mode == FULLSCREEN) density(change, token, 0);
            apply(change);
        }
        void adjust(TaskInfo task, Rect bounds, int dpi) throws Exception {
            if (!bounds(task).equals(bounds)) {
                // The regular task resize also updates the rendered surface on this ROM.
                // A bounds-only organizer transaction can leave the surface at its old location.
                int resizeMode = Class.forName("android.app.ActivityTaskManager")
                        .getField("RESIZE_MODE_SYSTEM").getInt(null);
                serviceType.getMethod("resizeTask", int.class, Rect.class, int.class)
                        .invoke(service, task.taskId, bounds, resizeMode);
            }
            if (dpi < 0) return;
            int currentDpi = ((android.content.res.Configuration) TaskInfo.class.getField("configuration")
                    .get(task)).densityDpi;
            if (dpi != currentDpi) {
                Object change = transaction.getConstructor().newInstance();
                density(change, token(task), dpi);
                apply(change);
            }
        }
        private void density(Object change, Object token, int dpi) throws Exception {
            try {
                transaction.getMethod("setDensityDpi", tokenType, int.class).invoke(change, token, dpi);
            } catch (NoSuchMethodException ignored) {
                // On older ROMs Android still adjusts the layout to the new window bounds.
            }
        }
        void reorder(TaskInfo task, boolean onTop) throws Exception {
            Object change = transaction.getConstructor().newInstance();
            transaction.getMethod("reorder", tokenType, boolean.class).invoke(change, token(task), onTop);
            apply(change);
        }
        private void apply(Object change) throws Exception {
            Class<?> organizer = Class.forName("android.window.WindowOrganizer");
            organizer.getMethod("applyTransaction", transaction).invoke(organizer.getConstructor().newInstance(), change);
        }
    }
    @Override public void destroy() { System.exit(0); }
}
