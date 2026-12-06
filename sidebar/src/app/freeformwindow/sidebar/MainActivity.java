package app.freeformwindow.sidebar;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
        CONNECTING(R.string.ui_connecting), OFFLINE(R.string.ui_disconnected), INCOMPATIBLE(R.string.ui_version_too_old),
        REQUIRED(R.string.ui_not_authorized), OUT_OF_SYNC(R.string.ui_granted_but_not_confirmed_by_the_service),
        GRANTED(R.string.ui_authorized), ERROR(R.string.ui_could_not_verify_authorization);
        final int label;
        Access(int label) { this.label = label; }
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
            else notice(getString(R.string.ui_shizuku_has_not_confirmed_authorization_check_freeform_window_in_shizuku_s_authorized_apps));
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
            notice(getString(R.string.ui_shizuku_authorization_was_not_granted_check_the_authorized_apps_list_in_shizuku));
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
    static boolean requiresWirelessDebugging() {
        if (Build.VERSION.SDK_INT != 33) return false;
        try { return Shizuku.pingBinder() && Shizuku.getUid() == 0; }
        catch (RuntimeException ex) { return false; }
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xff141923);
        getWindow().setNavigationBarColor(0xff141923);
        ScrollView scroll = new ScrollView(this);
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24),dp(32),dp(24),dp(24));
        scroll.setFillViewport(true);
        content.setBackgroundColor(0xff141923);
        scroll.addView(content);
        setContentView(scroll);
        text(content, "FREEFORM WINDOW", 13, 0xffb6cbff).setLetterSpacing(0.14f);
        text(content, getString(R.string.ui_floating_windows), 34, Color.WHITE).setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout controls = section(content);
        text(controls, getString(R.string.ui_window_controls), 20, Color.WHITE);
        text(controls, getString(R.string.ui_tap_on_the_right_to_choose_an_app_drag_the_title_bar_to_move_drag_the_edges_to_resize), 15, 0xffd0d6e4);
        Button show = button(controls, getString(R.string.ui_show_sidebar), this::enable);
        show.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffb6cbff));
        show.setTextColor(0xff15274b);
        button(controls, getString(R.string.ui_hide_sidebar), () -> {
            stopService(new Intent(this, SidebarService.class));
            Toast.makeText(this, getString(R.string.ui_sidebar_hidden), Toast.LENGTH_SHORT).show();
        });
        LinearLayout permissions = section(content);
        text(permissions, getString(R.string.ui_permissions_connection), 20, Color.WHITE);
        status = text(permissions, "", 15, 0xffd0d6e4);
        button(permissions, getString(R.string.ui_allow_display_over_other_apps), () -> {
            if (Settings.canDrawOverlays(this)) return;
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
        });
        shizukuButton = button(permissions, getString(R.string.ui_authorize_shizuku), this::requestShizuku);
        LinearLayout release = section(content);
        text(release, getString(R.string.ui_updates), 20, Color.WHITE);
        updates = new AppUpdates(this);
        updates.attach(button(release, getString(R.string.ui_check_for_updates), updates::action));
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(result);
    }
    private LinearLayout section(LinearLayout root) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(16), dp(18), dp(14));
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(0xff202738);
        surface.setCornerRadius(dp(20));
        panel.setBackground(surface);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        root.addView(panel, params);
        return panel;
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
            Toast.makeText(this, getString(R.string.ui_allow_overlays_and_authorize_shizuku_first), Toast.LENGTH_LONG).show();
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
        status.setText(getString(R.string.ui_display_over_other_apps) + (Settings.canDrawOverlays(this) ? getString(R.string.ui_allowed) : getString(R.string.ui_not_allowed)) +
                "\nShizuku: " + getString(state.label) + (state == Access.GRANTED && requiresWirelessDebugging() ? "\n" + getString(R.string.ui_android13_use_wireless_shizuku) : ""));
        shizukuButton.setEnabled(state != Access.CONNECTING && !requesting);
    }
    private void requestShizuku() {
        Access state = access();
        if (state == Access.GRANTED || requesting) return;
        if (state != Access.REQUIRED) {
            notice(getString(R.string.ui_start_shizuku_and_make_sure_it_is_running_v13_or_newer));
            return;
        }
        try {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                notice(getString(R.string.ui_enable_freeform_window_in_shizuku_s_authorized_apps));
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
            notice(getString(R.string.ui_could_not_request_shizuku_authorization_check_that_the_service_is_running));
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
