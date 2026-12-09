package app.freeformwindow.sidebar;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

/**
 * The workspace: one bar with the global controls on top, then a main window and a column of
 * slots that always stay where they are. Every app runs on its own private display.
 */
public final class WorkspaceActivity extends Activity {
    private static final int CELLS = WindowLauncher.MAX_WINDOWS;
    private static final int CANDIDATES = 8;
    /** How often the windows are checked while the workspace is on screen. */
    private static final int CHECK_MS = 1000;
    private static final int BACKGROUND = 0xff141923;
    private static final int SURFACE = 0xff1a2130;
    private static final int TEXT = 0xffedf2ff;
    private static final int MARK = 0x33b6cbff;
    /** The top bar never gets shorter than this; it takes whatever height the tiles leave. */
    private static final int MIN_BAR_DP = 56;
    /** From this height on, the recent apps get a row of their own below the buttons. */
    private static final int TWO_ROW_BAR_DP = 130;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    /** Index 0 is the main window, 1 to 3 the slots from top to bottom. */
    private final TileWindow[] cells = new TileWindow[CELLS];
    private final View[] blanks = new View[CELLS];
    private final Set<Integer> watched = new LinkedHashSet<>();
    private final Runnable checkPhysical = this::checkPhysical;
    private SharedPreferences prefs;
    private FrameLayout tiles, pickerLayer, inlineRow, appRow;
    private LinearLayout column, controls;
    private HorizontalScrollView scroll;
    private View divider;
    private boolean twoRows;
    /** Main window and slots inside {@link #tiles}, all shaped like the phone's screen. */
    private int[][] grid;
    private TextView closeButton, swapButton, selectedLabel;
    private LinearLayout candidates;
    private AppPicker picker;
    private TileWindow selected;
    private int pickTarget = -1;
    private boolean bound, busy, destroyed, foreground;
    private Request pending;
    private ILauncher launcher;
    private Shizuku.UserServiceArgs args;

    private static final class Request {
        final int id, width, height, dpi;
        final Surface surface;
        final String component;
        Request(int id, Surface surface, int width, int height, int dpi, String component) {
            this.id = id;
            this.surface = surface;
            this.width = width;
            this.height = height;
            this.dpi = dpi;
            this.component = component;
        }
    }

