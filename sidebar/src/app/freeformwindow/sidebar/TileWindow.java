package app.freeformwindow.sidebar;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicInteger;

/** One tile of the workspace: an app's private display drawn into a view of the activity. */
final class TileWindow {
    private static final long OPEN_TRANSITION_MS = 360;
    private static final int ACCENT = 0xffb6cbff;
    private static final AtomicInteger NEXT_REQUEST = new AtomicInteger();

    interface Host {
        void start(int request, Surface surface, int width, int height, int dpi, String app);
        void resize(int request, int width, int height, int dpi);
        void touch(int request, int action, float x, float y, long down, long time);
        void selected(TileWindow window);
        /** The private display of {@code request} is gone. */
        void released(int request);
        /** The tile has been closed and taken off the screen. */
        void dismissed(TileWindow window);
        void error(String message);
        /** The area all tiles share, in the coordinates {@link #place} uses. */
        Rect area();
        /** The main window's bounds: every tile's display keeps this size, wherever the tile is. */
        Rect mainCell();
    }

    final String component, packageName;
    final CharSequence label;
    private final Context context;
    private final Host host;
    private final FrameLayout root;
    private final TextureView content;
    private final View placeholder, border;
    private final Rect frame = new Rect();
    private Surface surface;
    private int requestId, bufferW, bufferH;
    /** The orientation the app asks for, an ActivityInfo.SCREEN_ORIENTATION_* value. */
    private int want;
    private boolean displayReady, closing, closed, touchDown;
    private long lastMove;

