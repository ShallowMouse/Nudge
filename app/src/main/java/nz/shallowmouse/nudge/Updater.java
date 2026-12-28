package nz.shallowmouse.nudge;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.function.IntConsumer;

/** Looks at the repo's latest release. Android itself refuses any file not signed with the same key. */
final class Updater {
    private Updater() {}

    static final String INSTALL = "nz.shallowmouse.nudge.INSTALL";

    static final class Release {
        final int build;
        final String url;
        final long size;
        Release(int build, String url, long size) { this.build = build; this.url = url; this.size = size; }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        h.setRequestProperty("User-Agent", "Nudge");
        if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
        return h;
    }

    /** Null when this is already the newest. Release tags are v1, v2, v3 and so on. */
    static Release newer() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = open("https://api.github.com/repos/" + BuildConfig.UPDATE_REPO + "/releases/latest").getInputStream()) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        JSONObject latest = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        int build = Integer.parseInt(latest.getString("tag_name").replaceAll("\\D", ""));
        if (build <= BuildConfig.VERSION_CODE) return null;
        JSONArray files = latest.getJSONArray("assets");
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            if (f.getString("name").endsWith(".apk")) return new Release(build, f.getString("browser_download_url"), f.getLong("size"));
        }
        return null;
    }

    static void install(Context c, Release r, IntConsumer percent) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = open(r.url).getInputStream(); OutputStream out = session.openWrite("nudge.apk", 0, r.size)) {
                byte[] buf = new byte[65536];
                long got = 0;
                int last = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    got += n;
                    int p = (int) (got * 100 / Math.max(1, r.size));
                    if (p >= last + 5) percent.accept(last = Math.min(100, p));
                }
                session.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Events.class).setAction(INSTALL), flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw e;
        }
    }

    @SuppressWarnings("deprecation")
    static void installResult(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            MainActivity.installStopped();
        }
    }
}
