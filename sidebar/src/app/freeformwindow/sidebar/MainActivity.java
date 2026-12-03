package app.freeformwindow.sidebar;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity {
    private TextView status;
    static final String PREF = "sidebar";
    private final Shizuku.OnBinderReceivedListener received = this::refresh;
    private final Shizuku.OnBinderDeadListener dead = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener result = (code, grant) -> {
        refresh();
        if (grant == PackageManager.PERMISSION_GRANTED && !authorized()) {
            Toast.makeText(this, "已允許。若仍顯示未就緒，請關閉並重新開啟 Freeform window。", Toast.LENGTH_LONG).show();
        }
    };

    static boolean authorized() {
        try { return Shizuku.pingBinder() && Shizuku.getVersion() >= 13 &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (RuntimeException ex) { return false; }
    }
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
        text(content, "點右側小標籤選擇 App，或將目前畫面縮成小窗。拖曳小窗標題列可移動，拖曳角落可調整大小。", 16, 0xffd0d6e4);
        status = text(content, "", 16, 0xffd0d6e4);
        button(content, "允許顯示在其他 App 上層", () -> {
            if (Settings.canDrawOverlays(this)) return;
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        });
        button(content, "授權 Shizuku", () -> {
            if (authorized()) return;
            try {
                if (Shizuku.pingBinder() && Shizuku.getVersion() >= 13) {
                    Shizuku.requestPermission(1);
                    return;
                }
            } catch (RuntimeException ignored) {}
            Toast.makeText(this, "請先開啟 Shizuku，並確認服務已執行（需 v13 以上）。", Toast.LENGTH_LONG).show();
        });
        button(content, "顯示側邊按鈕", this::enable);
        button(content, "隱藏側邊按鈕", () -> {
            stopService(new Intent(this, SidebarService.class));
            Toast.makeText(this, "已隱藏側邊按鈕", Toast.LENGTH_SHORT).show();
        });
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
    private void button(LinearLayout root, String label, Runnable click) {
        Button b = new Button(this);
        b.setAllCaps(false); b.setText(label); b.setOnClickListener(v -> click.run());
        root.addView(b, new LinearLayout.LayoutParams(-1, -2));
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
        status.setText("上層顯示：" + (Settings.canDrawOverlays(this) ? "已允許" : "未允許") +
                "　｜　Shizuku：" + (authorized() ? "已授權" : "未就緒"));
    }
    @Override protected void onResume() { super.onResume(); refresh(); }
    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(received);
        Shizuku.removeBinderDeadListener(dead);
        Shizuku.removeRequestPermissionResultListener(result);
        super.onDestroy();
    }
}
