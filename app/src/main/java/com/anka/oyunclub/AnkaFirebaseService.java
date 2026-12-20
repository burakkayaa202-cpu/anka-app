package com.anka.oyunclub;

import android.content.SharedPreferences;
import android.net.Uri;

import androidx.annotation.NonNull;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

public class AnkaFirebaseService extends FirebaseMessagingService {

    public static final String CHANNEL_ID = AnkaNotifier.CH_GENERAL;
    public static final String KEY_REPLY_TEXT = "key_reply_text";
    public static final String EXTRA_TYPE = "notif_type";
    public static final String EXTRA_SENDER = "notif_sender";
    public static final String EXTRA_STREAM_ID = "notif_stream_id";
    public static final String EXTRA_NOTIF_ID = "notif_id";
    private static final String PREFS = "anka";

    @Override
    public void onNewToken(@NonNull String token) {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        sp.edit().putString("fcm_token", token).apply();
        String user = sp.getString("user", "");
        if (!user.isEmpty()) saveTokenToFirebase(user, token);
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage msg) {
        // Uygulama açıkken sistem bildirimi çıkarma.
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
        if (empty(title)) title = AnkaNotifier.defaultTitle(type, sender);
        if (empty(body)) body = AnkaNotifier.defaultBody(type);

        String eventId = first(data, "event_id",
            first(data, "notification_id", first(data, "notif_id", msg.getMessageId())));

        AnkaNotifier.deliver(this, eventId, title, body, type, sender, streamId, url);
    }

    private static String first(Map<String, String> data, String key, String fallback) {
        String value = data.get(key);
        return empty(value) ? fallback : value.trim();
    }

    private static boolean empty(String value) {
        return value == null || value.trim().isEmpty();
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
                    out.write(("\"" + token + "\"").getBytes("UTF-8"));
                }
                connection.getResponseCode();
            } catch (Throwable ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }
}