    private final Runnable timeout = () -> {
        Request request = pending;
        pending = null;
        disconnect();
        if (request != null) closeTile(request.id);
        note(getString(R.string.ui_could_not_connect_to_shizuku_check_that_it_is_running));
    };
    private final Shizuku.OnBinderDeadListener serviceDead = () -> {
        main.removeCallbacks(timeout);
        pending = null;
        launcher = null;
        bound = false;
        closeAll();
    };
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (destroyed || !bound) return;
            main.removeCallbacks(timeout);
            launcher = ILauncher.Stub.asInterface(binder);
            if (pending != null) {
                Request request = pending;
                pending = null;
                if (findTile(request.id) != null) dispatch(request);
            }
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            if (!destroyed) serviceDead.onBinderDead();
        }
    };

    private final TileWindow.Host host = new TileWindow.Host() {
        @Override public void start(int id, Surface surface, int width, int height, int dpi, String app) {
            startWindow(new Request(id, surface, width, height, dpi, app));
        }
        @Override public void resize(int id, int width, int height, int dpi) {
            ILauncher remote = launcher;
            if (remote == null) return;
            try { remote.resizeVirtual(id, width, height, dpi); }
            catch (RemoteException ignored) {}
        }
        @Override public void touch(int id, int action, float x, float y, long down, long time) {
            ILauncher remote = launcher;
            if (remote == null) return;
            try { remote.touchVirtual(id, action, x, y, down, time); }
            catch (RemoteException ignored) {}
        }
        @Override public void selected(TileWindow window) { select(window); }
        @Override public void released(int id) {
            watched.remove(id);
            if (watched.isEmpty()) main.removeCallbacks(checkPhysical);
            if (pending != null && pending.id == id) {
                pending = null;
                main.removeCallbacks(timeout);
                if (launcher == null) disconnect();
            }
            ILauncher remote = launcher;
            if (remote == null) return;
            try { remote.forgetVirtual(id); } catch (RemoteException ignored) {}
        }
        @Override public void dismissed(TileWindow window) { removeTile(window); }
        @Override public void error(String message) { note(message); }
        @Override public Rect area() { return new Rect(0, 0, tiles.getWidth(), tiles.getHeight()); }
        @Override public Rect mainCell() {
            return grid == null ? null : new Rect(grid[0][0], grid[0][1], grid[0][2], grid[0][3]);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(MainActivity.PREF, MODE_PRIVATE);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        args = new Shizuku.UserServiceArgs(new ComponentName(this, WindowLauncher.class))
                .processNameSuffix("window").daemon(false).version(25);
        Shizuku.addBinderDeadListener(serviceDead);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BACKGROUND);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(createBar(), new LinearLayout.LayoutParams(-1, 0, 1));
        tiles = new FrameLayout(this);
        for (int i = 0; i < CELLS; i++) {
            blanks[i] = blank(i);
            tiles.addView(blanks[i]);
        }
        column.addView(tiles, new LinearLayout.LayoutParams(-1, dp(1)));
        // 窗口高度由手機螢幕比例決定，頂欄吃掉剩下的空間；旋轉或內距改變時重算。
        column.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> column.post(this::fitTiles));
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));
        pickerLayer = createPicker();
        root.addView(pickerLayer, new FrameLayout.LayoutParams(-1, -1));
        int edge = dp(6);
        column.setPadding(edge, 0, edge, edge);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                column.setPadding(bars.left + edge, bars.top, bars.right + edge, bars.bottom + edge);
                pickerLayer.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
        refreshBar();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshCandidates();
        refreshBar();
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
        setPaused(false);
        main.removeCallbacks(checkPhysical);
        if (!watched.isEmpty()) main.post(checkPhysical);
    }

    @Override protected void onStop() {
        // 工作區看不見了：熄掉所有窗口的顯示，也停掉背景檢查，省電。窗口不會被關掉。
        foreground = false;
        main.removeCallbacks(checkPhysical);
        setPaused(true);
        super.onStop();
    }

    /** Runs on the worker so it stays in order with the window checks. */
    private void setPaused(boolean paused) {
        ILauncher remote = launcher;
        if (remote == null || destroyed || watched.isEmpty()) return;
        ArrayList<Integer> requests = new ArrayList<>(watched);
        worker.execute(() -> {
            for (int request : requests) {
                try { remote.pauseVirtual(request, paused); }
                catch (RemoteException ignored) { break; }
            }
        });
    }

    @Override public void onBackPressed() {
        if (pickerLayer.getVisibility() == View.VISIBLE) {
            closePicker();
            return;
        }
        // 返回鍵交給選中的窗口（沒選就給主窗）；App 退到底時這一格會自動關掉。
        TileWindow target = selected != null ? selected : cells[0];
        ILauncher remote = launcher;
        if (target != null && target.id() > 0 && remote != null) {
            try {
                remote.keyVirtual(target.id(), android.view.KeyEvent.KEYCODE_BACK);
                return;
            } catch (RemoteException ignored) {}
        }
        // 沒有開著的窗口：工作區退到背景。
        moveTaskToBack(true);
    }

    // ---- Top bar ----

    private View createBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        closeButton = barButton("×", R.string.ui_close_window, () -> { if (selected != null) selected.close(); });
        controls.addView(closeButton, new LinearLayout.LayoutParams(dp(44), -1));
        swapButton = barButton("⇄", R.string.ui_swap_with_main_window, this::swapSelected);
        controls.addView(swapButton, new LinearLayout.LayoutParams(dp(44), -1));
        selectedLabel = new TextView(this);
        selectedLabel.setTextColor(0xffd0d6e4);
        selectedLabel.setTextSize(13);
        selectedLabel.setSingleLine();
        selectedLabel.setEllipsize(TextUtils.TruncateAt.END);
        selectedLabel.setPadding(dp(4), 0, dp(8), 0);
        controls.addView(selectedLabel, new LinearLayout.LayoutParams(-2, -2));
        divider = new View(this);
        divider.setBackgroundColor(0x33ffffff);
        controls.addView(divider, new LinearLayout.LayoutParams(dp(1), dp(24)));
        inlineRow = new FrameLayout(this);
        controls.addView(inlineRow, new LinearLayout.LayoutParams(0, -1, 1));
        controls.addView(barButton("+", R.string.ui_open_app_list, () -> openPicker(-1)),
                new LinearLayout.LayoutParams(dp(44), -1));
        controls.addView(barButton("⚙", R.string.ui_settings,
                () -> startActivity(new Intent(this, MainActivity.class))),
                new LinearLayout.LayoutParams(dp(44), -1));
        bar.addView(controls, new LinearLayout.LayoutParams(-1, dp(MIN_BAR_DP)));
        appRow = new FrameLayout(this);
        bar.addView(appRow, new LinearLayout.LayoutParams(-1, 0, 1));
        scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        candidates = new LinearLayout(this);
        candidates.setGravity(Gravity.CENTER_VERTICAL);
        candidates.setPadding(dp(6), 0, dp(6), 0);
        scroll.addView(candidates, new FrameLayout.LayoutParams(-2, -1));
        arrangeBar(false);
        return bar;
    }

    /** One row while the bar is short; with room to spare the recent apps get their own row. */
    private void arrangeBar(boolean two) {
        if (scroll.getParent() != null && two == twoRows) return;
        twoRows = two;
        if (scroll.getParent() != null) ((ViewGroup) scroll.getParent()).removeView(scroll);
        (two ? appRow : inlineRow).addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        appRow.setVisibility(two ? View.VISIBLE : View.GONE);
        divider.setVisibility(two ? View.GONE : View.VISIBLE);
        selectedLabel.setMaxWidth(dp(two ? 220 : 96));
        refreshCandidates();
    }

    private TextView barButton(String glyph, int description, Runnable action) {
        TextView button = new TextView(this);
        button.setText(glyph);
        button.setTextSize(20);
        button.setTextColor(TEXT);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(getString(description));
        TypedValue ripple = new TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)) {
            button.setBackgroundResource(ripple.resourceId);
        }
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void refreshBar() {
        if (closeButton == null) return;
        look(closeButton, selected != null);
        // 互換只對側槽有意義：選中主窗或沒選時置灰。
        look(swapButton, indexOf(selected) > 0);
        selectedLabel.setText(selected == null ? "" : selected.label);
    }

    private static void look(View view, boolean enabled) {
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.3f);
    }

    /** The apps used most recently, one tap away; the ones already open are marked. */
    private void refreshCandidates() {
        if (candidates == null) return;
        candidates.removeAllViews();
        PackageManager packages = getPackageManager();
        int shown = 0;
        for (String pkg : prefs.getString(AppPicker.RECENTS, "").split("\n")) {
            if (shown >= CANDIDATES) break;
            if (pkg.isEmpty() || pkg.equals(getPackageName())) continue;
            Intent launch = packages.getLaunchIntentForPackage(pkg);
            ComponentName component = launch == null ? null : launch.getComponent();
            if (component == null) continue;
            Drawable icon;
            CharSequence label;
            try {
                icon = packages.getApplicationIcon(pkg);
                label = packages.getApplicationLabel(packages.getApplicationInfo(pkg, 0));
            } catch (PackageManager.NameNotFoundException ex) {
                continue;
            }
            String flat = component.flattenToString();
            View item = candidate(icon, label, cellOf(pkg) >= 0);
            item.setOnClickListener(v -> launch(flat, -1));
            candidates.addView(item);
            shown++;
        }
    }

    /** A recent app: just the icon in one row, icon and name when it has a row of its own. */
    private View candidate(Drawable icon, CharSequence label, boolean open) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setContentDescription(label);
        if (open) {
            GradientDrawable mark = new GradientDrawable();
            mark.setColor(MARK);
            mark.setCornerRadius(dp(10));
            item.setBackground(mark);
        }
        ImageView image = new ImageView(this);
        image.setImageDrawable(icon);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = dp(twoRows ? 46 : 32);
        item.addView(image, new LinearLayout.LayoutParams(size, size));
        if (twoRows) {
            TextView name = new TextView(this);
            name.setText(label);
            name.setTextSize(11);
            name.setTextColor(0xffd0d6e4);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, dp(4), 0, 0);
            item.addView(name, new LinearLayout.LayoutParams(-1, -2));
        }
        int pad = dp(twoRows ? 6 : 5);
        item.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                dp(twoRows ? 68 : 42), twoRows ? -2 : dp(42));
        params.leftMargin = dp(2);
        params.rightMargin = dp(2);
        item.setLayoutParams(params);
        return item;
    }

    // ---- App picker ----

    private FrameLayout createPicker() {
        FrameLayout layer = new FrameLayout(this);
        layer.setBackgroundColor(0x99000000);
        layer.setVisibility(View.GONE);
        layer.setOnClickListener(v -> closePicker());
        picker = new AppPicker(this, prefs, component -> {
            int target = pickTarget;
            closePicker();
            launch(component, target);
        });
        GradientDrawable card = new GradientDrawable();
        card.setColor(0xff222b3d);
        card.setCornerRadius(dp(18));
        picker.setBackground(card);
        picker.setPadding(dp(12), dp(12), dp(12), dp(8));
        picker.setClickable(true);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(360), -1, Gravity.CENTER_HORIZONTAL);
        params.topMargin = dp(24);
        params.bottomMargin = dp(24);
        layer.addView(picker, params);
        return layer;
    }

    /** {@code target} is the empty cell that was tapped, or -1 for the top bar. */
    private void openPicker(int target) {
        pickTarget = target;
        View root = (View) pickerLayer.getParent();
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) picker.getLayoutParams();
        params.width = Math.max(dp(240), Math.min(dp(380), root.getWidth() - dp(32)));
        picker.setLayoutParams(params);
        pickerLayer.setVisibility(View.VISIBLE);
        picker.prepare();
    }

    private void closePicker() {
        if (pickerLayer.getVisibility() != View.VISIBLE) return;
        picker.dismissKeyboard();
        pickerLayer.setVisibility(View.GONE);
    }

    // ---- Cells ----

    private View blank(int index) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(SURFACE);
        fill.setCornerRadius(dp(10));
        fill.setStroke(dp(1), 0x33ffffff, dp(6), dp(4));
        cell.setBackground(fill);
        TextView plus = new TextView(this);
        plus.setText("+");
        plus.setTextSize(30);
        plus.setTextColor(0x99ffffff);
        plus.setGravity(Gravity.CENTER);
        cell.addView(plus);
        if (index == 0) {
            TextView hint = new TextView(this);
            hint.setText(R.string.ui_tap_plus_to_open_an_app);
            hint.setTextSize(13);
            hint.setTextColor(0x99ffffff);
            hint.setGravity(Gravity.CENTER);
            cell.addView(hint);
        }
        cell.setContentDescription(getString(R.string.ui_open_app_list));
        cell.setOnClickListener(v -> openPicker(index));
        return cell;
    }

    private void launch(String component, int target) {
        ComponentName name = ComponentName.unflattenFromString(component);
        if (name == null) return;
        int open = cellOf(name.getPackageName());
        if (open >= 0) {
            // 再選一次已經開著的 App：換到主窗，不重開。
            moveToMain(open);
            return;
        }
        if (!MainActivity.authorized()) {
            note(getString(R.string.ui_start_shizuku_and_authorize_freeform_window));
            startActivity(new Intent(this, MainActivity.class));
            return;
        }
        if (MainActivity.requiresWirelessDebugging()) {
            note(getString(R.string.ui_android13_use_wireless_shizuku));
            return;
        }
        if (busy || pending != null) {
            note(getString(R.string.ui_opening_app));
            return;
        }
        int free = firstFree();
        if (free < 0) {
            note(getString(R.string.ui_close_a_window_first_up_to_four_can_be_open));
            return;
        }
        PackageManager packages = getPackageManager();
        CharSequence label;
        Drawable icon;
        int orientation;
        try {
            ActivityInfo info = packages.getActivityInfo(name, 0);
            label = info.loadLabel(packages);
            icon = info.loadIcon(packages);
            // 清單裡宣告橫屏的 App，一開始就用橫向的顯示。
            orientation = info.screenOrientation;
        } catch (PackageManager.NameNotFoundException ex) {
            note(getString(R.string.ui_invalid_app_or_window_size));
            return;
        }
        TileWindow tile = new TileWindow(this, host, component, name.getPackageName(), label, icon, orientation);
        if (cells[0] == null) {
            cells[0] = tile;
        } else if (target > 0 && cells[target] == null) {
            // 點的是空槽位：就放在那一格。
            cells[target] = tile;
        } else {
            // 從頂欄打開：新 App 佔主窗，原本的主窗移到第一個空槽位。
            cells[free] = cells[0];
            cells[0] = tile;
        }
        tiles.addView(tile.view());
        select(tile);
        relayout();
        refreshCandidates();
    }

    private void swapSelected() {
        int index = indexOf(selected);
        if (index > 0) moveToMain(index);
    }

    private void moveToMain(int index) {
        if (index > 0 && cells[index] != null) {
            TileWindow old = cells[0];
            cells[0] = cells[index];
            cells[index] = old;
            relayout();
        }
        select(cells[0]);
    }

    private void select(TileWindow window) {
        selected = window;
        for (TileWindow tile : cells) if (tile != null) tile.setSelected(tile == window);
        refreshBar();
    }

    private void removeTile(TileWindow window) {
        for (int i = 0; i < CELLS; i++) if (cells[i] == window) cells[i] = null;
        if (destroyed) return;
        // 關掉一個窗後其餘往前遞補：主窗空了就由第一個側槽補上。
        ArrayList<TileWindow> left = new ArrayList<>();
        for (TileWindow tile : cells) if (tile != null) left.add(tile);
        for (int i = 0; i < CELLS; i++) cells[i] = i < left.size() ? left.get(i) : null;
        if (selected == window || indexOf(selected) < 0) select(cells[0]);
        else refreshBar();
        relayout();
        refreshCandidates();
    }

    /** Sizes the tiles so every window has the phone's shape; the top bar takes the rest. */
    private void fitTiles() {
        if (destroyed || column == null) return;
        int width = column.getWidth() - column.getPaddingLeft() - column.getPaddingRight();
        int height = column.getHeight() - column.getPaddingTop() - column.getPaddingBottom();
        if (width <= 0 || height <= 0) return;
        int[][] next = SlotLayout.phone(width, Math.max(dp(120), height - dp(MIN_BAR_DP)),
                CELLS - 1, dp(6), phoneRatio());
        int want = next[0][3];
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) tiles.getLayoutParams();
        if (params.height != want) {
            params.height = want;
            tiles.setLayoutParams(params);
        }
        arrangeBar(height - want >= dp(TWO_ROW_BAR_DP));
        if (!java.util.Arrays.deepEquals(next, grid)) {
            grid = next;
            relayout();
        }
    }

    /** Height / width of the whole screen: the shape apps have when they run on the phone itself. */
    private double phoneRatio() {
        int w, h;
        if (Build.VERSION.SDK_INT >= 30) {
            Rect bounds = getWindowManager().getMaximumWindowMetrics().getBounds();
            w = bounds.width();
            h = bounds.height();
        } else {
            android.graphics.Point size = new android.graphics.Point();
            getWindowManager().getDefaultDisplay().getRealSize(size);
            w = size.x;
            h = size.y;
        }
        return w > 0 && h > 0 ? (double) h / w : 2.0;
    }

    /** Every cell keeps its place; empty ones show a + to open an app there. */
    private void relayout() {
        if (grid == null) return;
        for (int i = 0; i < CELLS; i++) {
            Rect bounds = new Rect(grid[i][0], grid[i][1], grid[i][2], grid[i][3]);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(bounds.width(), bounds.height());
            params.leftMargin = bounds.left;
            params.topMargin = bounds.top;
            blanks[i].setLayoutParams(params);
            blanks[i].setVisibility(cells[i] == null ? View.VISIBLE : View.GONE);
            if (cells[i] != null) cells[i].place(bounds);
        }
    }

    private int indexOf(TileWindow window) {
        if (window == null) return -1;
        for (int i = 0; i < CELLS; i++) if (cells[i] == window) return i;
        return -1;
    }

    private int cellOf(String pkg) {
        for (int i = 0; i < CELLS; i++) if (cells[i] != null && cells[i].packageName.equals(pkg)) return i;
        return -1;
    }

    private int firstFree() {
        for (int i = 0; i < CELLS; i++) if (cells[i] == null) return i;
        return -1;
    }

    private TileWindow findTile(int request) {
        if (request <= 0) return null;
        for (TileWindow tile : cells) if (tile != null && tile.id() == request) return tile;
        return null;
    }

    private void closeTile(int request) {
        TileWindow tile = findTile(request);
        if (tile != null) tile.close();
    }

    private void closeAll() {
        for (TileWindow tile : cells.clone()) if (tile != null) tile.close();
    }

    // ---- Shizuku ----

    private void startWindow(Request request) {
        if (!MainActivity.authorized()) {
            closeTile(request.id);
            note(getString(R.string.ui_start_shizuku_and_authorize_freeform_window));
            return;
        }
        if (launcher != null && launcher.asBinder().isBinderAlive()) {
            dispatch(request);
            return;
        }
        if (pending != null) {
            closeTile(request.id);
            note(getString(R.string.ui_opening_app));
            return;
        }
        pending = request;
        try {
            if (!bound) {
                bound = true;
                Shizuku.bindUserService(args, connection);
            }
            main.postDelayed(timeout, 6000);
        } catch (RuntimeException ex) {
            main.removeCallbacks(timeout);
            timeout.run();
        }
    }

    private void dispatch(Request request) {
        if (MainActivity.requiresWirelessDebugging()) {
            closeTile(request.id);
            note(getString(R.string.ui_android13_use_wireless_shizuku));
            return;
        }
        busy = true;
        ILauncher remote = launcher;
        worker.execute(() -> {
            String result;
            try {
                result = remote.openVirtual(request.id, request.surface, request.width,
                        request.height, request.dpi, request.component, -1);
            } catch (RemoteException ex) {
                result = getString(R.string.ui_shizuku_disconnected_try_again);
            }
            final String feedback = result;
            main.post(() -> {
                busy = false;
                TileWindow tile = findTile(request.id);
                if (destroyed || tile == null) {
                    if (feedback.isEmpty()) {
                        try { remote.forgetVirtual(request.id); } catch (RemoteException ignored) {}
                    }
                    return;
                }
                if (feedback.isEmpty()) {
                    tile.ready(request.id);
                    picker.remember(request.component);
                    refreshCandidates();
                    if (watched.add(request.id) && watched.size() == 1) {
                        main.removeCallbacks(checkPhysical);
                        main.post(checkPhysical);
                    }
                    // 開到一半工作區就退到背景了：這個窗口也一起熄掉。
                    if (!foreground) setPaused(true);
                } else {
                    tile.close();
                    note(launchFeedback(feedback));
                }
            });
        });
    }

    private String launchFeedback(String feedback) {
        if (!feedback.startsWith("res:")) return feedback;
        int id = getResources().getIdentifier(feedback.substring(4), "string", getPackageName());
        return id == 0 ? getString(R.string.ui_opening_the_window_was_interrupted) : getString(id);
    }

    /** Closes a tile when its app is switched to the physical display. */
    private void checkPhysical() {
        ILauncher remote = launcher;
        if (destroyed || !foreground || watched.isEmpty() || remote == null) return;
        ArrayList<Integer> requests = new ArrayList<>(watched);
        worker.execute(() -> {
            ArrayList<Integer> handedOff = new ArrayList<>();
            for (int request : requests) {
                try { if (remote.shouldCloseForPhysicalLaunch(request)) handedOff.add(request); }
                catch (RemoteException ignored) { break; }
            }
            main.post(() -> {
                if (destroyed || launcher != remote) return;
                for (int request : handedOff) closeTile(request);
                main.removeCallbacks(checkPhysical);
                if (foreground && !watched.isEmpty()) main.postDelayed(checkPhysical, CHECK_MS);
            });
        });
    }

    private void disconnect() {
        launcher = null;
        if (!bound) return;
        bound = false;
        try { Shizuku.unbindUserService(args, connection, true); }
        catch (RuntimeException ignored) {}
    }

    private void note(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    @Override protected void onDestroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        Shizuku.removeBinderDeadListener(serviceDead);
        closeAll();
        disconnect();
        worker.shutdownNow();
        super.onDestroy();
    }
}
