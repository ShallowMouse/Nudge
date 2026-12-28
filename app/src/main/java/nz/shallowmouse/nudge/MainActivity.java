package nz.shallowmouse.nudge;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.Settings;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shows the Nudge page, which is packed inside the app, and gives it the phone's abilities. */
public class MainActivity extends Activity {
    /** A made-up address. It is answered from the app's own files and never reaches the internet. */
    private static final String HOST = "nudge.app.invalid";
    private static WeakReference<MainActivity> current = new WeakReference<>(null);

    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private WebView web;
    private boolean ready;
    private volatile Updater.Release update;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        current = new WeakReference<>(this);
        web = new WebView(this);
        web.setBackgroundColor(0);
        hidePreview();
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "NudgeApp");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(r.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (HOST.equals(r.getUrl().getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (RuntimeException ignored) { }
                return true;
            }
        });
        web.loadUrl("https://" + HOST + "/index.html");
    }

    private WebResourceResponse serve(Uri url) {
        if (HOST.equals(url.getHost()) && url.getPath() != null) {
            String name = url.getPath().substring(1);
            String type = name.endsWith(".html") ? "text/html" : name.endsWith(".css") ? "text/css" : name.endsWith(".woff2") ? "font/woff2" : "text/plain";
            try {
                return new WebResourceResponse(type, "utf-8", getAssets().open(name));
            } catch (IOException ignored) { }
        }
        // The page needs nothing from the internet, so nothing else is let through.
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0]));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!ready) return;
        web.evaluateJavascript("window.nudgeShown&&window.nudgeShown()", null);
        refresh();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (ready && !unlocking) web.evaluateJavascript("window.nudgeHidden&&window.nudgeHidden()", null);
        if (!ready || isChangingConfigurations()) return;
        Icon.apply(this);
        Widget.refresh(getApplicationContext(), null);
    }

    @Override
    protected void onDestroy() {
        work.shutdown();
        web.destroy();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("!!(window.nudgeBack&&window.nudgeBack())", handled -> {
            if (!"true".equals(handled)) moveTaskToBack(true);
        });
    }

    private void call(String fn, JSONObject o) {
        runOnUiThread(() -> { if (!isDestroyed()) web.evaluateJavascript("window." + fn + "&&window." + fn + "(" + o + ")", null); });
    }

    private void say(String text) {
        runOnUiThread(() -> Toast.makeText(this, text, Toast.LENGTH_LONG).show());
    }

    private void refresh() {
        call("nudgePhone", info());
        Steps.start(this);
        Steps.week(this, days -> call("nudgeSteps", new JSONObject(days)));
        Reminders.schedule(this);
        Home.watch(this);
    }

    private JSONObject info() {
        JSONObject o = new JSONObject();
        try {
            o.put("version", BuildConfig.VERSION_NAME);
            o.put("notif", getSystemService(NotificationManager.class).areNotificationsEnabled());
            o.put("steps", Steps.ready(this));
            o.put("loc", Store.canLocateInBackground(this) ? "bg" : Store.canLocate(this) ? "fg" : "none");
            o.put("home", Store.homeSet(this));
            o.put("watch", !Watch.possible(this) ? "no" : Watch.on(this) ? "on" : "off");
            o.put("lock", Store.prefs(this).getString("lock", "off"));
            o.put("pinned", Widget.placed(this));
            o.put("canPin", AppWidgetManager.getInstance(this).isRequestPinAppWidgetSupported());
            o.put("delay", Store.prefs(this).getInt("delay", 30));
        } catch (JSONException ignored) { }
        return o;
    }

    // ---- permissions

    private static final int NOTIF = 1, STEPS = 2, HOME = 3, ALWAYS = 4, WATCH = 5, UNLOCK = 6;

    private void openSettings() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
    }

    private void ask(String what) {
        switch (what) {
            case "notif":
                if (Build.VERSION.SDK_INT >= 33 && !Store.has(this, Manifest.permission.POST_NOTIFICATIONS))
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIF);
                else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                break;
            case "steps":
                if (Store.canCountSteps(this)) say("Step counting needs a newer Google Play services. Update it in the Play Store.");
                else requestPermissions(new String[]{Manifest.permission.ACTIVITY_RECOGNITION}, STEPS);
                break;
            case "watch":
                if (Watch.on(this)) manageWatch();
                else requestPermissions(new String[]{"android.permission.health.READ_STEPS"}, WATCH);
                break;
            case "home":
                if (Store.canLocate(this)) setHome();
                else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, HOME);
                break;
            default: // on Android 11 and up this opens the settings page with "Allow all the time"
                if (!Store.canLocate(this)) requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, ALWAYS);
                else if (Build.VERSION.SDK_INT >= 29) requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, ALWAYS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (names.length == 0) return;
        boolean ok = Store.has(this, names[0]);
        if (!ok && code == WATCH) {
            if (!shouldShowRequestPermissionRationale(names[0])) manageWatch();
        } else if (!ok && !shouldShowRequestPermissionRationale(names[0])) {
            say(code == HOME || code == ALWAYS ? "Turn on precise location for Nudge here." : "Turn this on for Nudge here.");
            openSettings();
        } else if (ok && code == HOME) setHome();
        refresh();
    }

    /** Health Connect keeps its permissions on its own page. */
    private void manageWatch() {
        try {
            startActivity(new Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").putExtra(Intent.EXTRA_PACKAGE_NAME, getPackageName()));
        } catch (RuntimeException e) {
            openSettings();
        }
    }

    // ---- privacy lock

    private boolean unlocking;

    /** With a lock on, Nudge is blank in the list of recent apps and can't be screenshotted. */
    private void hidePreview() {
        if ("off".equals(Store.prefs(this).getString("lock", "off"))) getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    private void unlocked(boolean ok) {
        unlocking = false;
        web.evaluateJavascript("window.nudgeUnlocked&&window.nudgeUnlocked(" + ok + ")", null);
    }

    @SuppressWarnings("deprecation")
    private void unlock() {
        if (unlocking) return;
        KeyguardManager guard = getSystemService(KeyguardManager.class);
        if (!guard.isDeviceSecure()) {
            // Without a screen lock there is nothing to check against. Never leave her shut out of her own notes.
            say("Set a screen lock on this phone to make the privacy lock work.");
            unlocked(true);
            return;
        }
        unlocking = true;
        if (Build.VERSION.SDK_INT >= 30) prompt();
        else startActivityForResult(guard.createConfirmDeviceCredentialIntent("Unlock Nudge", null), UNLOCK);
    }

    @TargetApi(30)
    private void prompt() {
        new BiometricPrompt.Builder(this).setTitle("Unlock Nudge")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK | BiometricManager.Authenticators.DEVICE_CREDENTIAL).build()
                .authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) { unlocked(true); }

                    @Override
                    public void onAuthenticationError(int code, CharSequence why) { unlocked(false); }
                });
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == UNLOCK) unlocked(result == RESULT_OK);
    }

    private void setHome() {
        Home.setHere(this, ok -> {
            say(ok ? "Home saved on this phone." : "Couldn’t find you. Check that location is on, then try again.");
            call("nudgePhone", info());
        });
    }

    // ---- updates

    private void check(boolean tell) {
        work.execute(() -> {
            try {
                update = Updater.newer();
                if (update != null) call("nudgeUpdate", new JSONObject().put("build", update.build));
                else if (tell) say("You’ve got the newest Nudge.");
            } catch (Exception e) {
                if (tell) say("Couldn’t check for updates. Try again when you’re online.");
            }
        });
    }

    private void update() {
        Updater.Release r = update;
        if (r == null) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            say("Allow Nudge to install its own updates, then come back and tap Update.");
            offer();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", getPackageName(), null)));
            return;
        }
        work.execute(() -> {
            try {
                Updater.install(getApplicationContext(), r, p -> {
                    try { call("nudgeUpdate", new JSONObject().put("build", r.build).put("pct", p)); } catch (JSONException ignored) { }
                });
            } catch (IOException | RuntimeException e) {
                say("The download stopped. Please try again.");
                offer();
            }
        });
    }

    /** Puts the Update button back. */
    private void offer() {
        Updater.Release r = update;
        try { if (r != null) call("nudgeUpdate", new JSONObject().put("build", r.build)); } catch (JSONException ignored) { }
    }

    static void installStopped() {
        MainActivity a = current.get();
        if (a != null) a.offer();
    }

    // ---- what the page can ask for

    private final class Bridge {
        @JavascriptInterface
        public String info() { return MainActivity.this.info().toString(); }

        @JavascriptInterface
        public String load() { return Store.prefs(MainActivity.this).getString("state", null); }

        @JavascriptInterface
        public void save(String json) { Store.prefs(MainActivity.this).edit().putString("state", json).apply(); }

        @JavascriptInterface
        public void plan(String json) {
            Store.prefs(MainActivity.this).edit().putString("plan", json).apply();
            Reminders.schedule(MainActivity.this);
        }

        @JavascriptInterface
        public void face(String png) {
            try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), "face.png"))) {
                out.write(Base64.decode(png, Base64.DEFAULT));
            } catch (IOException | IllegalArgumentException ignored) { }
        }

        @JavascriptInterface
        public void unlock() { runOnUiThread(MainActivity.this::unlock); }

        @JavascriptInterface
        public void lock(String what) {
            Store.prefs(MainActivity.this).edit().putString("lock", what).apply();
            runOnUiThread(MainActivity.this::hidePreview);
        }

        @JavascriptInterface
        public void widget() {
            runOnUiThread(() -> AppWidgetManager.getInstance(MainActivity.this).requestPinAppWidget(Widget.name(MainActivity.this), null, null));
        }

        @JavascriptInterface
        public void icon(String pet) { Icon.choose(MainActivity.this, pet); }

        @JavascriptInterface
        public void ready() {
            runOnUiThread(() -> { ready = true; refresh(); });
            MainActivity.this.check(false);
        }

        @JavascriptInterface
        public void awake(boolean on) {
            runOnUiThread(() -> {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            });
        }

        @JavascriptInterface
        public void ask(String what) { runOnUiThread(() -> MainActivity.this.ask(what)); }

        @JavascriptInterface
        public void delay(int minutes) { Store.prefs(MainActivity.this).edit().putInt("delay", minutes).apply(); }

        @JavascriptInterface
        public void home(String v) {
            runOnUiThread(() -> {
                if ("off".equals(v)) Home.forget(MainActivity.this);
                else MainActivity.this.ask("home");
            });
        }

        @JavascriptInterface
        public void check() { MainActivity.this.check(true); }

        @JavascriptInterface
        public void update() { runOnUiThread(MainActivity.this::update); }
    }
}
