package com.anka.oyunclub;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

import androidx.core.app.RemoteInput;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class NotificationReplyReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        final int notifId = intent.getIntExtra(AnkaFirebaseService.EXTRA_NOTIF_ID, 0);

        // Arama "Reddet"
        if (AnkaNotifier.ACTION_DECLINE.equals(intent.getAction())) {
            NotificationManager nm =
                (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(notifId);
            return;
        }

        Bundle results = RemoteInput.getResultsFromIntent(intent);
        if (results == null) return;
        CharSequence cs = results.getCharSequence(AnkaFirebaseService.KEY_REPLY_TEXT);
        if (cs == null) return;
        final String replyText = cs.toString().trim();
        if (replyText.isEmpty()) return;

        final String targetUser = intent.getStringExtra(AnkaFirebaseService.EXTRA_SENDER);
        SharedPreferences sp = app.getSharedPreferences("anka", Context.MODE_PRIVATE);
        final String currentUser = sp.getString("user", "");

        final PendingResult pending = goAsync();
        new Thread(() -> {
            boolean ok = false;
            try {
                ok = send(currentUser, targetUser, replyText);
            } catch (Throwable ignored) {
            }
            try {
                NotificationManager nm =
                    (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
                if (ok) {
                    // Dönen yükleme göstergesi kapansın, kısa süre "Gönderildi" görünsün, sonra kapansın
                    AnkaNotifier.ensureChannels(app);
                    androidx.core.app.NotificationCompat.Builder b =
                        new androidx.core.app.NotificationCompat.Builder(app, AnkaNotifier.CH_GENERAL)
                            .setSmallIcon(R.drawable.ic_stat_anka)
                            .setContentTitle(targetUser == null || targetUser.isEmpty() ? "Sohbet" : targetUser)
                            .setContentText("Gönderildi: " + replyText)
                            .setOnlyAlertOnce(true)
                            .setAutoCancel(true);
                    if (nm != null) {
                        nm.notify(notifId, b.build());
                        Thread.sleep(1800);
                        nm.cancel(notifId);
                    }
                } else {
                    // Başarısız: bildirimi geri getir, Yanıtla tuşu tekrar çıksın
                    AnkaNotifier.post(app, notifId,
                        targetUser == null ? "Sohbet" : targetUser,
                        "Gönderilemedi, tekrar dene: " + replyText,
                        "chat", targetUser, null, null);
                }
            } catch (Throwable ignored) {
            } finally {
                pending.finish();
            }
        }).start();
    }

    private boolean send(String fromUser, String toUser, String text) throws Exception {
        if (toUser == null || toUser.isEmpty() || fromUser == null || fromUser.isEmpty()) return false;

        // NOT: Yol sitenin sohbet yapısıyla aynı olmalı (bkz. aşağıdaki not)
        String url = "https://anka-apk-default-rtdb.firebaseio.com/messages/"
            + Uri.encode(toUser) + ".json";

        JSONObject o = new JSONObject();
        o.put("from", fromUser);
        o.put("to", toUser);
        o.put("text", text);
        o.put("ts", System.currentTimeMillis());

        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream os = c.getOutputStream()) {
                os.write(o.toString().getBytes("UTF-8"));
            }
            int code = c.getResponseCode();
            return code >= 200 && code < 300;
        } finally {
            c.disconnect();
        }
    }
}
