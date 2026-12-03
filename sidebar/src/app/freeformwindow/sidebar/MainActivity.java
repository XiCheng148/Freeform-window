package app.freeformwindow.sidebar;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import android.widget.*;
import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity {
    private TextView status;
    private Button shizukuButton;
    private AppUpdates updates;
    static final String PREF = "sidebar";
    private static final String SHIZUKU_PERMISSION = "moe.shizuku.manager.permission.API_V23";
    private static final int SHIZUKU_REQUEST = 1;
    private static final int RETRY_LIMIT = 6;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int remainingChecks;
    private int reconnectChecks;
    private boolean requesting;
    private final Runnable requestTimeout = () -> { requesting = false; refresh(); };
    private enum Access {
        CONNECTING("正在確認連線"), OFFLINE("未連線"), INCOMPATIBLE("版本過舊"),
        REQUIRED("尚未授權"), OUT_OF_SYNC("已授權，但服務尚未確認"),
        GRANTED("已授權"), ERROR("無法確認授權");
        final String label;
        Access(String label) { this.label = label; }
    }
    private final Runnable reconnect = new Runnable() {
        @Override public void run() {
            if (reconnectChecks > 0) --reconnectChecks;
            refresh();
        }
    };
    private final Runnable verifyGrant = new Runnable() {
        @Override public void run() {
            refresh();
            if (authorized()) return;
            if (--remainingChecks > 0) main.postDelayed(this, 250);
            else notice("Shizuku 尚未確認授權。請到 Shizuku 的「已授權的應用程式」確認 Freeform window 是否已開啟。");
        }
    };
    private final Shizuku.OnBinderReceivedListener received = this::refresh;
    private final Shizuku.OnBinderDeadListener dead = () -> {
        requesting = false;
        main.removeCallbacks(requestTimeout);
        main.removeCallbacks(verifyGrant);
        refresh();
    };
    private final Shizuku.OnRequestPermissionResultListener result = (code, grant) -> {
        if (code != SHIZUKU_REQUEST) return;
        requesting = false;
        main.removeCallbacks(requestTimeout);
        refresh();
        if (grant == PackageManager.PERMISSION_GRANTED) {
            main.removeCallbacks(verifyGrant);
            remainingChecks = RETRY_LIMIT;
            main.post(verifyGrant);
        } else {
            notice("未取得 Shizuku 授權。可在 Shizuku 的「已授權的應用程式」中確認。");
        }
    };

    private static Access access() {
        try {
            if (!Shizuku.pingBinder()) return Access.OFFLINE;
            if (Shizuku.getVersion() < 13) return Access.INCOMPATIBLE;
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                    ? Access.GRANTED : Access.REQUIRED;
        } catch (RuntimeException ex) {
            Log.w("FreeformWindow", "Cannot query Shizuku authorization", ex);
            return Access.ERROR;
        }
    }
    static boolean authorized() { return access() == Access.GRANTED; }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xff141923);
        getWindow().setNavigationBarColor(0xff141923);
        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24),dp(32),dp(24),dp(24));
        scroll.setFillViewport(true);
        content.setBackgroundColor(0xff141923);
        scroll.addView(content);
        setContentView(scroll);
        text(content, "Freeform window", 31, Color.WHITE);
        text(content, "側邊小窗", 22, 0xffb6cbff);
        text(content, "點右側小標籤選擇 App。拖曳小窗上方的六點可移動，拖曳外側的邊或角落可調整大小。", 16, 0xffd0d6e4);
        status = text(content, "", 16, 0xffd0d6e4);
        button(content, "允許顯示在其他 App 上層", () -> {
            if (Settings.canDrawOverlays(this)) return;
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        });
        shizukuButton = button(content, "授權 Shizuku", this::requestShizuku);
        button(content, "顯示側邊按鈕", this::enable);
        button(content, "隱藏側邊按鈕", () -> {
            stopService(new Intent(this, SidebarService.class));
            Toast.makeText(this, "已隱藏側邊按鈕", Toast.LENGTH_SHORT).show();
        });
        updates = new AppUpdates(this);
        updates.attach(button(content, "檢查更新", updates::action));
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(result);
    }
    private TextView text(LinearLayout root, String s, int size, int color) {
        TextView v = new TextView(this);
        v.setText(s); v.setTextSize(size); v.setTextColor(color);
        v.setPadding(0, 0, 0, dp(13)); root.addView(v);
        return v;
    }
    private Button button(LinearLayout root, String label, Runnable click) {
        Button b = new Button(this);
        b.setAllCaps(false); b.setText(label); b.setOnClickListener(v -> click.run());
        root.addView(b, new LinearLayout.LayoutParams(-1, -2));
        return b;
    }
    private void enable() {
        if (!Settings.canDrawOverlays(this) || !authorized()) {
            Toast.makeText(this, "請先完成上層顯示與 Shizuku 授權。", Toast.LENGTH_LONG).show();
            return;
        }
        startForegroundService(new Intent(this, SidebarService.class));
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
    }
    private void refresh() {
        if (status == null) return;
        Access state = access();
        if (state == Access.REQUIRED && checkSelfPermission(SHIZUKU_PERMISSION) == PackageManager.PERMISSION_GRANTED) {
            // 系統仍記得授權，但必須以目前連線的 Shizuku 服務結果為準。
            state = Access.OUT_OF_SYNC;
        }
        main.removeCallbacks(reconnect);
        if (reconnectChecks > 0 && (state == Access.OFFLINE || state == Access.OUT_OF_SYNC || state == Access.ERROR)) {
            state = Access.CONNECTING;
            main.postDelayed(reconnect, 250);
        }
        status.setText("上層顯示：" + (Settings.canDrawOverlays(this) ? "已允許" : "未允許") +
                "　｜　Shizuku：" + state.label);
        shizukuButton.setEnabled(state != Access.CONNECTING && !requesting);
    }
    private void requestShizuku() {
        Access state = access();
        if (state == Access.GRANTED || requesting) return;
        if (state != Access.REQUIRED) {
            notice("請先開啟 Shizuku 並確認服務正在執行（需 v13 以上）。");
            return;
        }
        try {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                notice("請到 Shizuku 的「已授權的應用程式」開啟 Freeform window 的授權。");
                return;
            }
            requesting = true;
            shizukuButton.setEnabled(false);
            Shizuku.requestPermission(SHIZUKU_REQUEST);
            main.postDelayed(requestTimeout, 10000);
        } catch (RuntimeException ex) {
            requesting = false;
            refresh();
            Log.w("FreeformWindow", "Cannot request Shizuku authorization", ex);
            notice("無法向 Shizuku 送出授權請求，請確認服務正在執行。");
        }
    }
    private void notice(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    @Override protected void onResume() {
        super.onResume();
        reconnectChecks = RETRY_LIMIT;
        refresh();
        updates.resume();
    }
    @Override protected void onPause() {
        updates.pause();
        reconnectChecks = 0;
        main.removeCallbacks(reconnect);
        super.onPause();
    }
    @Override protected void onDestroy() {
        updates.destroy();
        main.removeCallbacksAndMessages(null);
        Shizuku.removeBinderReceivedListener(received);
        Shizuku.removeBinderDeadListener(dead);
        Shizuku.removeRequestPermissionResultListener(result);
        super.onDestroy();
    }
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        updates.activityResult(requestCode);
    }
}
