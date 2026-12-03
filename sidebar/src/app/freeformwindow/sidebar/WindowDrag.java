package app.freeformwindow.sidebar;

import android.graphics.Rect;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Tracks one finger in display coordinates, independently of the moving overlay.
 * Live updates follow the finger; snapping and scaling the app buffer happen on release.
 */
final class WindowDrag implements View.OnTouchListener {
    enum Phase { LIVE, RELEASE, CANCEL }

    interface Target {
        Rect frame();
        Rect workspace();
        boolean begin(WindowDrag gesture);
        void update(int[] bounds, Phase phase);
        void end(WindowDrag gesture);
    }

    private final int grip;
    private final Target target;
    private int pointer = MotionEvent.INVALID_POINTER_ID;
    private int density;
    private Rect origin, workArea;
    private int[] preview;
    private float startX, startY;
    private int lastDx, lastDy;
    private boolean moved;

    WindowDrag(int grip, Target target) {
        this.grip = grip;
        this.target = target;
    }

    @Override public boolean onTouch(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (pointer != MotionEvent.INVALID_POINTER_ID) abort();
                Rect frame = target.frame();
                Rect safe = target.workspace();
                if (frame == null || frame.isEmpty() || safe.isEmpty() || !target.begin(this)) return false;
                pointer = event.getPointerId(0);
                origin = new Rect(frame);
                workArea = new Rect(safe);
                preview = rectArray(origin);
                density = view.getResources().getDisplayMetrics().densityDpi;
                startX = event.getRawX();
                startY = event.getRawY();
                lastDx = lastDy = 0;
                moved = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pointer == MotionEvent.INVALID_POINTER_ID) return true;
                int index = event.findPointerIndex(pointer);
                if (index < 0) { cancel(); return true; }
                float x = rawX(event, index), y = rawY(event, index);
                if (!moved && Math.hypot(x - startX, y - startY)
                        < ViewConfiguration.get(view.getContext()).getScaledTouchSlop()) return true;
                moved = true;
                update(x, y, Phase.LIVE);
                return true;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                if (pointer == MotionEvent.INVALID_POINTER_ID) return true;
                int up = event.getActionIndex();
                if (event.getPointerId(up) == pointer) {
                    if (moved) update(rawX(event, up), rawY(event, up), Phase.RELEASE);
                    abort();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancel();
                return true;
            default:
                return pointer != MotionEvent.INVALID_POINTER_ID;
        }
    }

    private void update(float x, float y, Phase phase) {
        int dx = Math.round(x - startX), dy = Math.round(y - startY);
        int[] frame = preview.length == 4 ? preview :
                new int[]{preview[0], preview[1], preview[2], preview[3]};
        preview = NativeGeometry.transform(frame, rectArray(workArea), dx-lastDx, dy-lastDy,
                grip, Math.round(x), Math.round(y), density, phase == Phase.RELEASE);
        lastDx = dx;
        lastDy = dy;
        target.update(preview, phase);
    }

    private void cancel() {
        if (pointer == MotionEvent.INVALID_POINTER_ID) return;
        if (moved) target.update(new int[]{origin.left, origin.top, origin.right, origin.bottom, density}, Phase.CANCEL);
        abort();
    }

    /** Stops an obsolete gesture, e.g. when its window is removed or the display rotates. */
    void abort() {
        if (pointer == MotionEvent.INVALID_POINTER_ID) return;
        pointer = MotionEvent.INVALID_POINTER_ID;
        target.end(this);
    }

    private static int[] rectArray(Rect r) {
        return new int[]{r.left, r.top, r.right, r.bottom};
    }

    private static float rawX(MotionEvent e, int index) {
        return Build.VERSION.SDK_INT >= 29 ? e.getRawX(index) : e.getRawX() + (e.getX(index) - e.getX());
    }

    private static float rawY(MotionEvent e, int index) {
        return Build.VERSION.SDK_INT >= 29 ? e.getRawY(index) : e.getRawY() + (e.getY(index) - e.getY());
    }
}
