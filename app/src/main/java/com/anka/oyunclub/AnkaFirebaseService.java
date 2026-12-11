package com.anka.oyunclub;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.RemoteInput;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

public class AnkaFirebaseService extends FirebaseMessagingService {

    public static final String CHANNEL_ID = "anka_notifications_channel";
    public static final String KEY_REPLY_TEXT = "key_reply_text";
    public static final String EXTRA_TYPE = "notif_type";
    public static final String EXTRA_SENDER = "notif_sender";
    public static final String EXTRA_STREAM_ID = "notif_stream_id";
    public static final String EXTRA_NOTIF_ID = "notif_id";
    private static final String PREFS = "anka";
    private static final long DEDUPE_WINDOW_MS = 24L * 60L * 60L * 1000L;

    @Override
    public void onNewToken(@NonNull String token) {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        sp.edit().putString("fcm_token", token).apply();
        String user = sp.getString("user", "");
        if (!user.isEmpty()) saveTokenToFirebase(user, token);
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage msg) {
        // Ön planda uygulama içi kullanım sırasında sistem bildirimi çıkarma.
        if (MainActivity.foreground) return;

        Map<String, String> data = msg.getData();
        String type = first(data, "type", "general");
        String sender = first(data, "sender", first(data, "from", ""));
        String streamId = first(data, "stream_id", first(data, "streamId", ""));
        String url = first(data, "url", first(data, "link", ""));

        String title = data.get("title");
        String body = data.get("body");
        if (msg.getNotification() != null) {
            if (empty(title)) title = msg.getNotification().getTitle();
            if (empty(body)) body = msg.getNotification().getBody();
        }
        if (empty(title)) title = titleFor(type, sender);
        if (body == null) body = "";

        // Aynı Firebase olayı tekrar teslim edilirse ikinci bildirimi bastır.
        String eventId = first(data, "event_id",
                first(data, "notification_id", first(data, "notif_id", msg.getMessageId())));
        int notifId = notificationId(eventId);
        if (alreadyDisplayed(eventId)) return;

        showRichNotification(this, notifId, title, body, type, sender, streamId, url);
    }

    private static String first(Map<String, String> data, String key, String fallback) {
        String value = data.get(key);
        return empty(value) ? fallback : value.trim();
    }

    private static boolean empty(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String titleFor(String type, String sender) {
        String who = empty(sender) ? "Anka" : sender;
        if ("chat".equalsIgnoreCase(type) || "message".equalsIgnoreCase(type)
                || "msg".equalsIgnoreCase(type)) return who + " sana mesaj gönderdi";
        if ("stream".equalsIgnoreCase(type) || "live".equalsIgnoreCase(type))
            return who + " canlı yayında";
        if ("reply".equalsIgnoreCase(type) || "comment_reply".equalsIgnoreCase(type))
            return who + " yorumuna yanıt verdi";
        if ("menu".equalsIgnoreCase(type) || "announcement".equalsIgnoreCase(type)
                || "new_menu".equalsIgnoreCase(type)) return "Anka • Yeni duyuru";
        return "Anka • Yeni bildirim";
    }

    private boolean alreadyDisplayed(String eventId) {
        if (empty(eventId)) return false;
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        String key = "fcm_seen_" + Integer.toHexString(eventId.hashCode());
        long now = System.currentTimeMillis();
        long previous = sp.getLong(key, 0L);
        if (previous > 0L && now - previous < DEDUPE_WINDOW_MS) return true;
        sp.edit().putLong(key, now).apply();
        return false;
    }

    private static int notificationId(String eventId) {
        if (empty(eventId)) return (int) (System.currentTimeMillis() & 0x7fffffff);
        return (eventId.hashCode() & 0x7fffffff);
    }

    public static void showRichNotification(
            Context context, int notifId, String title, String body,
            String type, String sender, String streamId, String url) {
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Anka Bildirimleri", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Mesajlar, yayınlar, yorum yanıtları ve duyurular");
            channel.enableVibration(true);
            manager.createNotificationChannel(channel);
        }

        Intent targetIntent = buildTargetIntent(context, type, sender, streamId, url);
        targetIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            flags |= PendingIntent.FLAG_IMMUTABLE;

        PendingIntent contentIntent = PendingIntent.getActivity(
                context, notifId, targetIntent, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_anka)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle()
                        .setBigContentTitle(title)
                        .bigText(body)
                        .setSummaryText("Anka"))
                .setSubText("Anka")
                .setCategory(categoryFor(type))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentIntent);

        // Mesajlarda Android'in bildirimden doğrudan yanıt özelliği.
        if (isChat(type) && !empty(sender)) {
            RemoteInput remoteInput = new RemoteInput.Builder(KEY_REPLY_TEXT)
                    .setLabel(sender + " kişisine yanıt yaz...")
                    .build();

            Intent replyIntent = new Intent(context, NotificationReplyReceiver.class);
            replyIntent.putExtra(EXTRA_NOTIF_ID, notifId);
            replyIntent.putExtra(EXTRA_SENDER, sender);
            replyIntent.putExtra(EXTRA_TYPE, "chat");

            int replyFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                replyFlags |= PendingIntent.FLAG_MUTABLE;

            PendingIntent replyPendingIntent = PendingIntent.getBroadcast(
                    context, notifId + 1000, replyIntent, replyFlags);

            builder.addAction(new NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_send, "Yanıtla", replyPendingIntent)
                    .addRemoteInput(remoteInput)
                    .setAllowGeneratedReplies(true)
                    .build());
        }

        manager.notify(notifId, builder.build());
    }

    private static boolean isChat(String type) {
        return "chat".equalsIgnoreCase(type) || "message".equalsIgnoreCase(type)
                || "msg".equalsIgnoreCase(type) || "dm".equalsIgnoreCase(type)
                || "private_msg".equalsIgnoreCase(type) || "friend_msg".equalsIgnoreCase(type);
    }

    private static String categoryFor(String type) {
        if (isChat(type)) return NotificationCompat.CATEGORY_MESSAGE;
        if ("stream".equalsIgnoreCase(type) || "live".equalsIgnoreCase(type))
            return NotificationCompat.CATEGORY_EVENT;
        return NotificationCompat.CATEGORY_SOCIAL;
    }

    private static Intent buildTargetIntent(
            Context context, String type, String sender, String streamId, String url) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra(EXTRA_TYPE, type);
        intent.putExtra(EXTRA_SENDER, sender);
        intent.putExtra(EXTRA_STREAM_ID, streamId);
        if (!empty(url)) intent.putExtra(AnkaNotifyJob.EXTRA_URL, url);
        return intent;
    }

    public static void saveTokenToFirebase(String user, String token) {
        if (empty(user) || empty(token)) return;
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                String endpoint = "https://anka-apk-default-rtdb.firebaseio.com/fcm_tokens/"
                        + Uri.encode(user) + ".json";
                connection = (HttpURLConnection) new URL(endpoint).openConnection();
                connection.setRequestMethod("PUT");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(("\\"" + token + "\\"").getBytes("UTF-8"));
                }
                connection.getResponseCode();
            } catch (Throwable ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }
}
