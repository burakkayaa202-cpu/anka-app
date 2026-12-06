package com.anka.oyunclub;

import android.content.SharedPreferences;
import android.net.Uri;
import androidx.annotation.NonNull;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class AnkaFirebaseService extends FirebaseMessagingService {

    @Override
    public void onNewToken(@NonNull String token) {
        SharedPreferences sp = getSharedPreferences("anka", MODE_PRIVATE);
        sp.edit().putString("fcm_token", token).apply();
        String user = sp.getString("user", "");
        if (!user.isEmpty()) {
            saveTokenToFirebase(user, token);
        }
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage msg) {
        if (MainActivity.foreground) return; // Uygulama açıksa site kendisi gösterir
        String title = msg.getNotification() != null && msg.getNotification().getTitle() != null
            ? msg.getNotification().getTitle() : "🔔 Anka";
        String body = msg.getNotification() != null && msg.getNotification().getBody() != null
            ? msg.getNotification().getBody() : "";
        AnkaNotifyJob.show(this, (int) (System.currentTimeMillis() & 0x7fffffff), title, body);
    }

    public static void saveTokenToFirebase(String user, String token) {
        if (user == null || user.isEmpty() || token == null || token.isEmpty()) return;
        new Thread(() -> {
            try {
                String url = "https://anka-apk-default-rtdb.firebaseio.com/fcm_tokens/"
                    + Uri.encode(user) + ".json";
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setRequestMethod("PUT");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream os = c.getOutputStream()) {
                    os.write(("\"" + token + "\"").getBytes("UTF-8"));
                }
                c.getResponseCode();
                c.disconnect();
            } catch (Throwable ignored) { }
        }).start();
    }
}
