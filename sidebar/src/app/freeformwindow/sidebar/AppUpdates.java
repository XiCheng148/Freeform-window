package app.freeformwindow.sidebar;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.widget.Button;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.HttpsURLConnection;

final class AppUpdates {
    private static final int ALLOW_INSTALL = 510;
    private static final int INSTALL = 511;
    private static final String REPO = "YuNaiAFK/Freeform-window";
    private static final String LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String DOWNLOAD = "https://github.com/" + REPO + "/releases/download/";
    private static final long MAX_APK = 64L * 1024 * 1024;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private final Activity activity;
    private Button button;
    private Release available;
    private boolean foreground, closed, busy, awaitingInstall, continueInstall;
    private AlertDialog dialog;

    private static final class Release {
        final String tag, url;
        final long size;
        Release(String tag, String url, long size) { this.tag = tag; this.url = url; this.size = size; }
    }

    AppUpdates(Activity activity) { this.activity = activity; }

    void attach(Button button) { this.button = button; }
    void action() { if (available != null) install(); else check(true); }

    void resume() {
        foreground = true;
        if (continueInstall) {
            continueInstall = false;
            install();
        } else if (!awaitingInstall && available == null) check(false);
    }

    void pause() { foreground = false; }

    void destroy() {
        closed = true;
        if (dialog != null) dialog.dismiss();
    }

    void check(boolean manual) {
        if (closed || busy || awaitingInstall || dialog != null) return;
        busy(true, activity.getString(R.string.ui_checking_for_updates));
        WORK.execute(() -> {
            Release result = null;
            boolean failed = false;
            try { result = latest(installed().versionName); }
            catch (Exception ex) {
                failed = true;
                Log.w("FreeformWindow", "Unable to check for updates", ex);
            }
            Release update = result;
            boolean error = failed;
            activity.runOnUiThread(() -> {
                if (closed) return;
                busy(false, null);
                if (!foreground) return;
                if (update == null) {
                    if (manual) note(error ? activity.getString(R.string.ui_could_not_reach_github_try_again_later) : activity.getString(R.string.ui_you_have_the_latest_stable_version));
                } else {
                    dialog = new AlertDialog.Builder(activity)
                            .setTitle(activity.getString(R.string.ui_update_available) + update.tag)
                            .setMessage(activity.getString(R.string.ui_download_and_install_the_stable_release_from_github))
                            .setNegativeButton(activity.getString(R.string.ui_not_now), null)
                            .setPositiveButton(activity.getString(R.string.ui_update), (d, which) -> download(update))
                            .create();
                    dialog.setOnDismissListener(d -> dialog = null);
                    dialog.show();
                }
            });
        });
    }

    private void download(Release update) {
        busy(true, activity.getString(R.string.ui_downloading) + update.tag + "…");
        WORK.execute(() -> {
            boolean good = false;
            File target = UpdateApkProvider.file(activity);
            File partial = new File(activity.getCacheDir(), "update-download.part.apk");
            try {
                try (FileOutputStream stream = new FileOutputStream(partial)) {
                    if (fetch(update.url, stream, update.size, false) != update.size) {
                        throw new IOException("Incomplete APK");
                    }
                }
                PackageInfo current = installed();
                PackageInfo downloaded = activity.getPackageManager().getPackageArchiveInfo(
                        partial.getAbsolutePath(), PackageManager.GET_SIGNATURES);
                if (downloaded == null || !current.packageName.equals(downloaded.packageName)
                        || !update.tag.substring(1).equals(downloaded.versionName)
                        || versionCode(downloaded) < versionCode(current)
                        || !UpdateVersion.newer(downloaded.versionName, current.versionName)
                        || current.signatures == null || current.signatures.length == 0
                        || !Arrays.equals(current.signatures, downloaded.signatures)) {
                    throw new IOException("APK identity, version or signature mismatch");
                }
                if (!partial.renameTo(target)) throw new IOException("Could not save APK");
                good = true;
            } catch (Exception ex) {
                Log.w("FreeformWindow", "Unable to prepare update", ex);
            } finally {
                partial.delete();
            }
            boolean success = good;
            activity.runOnUiThread(() -> {
                if (closed) return;
                busy(false, null);
                if (!success) { note(activity.getString(R.string.ui_could_not_download_or_verify_the_update_try_again_later)); return; }
                available = update;
                button.setText(activity.getString(R.string.ui_install) + update.tag);
                if (foreground) install();
            });
        });
    }

