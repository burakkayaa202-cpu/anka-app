package com.anka.oyunclub;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.RemoteInput;

import java.util.Locale;
import java.util.Map;

/** Tüm bildirimler (FCM + job) buradan geçer: tek kanal, tek dedupe, tek tasarım. */
public final class AnkaNotifier {
    private AnkaNotifier() { }

    public static final String CH_GENERAL = "anka_general_v3";
    public static final String CH_CALLS = "anka_calls_v3";
    public static final String ACTION_DECLINE = "com.anka.oyunclub.ACTION_DECLINE";

    private static final String TAG = "ANKA";
    private static final String SEEN_PREFS = "anka_notif_seen";
    private static final long EVENT_TTL_MS = 24L * 60L * 60L * 1000L;
    private static final long CONTENT_TTL_MS = 60L * 1000L;
    private static final long CALL_TIMEOUT_MS = 45L * 1000L;
    private static final long[] CALL_VIBRATION = {0, 900, 400, 900, 400, 900};
    private static final long[] MSG_VIBRATION = {0, 250, 150, 250};

    // ---------- Tip yardımcıları ----------
    private static boolean empty(String s) { return s == null || s.trim().isEmpty(); }

    public static boolean isChat(String type) {
        return "chat".equalsIgnoreCase(type) || "message".equalsIgnoreCase(type)
            || "msg".equalsIgnoreCase(type) || "dm".equalsIgnoreCase(type)
            || "private_msg".equalsIgnoreCase(type) || "friend_msg".equalsIgnoreCase(type);
    }

    public static boolean isCall(String type) {
        if (type == null) return false;
        String t = type.toLowerCase(Locale.ROOT);
        return t.contains("call") || t.contains("arama");
    }

    private static boolean isVideoCall(String type) {
        String t = type == null ? "" : type.toLowerCase(Locale.ROOT);
        return t.contains("video") || t.contains("goruntulu") || t.contains("görüntülü");
    }

    private static String categoryFor(String type) {
        if (isCall(type)) return NotificationCompat.CATEGORY_CALL;
        if (isChat(type)) return NotificationCompat.CATEGORY_MESSAGE;
        if ("stream".equalsIgnoreCase(type) || "live".equalsIgnoreCase(type))
            return NotificationCompat.CATEGORY_EVENT;
        return NotificationCompat.CATEGORY_SOCIAL;
    }

    public static String defaultTitle(String type, String sender) {
        String who = empty(sender) ? "Anka" : sender;
        if (isCall(type)) return who + " seni arıyor";
        if (isChat(type)) return who + " sana mesaj gönderdi";
        if ("stream".equalsIgnoreCase(type) || "live".equalsIgnoreCase(type))
            return who + " canlı yayında";
        if ("reply".equalsIgnoreCase(type) || "comment_reply".equalsIgnoreCase(type))
            return who + " yorumuna yanıt verdi";
        if ("menu".equalsIgnoreCase(type) || "announcement".equalsIgnoreCase(type)
            || "new_menu".equalsIgnoreCase(type)) return "Anka • Yeni duyuru";
        return "Anka • Yeni bildirim";
    }

    public static String defaultBody(String type) {
        if (isCall(type)) return isVideoCall(type) ? "Gelen görüntülü arama" : "Gelen sesli arama";
        return "";
    }

