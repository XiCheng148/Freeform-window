package app.freeformwindow.sidebar;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.LinearLayout;

final class WindowChrome {
    interface Sink {
        void bounds(int id, int[] geometry, boolean settled);
        void control(String action);
    }
    private final Context context;
    private final WindowManager wm;
    private final Sink sink;
    private final View[] handles = new View[5];
    private final WindowManager.LayoutParams[] params = new WindowManager.LayoutParams[handles.length];
    private final int[] grips = {0, 3, 6, 9, 12};
    private int task = -1;
    private Rect frame;
    private boolean dragging;
    private boolean suppress;

    WindowChrome(Context context, WindowManager wm, Sink sink) {
        this.context = context;
        this.wm = wm;
        this.sink = sink;
    }

    boolean isDragging() { return dragging; }

    void setSuppressed(boolean value) {
        suppress = value;
        for (View h : handles) {
            if (h != null) h.setVisibility(value ? View.INVISIBLE : View.VISIBLE);
        }
    }

    void update(int[] info) {
        if (dragging) return;
        if (info == null || info.length != 5) { clear(); return; }
        Rect next = new Rect(info[1], info[2], info[3], info[4]);
        if (next.isEmpty()) { clear(); return; }
        if (task == info[0] && next.equals(frame)) return;
        task = info[0];
        frame = next;
        layout();
    }

    void clear() {
        task = -1;
        frame = null;
        dragging = false;
        for (int i=0; i < handles.length; i++) {
            if (handles[i] != null) wm.removeViewImmediate(handles[i]);
            handles[i] = null;
        }
    }

    int dp(int n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }

    Rect screen() {
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowMetrics metrics = wm.getCurrentWindowMetrics();
            Rect bounds = new Rect(metrics.getBounds());
            android.graphics.Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            bounds.set(bounds.left + insets.left, bounds.top + insets.top,
                    bounds.right - insets.right, bounds.bottom - insets.bottom);
            return bounds;
        }
        return new Rect(0, 0, context.getResources().getDisplayMetrics().widthPixels,
                context.getResources().getDisplayMetrics().heightPixels);
    }

    Rect workspace() {
        Rect safe = screen();
        int gutter = dp(16);
        safe.set(safe.left + gutter, safe.top + dp(32), safe.right - gutter, safe.bottom - gutter);
        return safe;
    }

    private void layout() {
        if (frame == null) return;
        Rect safe = screen();
        int grip = dp(16);
        int height = dp(28);
        int title = Math.min(frame.width(), dp(180));
        int titleTop = frame.top - height - dp(4);
        if (titleTop >= safe.top) {
            place(0, frame.centerX() - title / 2, titleTop, title, height, safe);
        } else if (handles[0] != null) {
            wm.removeViewImmediate(handles[0]);
            handles[0] = null;
        }
        placeCorner(1, frame.left - grip, frame.top - grip, grip, safe);
        placeCorner(2, frame.right, frame.top - grip, grip, safe);
        placeCorner(3, frame.left - grip, frame.bottom, grip, safe);
        placeCorner(4, frame.right, frame.bottom, grip, safe);
    }

    private void placeCorner(int i, int x, int y, int size, Rect safe) {
        if (safe.contains(x, y, x + size, y + size)) {
            place(i, x, y, size, size, safe);
        } else if (handles[i] != null) {
            wm.removeViewImmediate(handles[i]);
            handles[i] = null;
        }
    }

    private void place(int i, int x, int y, int width, int height, Rect safe) {
        x = Math.max(safe.left, Math.min(x, safe.right - width));
        y = Math.max(safe.top, Math.min(y, safe.bottom - height));
        if (handles[i] != null) {
            WindowManager.LayoutParams p = params[i];
            if (p.x == x && p.y == y && p.width == width && p.height == height) return;
            p.x = x; p.y = y; p.width = width; p.height = height;
            wm.updateViewLayout(handles[i], p);
            return;
        }
        View h = i == 0 ? caption() : corner(i);
        h.setVisibility(suppress ? View.INVISIBLE : View.VISIBLE);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= 30) p.setFitInsetsTypes(0);
        p.x = x; p.y = y;
        p.setTitle("Freeform window chrome " + i);
        try { wm.addView(h, p); }
        catch (RuntimeException ex) { return; }
        handles[i] = h; params[i] = p;
    }

    private LinearLayout caption() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(tint(0xef222b3d));
        TextView drag = label("⠿", "拖曳小窗", 18);
        drag.setOnTouchListener(new Drag(0));
        row.addView(drag, new LinearLayout.LayoutParams(0, -1, 1));
        addCaptionButton(row, "−", "最小化", "minimize");
        addCaptionButton(row, "□", "最大化", "maximize");
        addCaptionButton(row, "×", "關閉小窗", "close");
        return row;
    }

    private void addCaptionButton(LinearLayout row, String symbol, String description, String action) {
        TextView button = label(symbol, description, 17);
        if ("close".equals(action)) button.setTextColor(0xffffb5b5);
        button.setOnClickListener(v -> sink.control(action));
        row.addView(button, new LinearLayout.LayoutParams(dp(27), -1));
    }

    private View corner(int index) {
        View h = new View(context);
        h.setContentDescription("拖曳角落調整視窗大小");
        h.setOnTouchListener(new Drag(grips[index]));
        return h;
    }

    private TextView label(String text, String description, int size) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextColor(Color.WHITE);
        label.setTextSize(size);
        label.setGravity(Gravity.CENTER);
        label.setContentDescription(description);
        return label;
    }

    private GradientDrawable tint(int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(6));
        return bg;
    }

    private static int[] array(Rect r) { return new int[]{r.left,r.top,r.right,r.bottom}; }
    private final class Drag implements View.OnTouchListener {
        private final int grip;
        private int id, x, y;
        private Rect origin, safe;
        private boolean moved;
        Drag(int grip) { this.grip = grip; }
        @Override public boolean onTouch(View view, MotionEvent event) {
            int ax = Math.round(event.getRawX()), ay = Math.round(event.getRawY());
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (frame == null) return false;
                    id = task; x = ax; y = ay; origin = new Rect(frame); safe = workspace();
                    moved = false; dragging = true;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging) return false;
                    if (!moved && Math.hypot(ax-x, ay-y) < ViewConfiguration.get(context).getScaledTouchSlop()) return true;
                    moved = true;
                    move(ax, ay, false);
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragging && moved) move(ax, ay, true);
                    dragging = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    if (dragging && moved) {
                        int[] reset = NativeGeometry.transform(array(origin), array(safe), 0, 0,
                                grip, x, y, context.getResources().getDisplayMetrics().densityDpi, true);
                        sink.bounds(id, reset, true);
                    }
                    dragging = false;
                    return true;
                default:
                    return true;
            }
        }
        private void move(int ax, int ay, boolean settle) {
            int[] geometry = NativeGeometry.transform(array(origin), array(safe), ax-x, ay-y,
                    grip, ax, ay, context.getResources().getDisplayMetrics().densityDpi, settle);
            frame = new Rect(geometry[0],geometry[1],geometry[2],geometry[3]);
            layout();
            sink.bounds(id, geometry, settle);
        }
    }
}
