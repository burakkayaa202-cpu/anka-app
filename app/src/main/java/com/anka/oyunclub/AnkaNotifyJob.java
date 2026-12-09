package com.anka.oyunclub;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import androidx.core.app.RemoteInput;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class AnkaNotifyJob extends JobService {
    static final boolean DEBUG = false;
    private static final String TAG = "ANKA";
    public static final String EXTRA_URL = "notif_url";

    private static final String DB = "https://anka-apk-default-rtdb.firebaseio.com";
    private static final String CHANNEL = "anka_bildirim";
    private static final String REPO = "burakkayaa202-cpu/anka-app";
    private static final String FEED =
        "https://ankaoyunclub.blogspot.com/feeds/posts/default?alt=json&max-results=1";
    private static final AtomicBoolean running = new AtomicBoolean(false);

    private int lastCode = 0;

    @Override
    public boolean onStartJob(final JobParameters params) {
        Log.d(TAG, "onStartJob id=" + params.getJobId());
        if (!running.compareAndSet(false, true)) {
            Log.d(TAG, "zaten calisiyor, atlandi");
            return false;
        }
        new Thread(() -> {
            try {
                // Mesaj/yorum bildirimleri yalnızca FCM tarafından gösterilir.\n                // Eski Firebase polling burada çift bildirim oluşturuyordu.
                try { checkPost(); } catch (Throwable t) { Log.e(TAG, "checkPost hata", t); }
                try { checkUpdateNotification(); } catch (Throwable t) { Log.e(TAG, "update hata", t); }
            } finally {
                running.set(false);
                try { jobFinished(params, false); } catch (Throwable ignored) { }
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return true; }

    private String appVersion() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "0" : v;
        } catch (Throwable ignored) { }
        return "0";
    }

    private String read(String url, String accept) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", "AnkaApp");
        if (accept != null) c.setRequestProperty("Accept", accept);
        lastCode = c.getResponseCode();
        if (lastCode != 200) {
            Log.w(TAG, "HTTP " + lastCode + " <- " + url);
            return null;
        }
        InputStream in = c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8").trim();
    }

    private JSONObject get(String url) {
        lastCode = 0;
        try {
            String s = read(url, null);
            if (s == null || s.isEmpty() || s.equals("null")) return null;
            return new JSONObject(s);
        } catch (Throwable t) {
            Log.e(TAG, "get hata", t);
            return null;
        }
    }

    // ---------- YENİ YAYIN ----------
    private void checkPost() throws Exception {
        String s = read(FEED, null);
        if (s == null) return;
        JSONObject feed = new JSONObject(s).getJSONObject("feed");
        JSONArray entries = feed.optJSONArray("entry");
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
        if (last.isEmpty()) {
            sp.edit().putString("last_post", id).apply();
            return;
        }
        if (!last.equals(id)) {
            sp.edit().putString("last_post", id).apply();
            if (!MainActivity.foreground) {
                showTarget(
                    this,
                    5555,
                    "[YAYIN] Yeni Yayın",
                    "> " + title,
                    "stream",
                    null,
                    null,
                    postUrl,
                    false
                );
            }
        }
    }

    // ---------- YENİ SÜRÜM ----------
    private void checkUpdateNotification() throws Exception {
        String s = read("https://api.github.com/repos/" + REPO + "/releases/latest",
            "application/vnd.github+json");
        if (s == null) return;
        String tag = new JSONObject(s).optString("tag_name", "");
        if (tag.isEmpty() || !isNewer(tag, appVersion())) return;
        SharedPreferences sp = getSharedPreferences("anka", MODE_PRIVATE);
        if (!sp.getString("last_notified_version", "").equals(tag)) {
            sp.edit().putString("last_notified_version", tag).apply();
            show(
                this,
                9999,
                "[GÜNCELLEME] Yeni Sürüm: " + tag,
                "> Yeni sürüm hazır, hemen indir."
            );
        }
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

    // ---------- MESAJ / YORUM YANITI / ARKADAŞLIK ----------
    private void check() {
        SharedPreferences sp = getSharedPreferences("anka", MODE_PRIVATE);
        String user = sp.getString("user", "");
        if (user.isEmpty()) {
            Log.w(TAG, "user bos: site AnkaBridge.setUser cagirmamis");
            return;
        }

        String base = DB + "/notifications/" + Uri.encode(user) + ".json?orderBy=%22%24key%22";
        String prefKey = "last_" + user;
        String last = sp.getString(prefKey, "");
        Log.d(TAG, "check user=" + user + " last=" + last);

        if (last.isEmpty()) {
            JSONObject first = get(base + "&limitToLast=1");
            if (lastCode != 200) {
                Log.w(TAG, "ilk kontrol basarisiz code=" + lastCode + " (Firebase kurallarini kontrol et)");
                return;
            }
            String newest = "-";
            if (first != null) {
                Iterator<String> it = first.keys();
                if (it.hasNext()) newest = it.next();
            }
            sp.edit().putString(prefKey, newest).apply();
            Log.d(TAG, "baslangic noktasi kaydedildi: " + newest);
            return;
        }

        JSONObject res = get(base + "&startAt=%22" + Uri.encode(last) + "%22");
        if (lastCode != 200 || res == null) {
            Log.d(TAG, "yeni bildirim yok / code=" + lastCode);
            return;
        }

        List<String> keys = new ArrayList<>();
        Iterator<String> it = res.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (k != null && k.compareTo(last) > 0) keys.add(k);
        }
        if (keys.isEmpty()) return;
        Collections.sort(keys);
        sp.edit().putString(prefKey, keys.get(keys.size() - 1)).apply();

        if (MainActivity.foreground) return;

        long lastSeenTs = sp.getLong("last_seen_ts", 0L);

        List<String> unreadKeys = new ArrayList<>();
        for (String k : keys) {
            JSONObject o = res.optJSONObject(k);
            if (o == null) continue;
            long ts = o.optLong("ts", o.optLong("timestamp", 0L));
            if (ts > 0 && lastSeenTs > 0 && ts <= lastSeenTs) {
                continue;
            }
            unreadKeys.add(k);
        }

        if (unreadKeys.isEmpty()) return;

        if (unreadKeys.size() > 5) {
            show(this, 1, "[ANKA] Yeni Bildirimler", "> " + unreadKeys.size() + " yeni bildirimin var.");
            return;
        }
        for (String k : unreadKeys) {
            JSONObject o = res.optJSONObject(k);
            if (o == null) continue;
            String rawType = o.optString("type", "");
            String from = o.optString("from", o.optString("sender", o.optString("user", "Kullanıcı")));
            String cleanFrom = from == null ? "" : from.trim();
            String text = o.optString("text", o.optString("body", o.optString("message", "")));
            String streamId = o.optString("stream_id", o.optString("streamId", ""));
            String url = o.optString("url", "");

            String title, body, navType = "general";
            boolean canReply = false;

            if ("msg".equalsIgnoreCase(rawType)
                || "chat".equalsIgnoreCase(rawType)
                || "dm".equalsIgnoreCase(rawType)
                || "private_msg".equalsIgnoreCase(rawType)
                || "friend_msg".equalsIgnoreCase(rawType)) {
                String displaySender = cleanFrom.isEmpty() ? "Kullanıcı" : cleanFrom;
                title = "[" + displaySender + "] Kişisinde Mesaj Aldınız.";
                body = "> " + text;
                navType = "chat";
                canReply = !cleanFrom.isEmpty() && !"Kullanıcı".equals(cleanFrom);
            } else if ("stream".equalsIgnoreCase(rawType) || "live".equalsIgnoreCase(rawType)) {
                String displaySender = cleanFrom.isEmpty() ? "Yayıncı" : cleanFrom;
                title = "[YAYIN] " + displaySender;
                body = "> " + (text.isEmpty() ? "Canlı yayına başladı." : text);
                navType = "stream";
            } else if ("friend".equalsIgnoreCase(rawType)) {
                String displaySender = cleanFrom.isEmpty() ? "Kullanıcı" : cleanFrom;
                title = "[ARKADAŞLIK] " + displaySender;
                body = "> " + displaySender + " sana arkadaşlık isteği gönderdi.";
            } else if ("accepted".equalsIgnoreCase(rawType)) {
                String displaySender = cleanFrom.isEmpty() ? "Kullanıcı" : cleanFrom;
                title = "[ARKADAŞLIK] " + displaySender;
                body = "> " + displaySender + " arkadaşlık isteğini kabul etti.";
            } else if ("reply".equalsIgnoreCase(rawType)) {
                String displaySender = cleanFrom.isEmpty() ? "Kullanıcı" : cleanFrom;
                title = "[YANIT] " + displaySender;
                body = "> Yorumunu yanıtladı: " + text;
            } else {
                title = "[ANKA] Bildirim";
                body = "> " + text;
            }
            showTarget(this, k.hashCode(), title, body, navType, cleanFrom, streamId, url, canReply);
        }
    }

    static void show(Context ctx, int id, String title, String text) {
        showTarget(ctx, id, title, text, "general", null, null, null, false);
    }

    static void showTarget(
            Context ctx,
            int id,
            String title,
            String text,
            String navType,
            String sender,
            String streamId,
            String url,
            boolean canReply
    ) {
        try {
            NotificationManager nm =
                (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Anka Bildirimleri", NotificationManager.IMPORTANCE_HIGH));
            }
            Intent open = new Intent(ctx, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if (navType != null) open.putExtra(AnkaFirebaseService.EXTRA_TYPE, navType);
            if (sender != null) open.putExtra(AnkaFirebaseService.EXTRA_SENDER, sender);
            if (streamId != null) open.putExtra(AnkaFirebaseService.EXTRA_STREAM_ID, streamId);
            if (url != null && !url.isEmpty()) open.putExtra(EXTRA_URL, url);

            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent pi = PendingIntent.getActivity(ctx, id, open, flags);

            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_anka)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(pi)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true);

            if (canReply && sender != null && !sender.isEmpty()) {
                RemoteInput remoteInput = new RemoteInput.Builder(AnkaFirebaseService.KEY_REPLY_TEXT)
                    .setLabel(sender + " kişisine yanıt yaz...")
                    .build();

                Intent replyIntent = new Intent(ctx, NotificationReplyReceiver.class);
                replyIntent.putExtra(AnkaFirebaseService.EXTRA_NOTIF_ID, id);
                replyIntent.putExtra(AnkaFirebaseService.EXTRA_SENDER, sender);
                replyIntent.putExtra(AnkaFirebaseService.EXTRA_TYPE, "chat");

                int replyFlags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    replyFlags |= PendingIntent.FLAG_MUTABLE;
                }

                PendingIntent replyPi = PendingIntent.getBroadcast(
                    ctx,
                    id + 2000,
                    replyIntent,
                    replyFlags
                );

                NotificationCompat.Action replyAction = new NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_send,
                    "Yanıtla",
                    replyPi
                )
                    .addRemoteInput(remoteInput)
                    .setAllowGeneratedReplies(true)
                    .build();

                b.addAction(replyAction);
            }

            nm.notify(id, b.build());
            Log.d(TAG, "bildirim gosterildi: " + title);
        } catch (Throwable t) {
            Log.e(TAG, "bildirim gosterilemedi", t);
        }
    }
}
