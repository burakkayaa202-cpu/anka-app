package com.anka.oyunclub;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public class AnkaNotifyJob extends JobService {
    private static final String TAG = "ANKA";
    public static final String EXTRA_URL = "notif_url";
    public static final int JOB_ID = 2001;

    private static final String REPO = "burakkayaa202-cpu/anka-app";
    private static final String FEED =
        "https://ankaoyunclub.blogspot.com/feeds/posts/default?alt=json&max-results=1";
    private static final AtomicBoolean running = new AtomicBoolean(false);

    /** Periyodik kontrolü kurar (zaten kuruluysa dokunmaz). */
    public static void schedule(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            for (JobInfo ji : js.getAllPendingJobs()) {
                if (ji.getId() == JOB_ID) return;
            }
            js.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(ctx, AnkaNotifyJob.class))
                .setPeriodic(15 * 60 * 1000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build());
        } catch (Throwable t) {
            Log.e(TAG, "job kurulamadi", t);
        }
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        if (!running.compareAndSet(false, true)) return false;
        new Thread(() -> {
            try {
                try { checkPost(); } catch (Throwable t) { Log.e(TAG, "checkPost hata", t); }
                try { checkUpdate(); } catch (Throwable t) { Log.e(TAG, "update hata", t); }
            } finally {
                running.set(false);
                try { jobFinished(params, false); } catch (Throwable ignored) { }
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return false; }

    private String appVersion() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "0" : v;
        } catch (Throwable ignored) { }
        return "0";
    }

    private String read(String url, String accept) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", "AnkaApp");
            if (accept != null) c.setRequestProperty("Accept", accept);
            if (c.getResponseCode() != 200) {
                Log.w(TAG, "HTTP " + c.getResponseCode() + " <- " + url);
                return null;
            }
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return out.toString("UTF-8").trim();
        } finally {
            c.disconnect();
        }
    }

    // ---------- YENİ YAYIN ----------
    private void checkPost() throws Exception {
        String s = read(FEED, null);
        if (s == null) return;
        JSONArray entries = new JSONObject(s).getJSONObject("feed").optJSONArray("entry");
        if (entries == null || entries.length() == 0) return;
        JSONObject e = entries.getJSONObject(0);
        String id = e.getJSONObject("id").getString("$t");
        String title = e.getJSONObject("title").optString("$t", "Yeni yayın");

        String postUrl = "";
        JSONArray links = e.optJSONArray("link");
        if (links != null) {
            for (int i = 0; i < links.length(); i++) {
                JSONObject l = links.getJSONObject(i);
                if ("alternate".equals(l.optString("rel", ""))) {
                    postUrl = l.optString("href", "");
                    break;
                }
            }
        }

        SharedPreferences sp = getSharedPreferences("anka", MODE_PRIVATE);
        String last = sp.getString("last_post", "");
        if (last.equals(id)) return;
        sp.edit().putString("last_post", id).commit();
        if (last.isEmpty()) return; // ilk kurulumda eski yayınlar için bildirim atma

        if (!MainActivity.foreground) {
            AnkaNotifier.post(this, 5555, "[YAYIN] Yeni Yayın", "> " + title,
                "post", null, null, postUrl);
        }
    }

    // ---------- YENİ SÜRÜM ----------
    private void checkUpdate() throws Exception {
        String s = read("https://api.github.com/repos/" + REPO + "/releases/latest",
            "application/vnd.github+json");
        if (s == null) return;
        JSONObject j = new JSONObject(s);
        String tag = j.optString("tag_name", "");
        if (tag.isEmpty() || !isNewer(tag, appVersion())) return;

        // APK eklenmemiş sürüm için bildirim atma
        boolean hasApk = false;
        JSONArray assets = j.optJSONArray("assets");
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                if (assets.getJSONObject(i).optString("name", "")
                    .toLowerCase(Locale.ROOT).endsWith(".apk")) { hasApk = true; break; }
            }
        }
        if (!hasApk) return;
        if (MainActivity.foreground) return; // uygulama açıkken zaten diyalog çıkıyor

        SharedPreferences sp = getSharedPreferences("anka", MODE_PRIVATE);
        if (tag.equals(sp.getString("last_notified_version", ""))) return;
        sp.edit().putString("last_notified_version", tag).commit();

        AnkaNotifier.post(this, 9999, "[GÜNCELLEME] Yeni Sürüm: " + tag,
            "> Yeni sürüm hazır, hemen indir.", "update", null, null, null);
    }

    private boolean isNewer(String remote, String local) {
        try {
            String[] a = remote.replaceAll("[^0-9.]", "").split("\\.");
            String[] b = local.replaceAll("[^0-9.]", "").split("\\.");
            int len = Math.max(a.length, b.length);
            for (int i = 0; i < len; i++) {
                int x = i < a.length && !a[i].isEmpty() ? Integer.parseInt(a[i]) : 0;
                int y = i < b.length && !b[i].isEmpty() ? Integer.parseInt(b[i]) : 0;
                if (x != y) return x > y;
            }
        } catch (Exception ignored) { }
        return false;
    }
}
