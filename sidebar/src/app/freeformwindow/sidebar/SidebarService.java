package app.freeformwindow.sidebar;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

public final class SidebarService extends Service {
    private static final String STOP = "app.freeformwindow.sidebar.STOP";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WindowManager wm;
    private LinearLayout panel, controls;
    private TextView tab;
    private ListView apps;
    private boolean picking;
    private WindowChrome chrome;
    private final Runnable pollFrame = this::poll;
    private final Runnable sendBounds = this::flushBounds;
    private boolean moving, boundsScheduled;
    private int adaptedTask = -1;
    private Bounds nextBounds;
    private static final class Bounds {
        final int id;
        final int[] geometry;
        final boolean settled;
        Bounds(int id, int[] geometry, boolean settled) {
            this.id = id; this.geometry = geometry; this.settled = settled;
        }
    }
    private WindowManager.LayoutParams position;
    private ILauncher launcher;
    private String pending;
    private boolean bound, busy, closed;
    private Shizuku.UserServiceArgs args;
    private final Runnable timeout = () -> { pending = null; disconnect(); note("無法連線到 Shizuku，請確認服務是否仍在執行。"); };
    private final Shizuku.OnBinderDeadListener dead = () -> {
        main.removeCallbacks(timeout);
        pending = null;
        launcher = null;
        bound = false;
        chrome.clear();
    };
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (closed || !bound) return;
            main.removeCallbacks(timeout);
            launcher = ILauncher.Stub.asInterface(binder);
            if (pending != null) {
                String action = pending;
                pending = null;
                if (!"inspect".equals(action)) dispatch(action);
            }
            poll();
        }
        @Override public void onServiceDisconnected(ComponentName name) { launcher = null; }
    };
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onCreate() {
        super.onCreate();
        wm = getSystemService(WindowManager.class);
        chrome = new WindowChrome(this, wm, new WindowChrome.Sink() {
            @Override public void bounds(int id, int[] geometry, boolean settled) {
                requestBounds(id, geometry, settled);
            }
            @Override public void control(String action) { launch(action); }
        });
        args = new Shizuku.UserServiceArgs(new ComponentName(this, WindowLauncher.class))
            .processNameSuffix("window").daemon(false).version(4);
        Shizuku.addBinderDeadListener(dead);
    }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || STOP.equals(intent.getAction()) || !Settings.canDrawOverlays(this)) {
            stopSelf(); return START_NOT_STICKY;
        }
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("sidebar", "側邊小窗", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, SidebarService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        startForeground(4, new Notification.Builder(this, "sidebar")
            .setSmallIcon(R.drawable.ic_window).setContentTitle("側邊小窗已啟用")
            .setContentText("可拖曳側邊按鈕調整位置").setContentIntent(open)
            .addAction(new Notification.Action.Builder(null, "隱藏", stop).build()).setOngoing(true).build());
        if (panel == null) {
            showHandle();
            if (MainActivity.authorized()) launch("inspect");
        }
        return START_NOT_STICKY;
    }
    private static final int AUTO_HIDE_MS = 4500;
    private final Runnable autoHide = () -> setExpanded(false);
    private int anchorY;
    private boolean expanded;

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private void showHandle() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(background(0xff222b3d));
        tab = new TextView(this);
        tab.setTextColor(0xffdbe5ff);
        tab.setGravity(Gravity.CENTER);
        tab.setTextSize(21);
        tab.setClickable(true);
        panel.addView(tab, new LinearLayout.LayoutParams(-1, dp(48)));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(6), 0, dp(6), dp(6));
        panel.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        addControl("開啟 App ›", "apps");
        addControl("縮成小窗", "shrink");
        addControl("最小化", "minimize");
        addControl("最大化", "maximize");
        addControl("還原最小化", "restore");
        addControl("關閉小窗", "close");
        apps = new ListView(this);
        apps.setVisibility(View.GONE);
        apps.setDividerHeight(0);
        apps.setOnTouchListener((v,e) -> { scheduleHide(); return false; });
        panel.addView(apps, new LinearLayout.LayoutParams(-1, dp(268)));

        position = new WindowManager.LayoutParams(dp(26), -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        position.gravity = Gravity.RIGHT | Gravity.TOP;
        anchorY = getSharedPreferences(MainActivity.PREF, MODE_PRIVATE).getInt("edgeY", dp(220));
        tab.setOnClickListener(v -> { if (picking) setPicker(false); else setExpanded(!expanded); });
        tab.setOnTouchListener(new View.OnTouchListener() {
            private float start;
            private int initial;
            private boolean dragging;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        start = e.getRawY(); initial = anchorY; dragging = false;
                        main.removeCallbacks(autoHide);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int delta = Math.round(e.getRawY() - start);
                        if (!dragging && Math.abs(delta) < ViewConfiguration.get(SidebarService.this).getScaledTouchSlop()) return true;
                        dragging = true;
                        anchorY = Math.max(0, Math.min(initial + delta, maxY(false)));
                        updatePosition();
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragging) getSharedPreferences(MainActivity.PREF, MODE_PRIVATE).edit().putInt("edgeY", anchorY).apply();
                        else if (e.getActionMasked() == MotionEvent.ACTION_UP) v.performClick();
                        scheduleHide();
                        return true;
                    default: return true;
                }
            }
        });
        setExpanded(false);
        try { wm.addView(panel, position); }
        catch (RuntimeException ex) { panel = null; note("無法顯示側邊按鈕，請確認上層顯示權限。"); stopSelf(); }
    }
    private GradientDrawable background(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadii(new float[]{dp(14),dp(14),0,0,0,0,dp(14),dp(14)});
        return shape;
    }
    private void addControl(String label, String action) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextSize(15);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPadding(dp(14), 0, dp(8), 0);
        button.setTextColor("close".equals(action) ? 0xffffb5b5 : 0xffedf2ff);
        android.util.TypedValue ripple = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            button.setBackgroundResource(ripple.resourceId);
        }
        controls.addView(button, new LinearLayout.LayoutParams(-1, dp(44)));
        button.setOnClickListener(v -> {
            if ("apps".equals(action)) { showApps(); return; }
            setExpanded(false);
            launch(action);
        });
    }
    private void scheduleHide() {
        main.removeCallbacks(autoHide);
        if (expanded) main.postDelayed(autoHide, AUTO_HIDE_MS);
    }
    private void setExpanded(boolean value) {
        if (panel == null) return;
        expanded = value;
        picking = false;
        apps.setVisibility(View.GONE);
        chrome.setSuppressed(value);
        tab.setText(value ? "視窗控制 ›" : "‹");
        tab.setTextSize(value ? 16 : 21);
        tab.setContentDescription(value ? "收合視窗控制" : "展開視窗控制");
        controls.setVisibility(value ? View.VISIBLE : View.GONE);
        position.width = dp(value ? 194 : 26);
        updatePosition();
        scheduleHide();
    }
    private int maxY(boolean menu) {
        int height = Build.VERSION.SDK_INT >= 30 ? wm.getCurrentWindowMetrics().getBounds().height()
            : getResources().getDisplayMetrics().heightPixels;
        return Math.max(0, height - dp(menu ? 370 : 100));
    }
    private void updatePosition() {
        position.y = Math.max(0, Math.min(anchorY, maxY(expanded)));
        if (panel.isAttachedToWindow()) wm.updateViewLayout(panel, position);
    }
    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        if (panel != null) updatePosition();
    }
    private void showApps() {
        scheduleHide();
        if (apps.getVisibility() == View.VISIBLE) { setPicker(false); return; }
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        java.util.List<android.content.pm.ResolveInfo> candidates =
                getPackageManager().queryIntentActivities(intent, 0);
        java.util.List<android.util.Pair<String,String>> entries = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (android.content.pm.ResolveInfo info : candidates) {
            android.content.pm.ActivityInfo activity = info.activityInfo;
            if (activity == null || activity.packageName.equals(getPackageName()) ||
                    !seen.add(activity.packageName)) continue;
            entries.add(android.util.Pair.create(info.loadLabel(getPackageManager()).toString(),
                    new ComponentName(activity.packageName, activity.name).flattenToString()));
        }
        java.text.Collator collator = java.text.Collator.getInstance(java.util.Locale.TAIWAN);
        entries.sort((a,b) -> collator.compare(a.first,b.first));
        if (entries.isEmpty()) { note("找不到可開啟的 App"); return; }
        java.util.List<String> labels = new java.util.ArrayList<>();
        for (android.util.Pair<String,String> entry : entries) labels.add(entry.first);
        apps.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @Override public View getView(int position, View view, ViewGroup parent) {
                TextView row = (TextView) super.getView(position, view, parent);
                row.setTextColor(0xffedf2ff);
                row.setTextSize(16);
                row.setSingleLine(true);
                row.setEllipsize(android.text.TextUtils.TruncateAt.END);
                return row;
            }
        });
        apps.setOnItemClickListener((parent, view, index, id) -> {
            setExpanded(false);
            launch("open:" + entries.get(index).second);
        });
        setPicker(true);
    }

    private void setPicker(boolean value) {
        picking = value;
        apps.setVisibility(value ? View.VISIBLE : View.GONE);
        controls.setVisibility(value ? View.GONE : (expanded ? View.VISIBLE : View.GONE));
        tab.setText(value ? "‹  視窗控制" : (expanded ? "視窗控制 ›" : "‹"));
        updatePosition();
        scheduleHide();
    }

    private void poll() {
        if (closed) return;
        main.removeCallbacks(pollFrame);
        if (!busy && !moving && nextBounds == null && !chrome.isDragging()
                && launcher != null && launcher.asBinder().isBinderAlive()) {
            ILauncher remote = launcher;
            worker.execute(() -> {
                int[] frame = null;
                try { frame = remote.focusedFrame(); } catch (android.os.RemoteException ignored) {}
                final int[] current = frame;
                main.post(() -> {
                    if (closed || moving || nextBounds != null || chrome.isDragging() || busy) return;
                    chrome.update(current);
                    if (current == null) { adaptedTask = -1; return; }
                    if (adaptedTask != current[0]) {
                        adaptedTask = current[0];
                        Rect screen = chrome.screen();
                        int[] bounds = {current[1],current[2],current[3],current[4]};
                        int[] available = {screen.left, screen.top, screen.right, screen.bottom};
                        int[] fit = NativeGeometry.transform(bounds, available, 0, 0, 0,
                                screen.centerX(), screen.centerY(), getResources().getDisplayMetrics().densityDpi, true);
                        requestBounds(current[0], fit, true);
                    }
                });
            });
        }
        main.postDelayed(pollFrame, 650);
    }

    private void requestBounds(int id, int[] geometry, boolean settled) {
        nextBounds = new Bounds(id, geometry, settled);
        if (settled) adaptedTask = id;
        if (settled && boundsScheduled) {
            main.removeCallbacks(sendBounds);
            boundsScheduled = false;
        }
        scheduleBounds();
    }

    private void scheduleBounds() {
        if (moving || boundsScheduled || nextBounds == null) return;
        boundsScheduled = true;
        main.postDelayed(sendBounds, nextBounds.settled ? 0 : 60);
    }

    private void flushBounds() {
        boundsScheduled = false;
        if (moving || nextBounds == null || closed) return;
        Bounds request = nextBounds;
        nextBounds = null;
        ILauncher remote = launcher;
        if (remote == null || !remote.asBinder().isBinderAlive()) return;
        moving = true;
        worker.execute(() -> {
            String message;
            try { message = remote.applyBounds(request.id, request.geometry, request.settled); }
            catch (android.os.RemoteException ex) { message = "Shizuku 連線中斷"; }
            final String result = message;
            main.post(() -> {
                moving = false;
                if (closed) return;
                if (request.settled && !result.isEmpty()) note(result);
                if (nextBounds != null) scheduleBounds();
                else if (request.settled && !chrome.isDragging()) main.postDelayed(pollFrame, 180);
            });
        });
    }

    private void launch(String action) {
        if (pending != null || busy) return;
        if (!MainActivity.authorized()) { note("請先啟動 Shizuku 並授權 Freeform window"); return; }
        if (launcher != null && launcher.asBinder().isBinderAlive()) {
            if ("inspect".equals(action)) poll(); else dispatch(action);
            return;
        }
        pending = action;
        try {
            if (!bound) {
                bound = true;
                Shizuku.bindUserService(args, connection);
            }
            main.postDelayed(timeout, 6000);
        } catch (RuntimeException ex) { main.removeCallbacks(timeout); timeout.run(); }
    }
    private void dispatch(String action) {
        busy = true;
        ILauncher current = launcher;
        worker.execute(() -> {
            String message;
            try { message = action.startsWith("open:") ? current.open(action.substring(5)) : current.control(action); }
            catch (Exception ex) { message = "Shizuku 連線中斷，請重試。"; }
            final String feedback = message;
            main.post(() -> {
                busy = false;
                if (!closed) {
                    if (!feedback.isEmpty()) note(feedback);
                    poll();
                }
            });
        });
    }
    private void note(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
    private void disconnect() {
        launcher = null;
        if (!bound) return;
        bound = false;
        try { Shizuku.unbindUserService(args, connection, true); }
        catch (RuntimeException ignored) {}
    }
    @Override public void onDestroy() {
        closed = true;
        main.removeCallbacksAndMessages(null);
        Shizuku.removeBinderDeadListener(dead);
        disconnect();
        worker.shutdownNow();
        chrome.clear();
        if (panel != null) { wm.removeView(panel); panel = null; }
        super.onDestroy();
    }
}