    private void install() {
        if (!foreground || available == null || awaitingInstall) return;
        awaitingInstall = true;
        try {
            if (!activity.getPackageManager().canRequestPackageInstalls()) {
                note(activity.getString(R.string.ui_allow_freeform_window_to_install_unknown_apps_then_return_here));
                activity.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName())), ALLOW_INSTALL);
                return;
            }
            activity.startActivityForResult(new Intent(Intent.ACTION_INSTALL_PACKAGE)
                    .setDataAndType(UpdateApkProvider.uri(activity), UpdateApkProvider.MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), INSTALL);
        } catch (RuntimeException ex) {
            awaitingInstall = false;
            note(activity.getString(R.string.ui_could_not_open_the_android_installer));
        }
    }

    void activityResult(int request) {
        if (request != ALLOW_INSTALL && request != INSTALL) return;
        awaitingInstall = false;
        if (request == ALLOW_INSTALL && activity.getPackageManager().canRequestPackageInstalls()) {
            if (foreground) install();
            else continueInstall = true;
        }
    }

    private PackageInfo installed() throws PackageManager.NameNotFoundException {
        return activity.getPackageManager().getPackageInfo(activity.getPackageName(), PackageManager.GET_SIGNATURES);
    }

    private static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private void busy(boolean busy, String text) {
        this.busy = busy;
        button.setEnabled(!busy);
        button.setText(busy ? text : activity.getString(R.string.ui_check_for_updates));
    }

    private void note(String text) { Toast.makeText(activity, text, Toast.LENGTH_LONG).show(); }

    private static Release latest(String installed) throws Exception {
        ByteArrayOutputStream manifest = new ByteArrayOutputStream();
        fetch(LATEST, manifest, 512 * 1024, true);
        JSONObject release = new JSONObject(new String(manifest.toByteArray(), StandardCharsets.UTF_8));
        String tag = release.getString("tag_name");
        if (release.optBoolean("draft") || release.optBoolean("prerelease")
                || !tag.startsWith("v") || !UpdateVersion.newer(tag, installed)) return null;
        String name = "Freeform-window-" + tag + "-Sidebar.apk";
        String url = DOWNLOAD + tag + "/" + name;
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            long size = asset.optLong("size");
            if (name.equals(asset.optString("name")) && url.equals(asset.optString("browser_download_url"))
                    && "uploaded".equals(asset.optString("state")) && size > 0 && size <= MAX_APK) {
                return new Release(tag, url, size);
            }
        }
        throw new IOException("Official APK not found");
    }

    private static long fetch(String address, OutputStream output, long limit, boolean metadata) throws IOException {
        URL url = new URL(address);
        for (int redirects = 0; redirects <= 4; redirects++) {
            String host = url.getHost();
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null
                    || (url.getPort() != -1 && url.getPort() != 443)
                    || !(metadata ? "api.github.com".equals(host) : "github.com".equals(host)
                    || "release-assets.githubusercontent.com".equals(host)
                    || "objects.githubusercontent.com".equals(host))) {
                throw new IOException("Unexpected GitHub endpoint");
            }
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "Freeform-window");
            if (metadata) connection.setRequestProperty("Accept", "application/vnd.github+json");
            try {
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Missing redirect target");
                    url = new URL(url, location);
                    continue;
                }
                if (status != 200) throw new IOException("GitHub HTTP " + status);
                try (InputStream stream = connection.getInputStream()) {
                    byte[] buffer = new byte[8192];
                    long count = 0;
                    int read;
                    while ((read = stream.read(buffer)) != -1) {
                        count += read;
                        if (count > limit) throw new IOException("Response too large");
                        output.write(buffer, 0, read);
                    }
                    return count;
                }
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }
}