    TileWindow(Context context, Host host, String component, String packageName,
               CharSequence label, Drawable icon, int orientation) {
        this.context = context;
        this.want = orientation;
        this.host = host;
        this.component = component;
        this.packageName = packageName;
        this.label = label;
        float radius = dp(10);

        root = new FrameLayout(context);
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(0xff1a2130);
        fill.setCornerRadius(radius);
        root.setBackground(fill);
        root.setClipToOutline(true);

        content = new TextureView(context);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));

        // 確認 App 已在獨立顯示上畫出來之前，用不透明的載入畫面蓋住，避免閃一下空白。
        LinearLayout loading = new LinearLayout(context);
        loading.setBackgroundColor(0xff1a2130);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        ImageView image = new ImageView(context);
        if (icon != null) image.setImageDrawable(icon);
        loading.addView(image, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView name = new TextView(context);
        name.setText(label);
        name.setTextColor(0xffd0d6e4);
        name.setTextSize(13);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(dp(8), dp(8), dp(8), 0);
        loading.addView(name, new LinearLayout.LayoutParams(-1, -2));
        loading.setOnClickListener(v -> host.selected(this));
        placeholder = loading;
        root.addView(placeholder, new FrameLayout.LayoutParams(-1, -1));

        border = new View(context);
        GradientDrawable ring = new GradientDrawable();
        ring.setColor(0);
        ring.setCornerRadius(radius);
        ring.setStroke(dp(2), ACCENT);
        border.setBackground(ring);
        border.setVisibility(View.GONE);
        root.addView(border, new FrameLayout.LayoutParams(-1, -1));

        content.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
                startDisplay(texture);
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) {
                // TextureView 換大小時會把緩衝區重設成視圖大小；顯示仍是主窗尺寸，
                // 不改回來的話側槽只畫得出左上角。改回顯示尺寸，由 TextureView 縮放到格子裡。
                if (bufferW > 0 && bufferH > 0) texture.setDefaultBufferSize(bufferW, bufferH);
            }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                releaseDisplay();
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
        });
        content.setOnTouchListener(this::forward);
    }

    View view() { return root; }
    boolean exists() { return !closed; }
    int id() { return requestId > 0 ? requestId : -1; }

    void setSelected(boolean value) { border.setVisibility(value ? View.VISIBLE : View.GONE); }

    /** Moves the tile to {@code bounds} of the shared area and resizes its display to match. */
    void place(Rect bounds) {
        if (closed) return;
        frame.set(bounds);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(bounds.width(), bounds.height());
        params.leftMargin = bounds.left;
        params.topMargin = bounds.top;
        root.setLayoutParams(params);
        fitContent();
        if (requestId == 0 && content.isAvailable()) startDisplay(content.getSurfaceTexture());
        else settleDisplay();
    }

    private void startDisplay(SurfaceTexture texture) {
        if (closed || closing || requestId > 0 || frame.isEmpty() || texture == null) return;
        try {
            bufferW = displayWidth();
            bufferH = displayHeight();
            texture.setDefaultBufferSize(bufferW, bufferH);
            surface = new Surface(texture);
            requestId = NEXT_REQUEST.incrementAndGet();
            host.start(requestId, surface, bufferW, bufferH, fitDpi(), component);
        } catch (RuntimeException ex) {
            host.error(context.getString(R.string.ui_this_system_could_not_create_a_window));
            close();
        }
    }

    private boolean forward(View view, MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) host.selected(this);
        if (!displayReady) return true;
        if (action == MotionEvent.ACTION_DOWN) {
            touchDown = true;
            lastMove = 0;
        } else if (!touchDown) {
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) return true;
        if (action == MotionEvent.ACTION_MOVE) {
            if (event.getEventTime() - lastMove < 16) return true;
            lastMove = event.getEventTime();
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touchDown = false;
        float x = event.getX() * bufferW / Math.max(1, view.getWidth());
        float y = event.getY() * bufferH / Math.max(1, view.getHeight());
        host.touch(id(), action, x, y, event.getDownTime(), event.getEventTime());
        return true;
    }

    void close() {
        if (closed || closing) return;
        closing = true;
        cancelTouch();
        releaseDisplay();
        ViewGroup parent = (ViewGroup) root.getParent();
        if (parent != null) parent.removeView(root);
        closed = true;
        closing = false;
        host.dismissed(this);
    }

    private void releaseDisplay() {
        int old = requestId;
        requestId = 0;
        displayReady = false;
        if (old > 0) host.released(old);
        if (surface != null) { surface.release(); surface = null; }
    }

    private void cancelTouch() {
        if (touchDown && id() > 0) {
            long now = SystemClock.uptimeMillis();
            host.touch(id(), MotionEvent.ACTION_CANCEL, 0, 0, now, now);
        }
        touchDown = false;
    }

    void ready(int request) {
        if (request != requestId || closed) return;
        displayReady = true;
        settleDisplay();
        // 沿用最近使用的工作時，系統會先回報工作已移入，再完成跨顯示轉場；等轉場結束再露出畫面。
        root.postDelayed(() -> {
            if (request != requestId || closed || !displayReady) return;
            placeholder.setVisibility(View.GONE);
        }, OPEN_TRANSITION_MS);
    }

    private void settleDisplay() {
        if (!displayReady || frame.isEmpty() || content.getSurfaceTexture() == null) return;
        int w = displayWidth(), h = displayHeight();
        if (w == bufferW && h == bufferH) return;
        try {
            content.getSurfaceTexture().setDefaultBufferSize(w, h);
            host.resize(requestId, w, h, fitDpi());
            bufferW = w;
            bufferH = h;
        } catch (RuntimeException ex) {
            host.error(context.getString(R.string.ui_the_system_rejected_the_new_window_size));
        }
    }

    /**
     * The phone's density scaled down with the tile. Every tile has the phone's shape, so the app
     * sees the same screen in dp as it does full screen and lays out exactly the same, only smaller.
     */
    private int fitDpi() {
        int dpi = context.getResources().getDisplayMetrics().densityDpi;
        int phone = phoneLongSide();
        if (frame.isEmpty() || phone <= 0) return dpi;
        int side = Math.max(displayWidth(), displayHeight());
        return Math.max(60, Math.min(dpi, Math.round((float) dpi * side / phone)));
    }

    private int phoneLongSide() {
        android.view.WindowManager wm = context.getSystemService(android.view.WindowManager.class);
        if (wm == null) return 0;
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            Rect bounds = wm.getMaximumWindowMetrics().getBounds();
            return Math.max(bounds.width(), bounds.height());
        }
        android.graphics.Point size = new android.graphics.Point();
        wm.getDefaultDisplay().getRealSize(size);
        return Math.max(size.x, size.y);
    }

    /** How far the content is turned clockwise so the app's orientation fits the cell. */
    private int rotation() {
        boolean portraitCell = frame.height() >= frame.width();
        switch (want) {
            case ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:
            case ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:
            case ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE:
                return portraitCell ? 90 : 0;
            case ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE:
                return portraitCell ? 270 : 0;
            case ActivityInfo.SCREEN_ORIENTATION_PORTRAIT:
            case ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT:
            case ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT:
                return portraitCell ? 0 : 270;
            case ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT:
                return portraitCell ? 0 : 90;
            default:
                return 0;
        }
    }

    private boolean turned() { return rotation() != 0; }
    // 顯示固定用主窗的大小；換位置只縮放畫面，不改顯示尺寸，App 不會收到設定變更而卡頓。
    private int displayWidth() { Rect b = base(); return turned() ? b.height() : b.width(); }
    private int displayHeight() { Rect b = base(); return turned() ? b.width() : b.height(); }
    private int viewWidth() { return turned() ? frame.height() : frame.width(); }
    private int viewHeight() { return turned() ? frame.width() : frame.height(); }

    private Rect base() {
        Rect b = host.mainCell();
        return b == null || b.isEmpty() ? frame : b;
    }

    /** The view is as large as the display; turned around its centre it exactly covers the cell. */
    private void fitContent() {
        if (frame.isEmpty()) return;
        content.setLayoutParams(new FrameLayout.LayoutParams(viewWidth(), viewHeight(), Gravity.CENTER));
        content.setRotation(rotation());
    }

    private int dp(int n) { return Math.round(n * context.getResources().getDisplayMetrics().density); }
    private static int[] array(Rect r) { return new int[]{r.left, r.top, r.right, r.bottom}; }
}
