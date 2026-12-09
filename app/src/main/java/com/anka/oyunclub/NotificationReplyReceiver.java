package com.anka.oyunclub;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import androidx.core.app.NotificationCompat;
import androidx.core.app.RemoteInput;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class NotificationReplyReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        Bundle remoteInputResults = RemoteInput.getResultsFromIntent(intent);
        if (remoteInputResults == null) return;

        CharSequence replyCharSeq = remoteInputResults.getCharSequence(AnkaFirebaseService.KEY_REPLY_TEXT);
        if (replyCharSeq == null) return;

        String replyText = replyCharSeq.toString().trim();
        if (replyText.isEmpty()) return;

        int notifId = intent.getIntExtra(AnkaFirebaseService.EXTRA_NOTIF_ID, 0);
        String targetUser = intent.getStringExtra(AnkaFirebaseService.EXTRA_SENDER);

        SharedPreferences sp = context.getSharedPreferences("anka", Context.MODE_PRIVATE);
        String currentUser = sp.getString("user", "");

        // Mesajı Firebase Realtime Database'e gönder (kendi mesaj düğüm yoluna göre uyarlayabilirsin)
        sendChatMessageToFirebase(currentUser, targetUser, replyText);

        // Bildirimi "Gönderildi" olarak güncelleyip kapat
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            NotificationCompat.Builder repliedBuilder =
                    new NotificationCompat.Builder(context, AnkaFirebaseService.CHANNEL_ID)
                            .setSmallIcon(R.mipmap.ic_launcher)
                            .setContentTitle(targetUser != null && !targetUser.isEmpty() ? targetUser : "Sohbet")
                            .setContentText("Gönderildi: " + replyText)
                            .setTimeoutAfter(1500);
            manager.notify(notifId, repliedBuilder.build());
            manager.cancel(notifId);
        }
    }

    private void sendChatMessageToFirebase(String fromUser, String toUser, String text) {
        if (toUser == null || toUser.isEmpty()) return;
        new Thread(() -> {
            try {
                // Örnek sohbet düğümü: /messages/{alici}.json
                String url = "https://anka-apk-default-rtdb.firebaseio.com/messages/"
                        + Uri.encode(toUser) + ".json";
                String jsonPayload = "{\"from\":\"" + escapeJson(fromUser)
                        + "\",\"to\":\"" + escapeJson(toUser)
                        + "\",\"text\":\"" + escapeJson(text)
                        + "\",\"ts\":" + System.currentTimeMillis() + "}";

                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream os = c.getOutputStream()) {
                    os.write(jsonPayload.getBytes("UTF-8"));
                }
                c.getResponseCode();
                c.disconnect();
            } catch (Throwable ignored) { }
        }).start();
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "");
    }
}
