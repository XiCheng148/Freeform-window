package app.freeformwindow.sidebar;

import android.content.ComponentName;
import android.app.TaskInfo;
import android.util.Log;
import java.lang.reflect.Method;

public final class WindowLauncher extends ILauncher.Stub {
    private int activeDisplay = -1;
    private Object inputService;
    private Method inject, setDisplay;

    @Override public synchronized String openVirtual(int displayId, String name) {
        ComponentName component = name == null ? null : ComponentName.unflattenFromString(name);
        if (!validComponent(component) || displayId <= 0) return "無法辨識 App 或小窗";
        java.lang.Process process = null;
        try {
            if (!ownsDisplay(displayId)) return "此顯示不屬於 Freeform window";
            process = new ProcessBuilder("/system/bin/am", "start", "-W", "--user", "current",
                    "--display", Integer.toString(displayId), "--windowingMode", "1", "-f", "0x18000000",
                    "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
                    "-n", component.flattenToString()).redirectErrorStream(true).start();
            if (!process.waitFor(7, java.util.concurrent.TimeUnit.SECONDS)) return "小窗開啟逾時";
            if (process.exitValue() != 0) return "此 App 或系統不允許在小窗啟動";
            Tasks tasks = new Tasks();
            for (int i = 0; i < 8; i++) {
                for (Object item : (Iterable<?>) tasks.getTasks.invoke(tasks.service, 12, false, false, displayId)) {
                    TaskInfo task = (TaskInfo) item;
                    if ((Integer) TaskInfo.class.getField("displayId").get(task) == displayId &&
                            task.topActivity != null &&
                            component.getPackageName().equals(task.topActivity.getPackageName())) {
                        activeDisplay = displayId;
                        return "";
                    }
                }
                Thread.sleep(120);
            }
            return "這個 App 無法在獨立顯示上啟動";
        } catch (Exception ex) {
            Log.w("FreeformWindow", "Could not open app on its virtual display", ex);
            return "這個 App 無法使用小窗";
        } finally {
            if (process != null) process.destroyForcibly();
        }
    }

    private boolean ownsDisplay(int id) throws Exception {
        Class<?> global = Class.forName("android.hardware.display.DisplayManagerGlobal");
        Object instance = global.getMethod("getInstance").invoke(null);
        Object info = global.getMethod("getDisplayInfo", int.class).invoke(instance, id);
        return info != null && "app.freeformwindow.sidebar".equals(info.getClass().getField("ownerPackageName").get(info))
                && "Freeform window private display".equals(info.getClass().getField("name").get(info));
    }

    @Override public synchronized void forgetVirtual(int displayId) {
        if (displayId == activeDisplay) activeDisplay = -1;
    }

    @Override public synchronized void touchVirtual(int displayId, int action, float x, float y, long down, long time) {
        if (displayId <= 0 || displayId != activeDisplay || !Float.isFinite(x) || !Float.isFinite(y)
                || (action != 0 && action != 1 && action != 2 && action != 3)) return;
        android.view.MotionEvent event = android.view.MotionEvent.obtain(down, time, action, x, y, 0);
        try {
            if (inputService == null) {
                Class<?> manager = Class.forName("android.hardware.input.InputManagerGlobal");
                inputService = manager.getMethod("getInstance").invoke(null);
                inject = manager.getMethod("injectInputEvent", android.view.InputEvent.class, int.class);
                setDisplay = android.view.MotionEvent.class.getMethod("setDisplayId", int.class);
            }
            event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            setDisplay.invoke(event, displayId);
            inject.invoke(inputService, event, 0);
        } catch (Exception ex) {
            Log.w("FreeformWindow", "Virtual touch could not be sent", ex);
            activeDisplay = -1;
        } finally {
            event.recycle();
        }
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

        Tasks() throws Exception {}
    }

    @Override public void destroy() { System.exit(0); }
}