    // ---------- Kanallar ----------
    public static void ensureChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm =
                (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            // Eski kanalları temizle
            for (String old : new String[]{"anka_bildirim", "anka_notifications_channel",
                                           "anka_general_v2", "anka_calls_v2"}) {
                if (nm.getNotificationChannel(old) != null) nm.deleteNotificationChannel(old);
            }

            if (nm.getNotificationChannel(CH_GENERAL) == null) {
                NotificationChannel g = new NotificationChannel(
                    CH_GENERAL, "Anka Bildirimleri", NotificationManager.IMPORTANCE_HIGH);
                g.setDescription("Mesajlar, yayınlar, yorum yanıtları ve duyurular");
                g.enableVibration(true);
                g.setVibrationPattern(MSG_VIBRATION);
                g.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                nm.createNotificationChannel(g);
            }

            if (nm.getNotificationChannel(CH_CALLS) == null) {
                NotificationChannel c = new NotificationChannel(
                    CH_CALLS, "Anka Aramaları", NotificationManager.IMPORTANCE_HIGH);
                c.setDescription("Gelen sesli ve görüntülü aramalar");
                c.enableVibration(true);
                c.setVibrationPattern(CALL_VIBRATION);
                c.enableLights(true);
                c.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
                AudioAttributes aa = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
                c.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), aa);
                nm.createNotificationChannel(c);
            }
        } catch (Throwable t) {
            Log.e(TAG, "kanal olusturulamadi", t);
        }
    }

    // ---------- Dedupe ----------
    private static synchronized boolean isDuplicate(Context ctx, String dedupeId, String fingerprint) {
        SharedPreferences sp = ctx.getSharedPreferences(SEEN_PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        String ek = empty(dedupeId) ? null : "e_" + Integer.toHexString(dedupeId.hashCode());
        String ck = "c_" + Integer.toHexString(fingerprint.hashCode());

        if (ek != null && now - sp.getLong(ek, 0L) < EVENT_TTL_MS) return true;
        if (now - sp.getLong(ck, 0L) < CONTENT_TTL_MS) return true;

        SharedPreferences.Editor ed = sp.edit();
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            Object v = e.getValue();
            if (v instanceof Long && now - (Long) v > EVENT_TTL_MS) ed.remove(e.getKey());
        }
        if (ek != null) ed.putLong(ek, now);
        ed.putLong(ck, now);
        ed.apply();
        return false;
    }

    /** FCM gibi tekrar teslim edilebilen kaynaklar için: dedupe + göster. */
    public static void deliver(Context ctx, String dedupeId, String title, String body,
                               String type, String sender, String streamId, String url) {
        String fp = String.valueOf(type) + "|" + String.valueOf(sender) + "|" + title + "|" + body;
        if (isDuplicate(ctx, dedupeId, fp)) {
            Log.d(TAG, "tekrar bildirim bastirildi: " + title);
            return;
        }
        post(ctx, fp.hashCode() & 0x7fffffff, title, body, type, sender, streamId, url);
    }

    // ---------- Gösterim ----------
    private static int immutableFlag() {
        return Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
    }

    public static void post(Context ctx, int id, String title, String body,
                            String type, String sender, String streamId, String url) {
        try {
            NotificationManager nm =
                (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            ensureChannels(ctx);

            final boolean call = isCall(type);
            final boolean chat = isChat(type);
            if (body == null) body = "";

            String navType = call ? "call" : chat ? "chat" : (empty(type) ? "general" : type);

            Intent open = new Intent(ctx, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            open.putExtra(AnkaFirebaseService.EXTRA_TYPE, navType);
            if (!empty(sender)) open.putExtra(AnkaFirebaseService.EXTRA_SENDER, sender);
            if (!empty(streamId)) open.putExtra(AnkaFirebaseService.EXTRA_STREAM_ID, streamId);
            if (!empty(url)) open.putExtra(AnkaNotifyJob.EXTRA_URL, url);
            PendingIntent contentPi = PendingIntent.getActivity(
                ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT | immutableFlag());

            NotificationCompat.Builder b =
                new NotificationCompat.Builder(ctx, call ? CH_CALLS : CH_GENERAL)
                    .setSmallIcon(R.drawable.ic_stat_anka)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                    .setCategory(categoryFor(type))
                    .setContentIntent(contentPi)
                    .setAutoCancel(true)
                    .setVisibility(call ? NotificationCompat.VISIBILITY_PUBLIC
                                        : NotificationCompat.VISIBILITY_PRIVATE)
                    .setPriority(call ? NotificationCompat.PRIORITY_MAX
                                      : NotificationCompat.PRIORITY_HIGH)
                    .setOnlyAlertOnce(!call);

            // Android 7.1 ve altı: kanal yok, ses/titreşim bildirimde verilir
            if (Build.VERSION.SDK_INT < 26) {
                if (call) {
                    b.setVibrate(CALL_VIBRATION);
                    b.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
                } else {
                    b.setDefaults(NotificationCompat.DEFAULT_ALL);
                }
            }

            if (call) {
                b.setTimeoutAfter(CALL_TIMEOUT_MS);
                b.addAction(new NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_call, "Aç", contentPi).build());

                Intent decline = new Intent(ctx, NotificationReplyReceiver.class);
                decline.setAction(ACTION_DECLINE);
                decline.putExtra(AnkaFirebaseService.EXTRA_NOTIF_ID, id);
                PendingIntent declinePi = PendingIntent.getBroadcast(
                    ctx, id + 3000, decline, PendingIntent.FLAG_UPDATE_CURRENT | immutableFlag());
                b.addAction(new NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel, "Reddet", declinePi).build());
            }

            if (chat && !empty(sender)) {
                RemoteInput remoteInput = new RemoteInput.Builder(AnkaFirebaseService.KEY_REPLY_TEXT)
                    .setLabel(sender + " kişisine yanıt yaz...")
                    .build();

                Intent replyIntent = new Intent(ctx, NotificationReplyReceiver.class);
                replyIntent.putExtra(AnkaFirebaseService.EXTRA_NOTIF_ID, id);
                replyIntent.putExtra(AnkaFirebaseService.EXTRA_SENDER, sender);
                replyIntent.putExtra(AnkaFirebaseService.EXTRA_TYPE, "chat");

                int replyFlags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 31) replyFlags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent replyPi = PendingIntent.getBroadcast(
                    ctx, id + 1000, replyIntent, replyFlags);

                b.addAction(new NotificationCompat.Action.Builder(
                        android.R.drawable.ic_menu_send, "Yanıtla", replyPi)
                    .addRemoteInput(remoteInput)
                    .setAllowGeneratedReplies(true)
                    .build());
            }

            Notification n = b.build();
            if (call) n.flags |= Notification.FLAG_INSISTENT; // süre dolana kadar zil/titreşim tekrar eder
            nm.notify(id, n);
            Log.d(TAG, "bildirim gosterildi: " + title);
        } catch (Throwable t) {
            Log.e(TAG, "bildirim gosterilemedi", t);
        }
    }
}
