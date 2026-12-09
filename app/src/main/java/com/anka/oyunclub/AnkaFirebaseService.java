package com.anka.oyunclub;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;\nimport android.graphics.Color;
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
    public static final String EXTRA_TYPE = "notif_type";         // "chat" veya "stream"
    public static final String EXTRA_SENDER = "notif_sender";     // örn: "ahmet"
    public static final String EXTRA_STREAM_ID = "notif_stream_id"; // örn: "yayin_123"
    public static final String EXTRA_NOTIF_ID = "notif_id";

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
        // Uygulama ön plandaysa bildirim gösterme
        if (MainActivity.foreground) {
            return;
        }

        Map<String, String> data = msg.getData();

        String type = data.get("type");
        if (type == null) type = "general";

        String sender = data.get("sender");
        if (sender == null) sender = "";

        String streamId = data.get("stream_id");
        if (streamId == null) streamId = "";

        String title = data.get("title");
        if (title == null && msg.getNotification() != null) {
            title = msg.getNotification().getTitle();
        }
        if (title == null || title.isEmpty()) {
            title = "🔔 Anka";
        }

        String body = data.get("body");
        if (body == null && msg.getNotification() != null) {
            body = msg.getNotification().getBody();
        }
        if (body == null) {
            body = "";
        }

        int notifId = (int) (System.currentTimeMillis() & 0x7fffffff);
        showRichNotification(this, notifId, title, body, type, sender, streamId);
    }

    public static void showRichNotification(
            Context context,
            int notifId,
            String title,
            String body,
            String type,
            String sender,
            String streamId
    ) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Anka Bildirimleri",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Sohbet, yayın ve oyun bildirimleri");
            manager.createNotificationChannel(channel);
        }

        // Bildirime tıklanınca açılacak hedef ekran
        Intent targetIntent = buildTargetIntent(context, type, sender, streamId);
        targetIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        PendingIntent contentPendingIntent = PendingIntent.getActivity(
                context,
                notifId,
                targetIntent,
                flags
        );

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(contentPendingIntent);

        // Sohbet bildirimi ise "Yanıtla" (RemoteInput) aksiyonu ekle
        if ("chat".equalsIgnoreCase(type) && !sender.isEmpty()) {
            RemoteInput remoteInput = new RemoteInput.Builder(KEY_REPLY_TEXT)
                    .setLabel(sender + " kişisine yanıt yaz...")
                    .build();

            Intent replyIntent = new Intent(context, NotificationReplyReceiver.class);
            replyIntent.putExtra(EXTRA_NOTIF_ID, notifId);
            replyIntent.putExtra(EXTRA_SENDER, sender);
            replyIntent.putExtra(EXTRA_TYPE, type);

            int replyFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                replyFlags |= PendingIntent.FLAG_MUTABLE;
            }

            PendingIntent replyPendingIntent = PendingIntent.getBroadcast(
                    context,
                    notifId + 1000,
                    replyIntent,
                    replyFlags
            );

            NotificationCompat.Action replyAction = new NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_send,
                    "Yanıtla",
                    replyPendingIntent
            )
                    .addRemoteInput(remoteInput)
                    .setAllowGeneratedReplies(true)
                    .build();

            builder.addAction(replyAction);
        }

        if (manager != null) {
            manager.notify(notifId, builder.build());
        }
    }

    private static int resolveThemeColor(Context context) {
        String value = context.getSharedPreferences("anka", Context.MODE_PRIVATE)
                .getString("notification_theme", "#6C63FF");
        try {
            if (value != null && value.matches("#[0-9a-fA-F]{6}")) return Color.parseColor(value);
        } catch (Throwable ignored) { }
        return Color.parseColor("#6C63FF");
    }

    private static Intent buildTargetIntent(Context context, String type, String sender, String streamId) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.putExtra(EXTRA_TYPE, type);
        intent.putExtra(EXTRA_SENDER, sender);
        intent.putExtra(EXTRA_STREAM_ID, streamId);

        // Ayrı Activity sınıfların varsa burayı kendi ekranlarına bağlayabilirsin:
        // if ("chat".equalsIgnoreCase(type)) {
        //     Intent chatIntent = new Intent(context, ChatActivity.class);
        //     chatIntent.putExtra("username", sender);
        //     return chatIntent;
        // } else if ("stream".equalsIgnoreCase(type)) {
        //     Intent streamIntent = new Intent(context, StreamActivity.class);
        //     streamIntent.putExtra("stream_id", streamId);
        //     return streamIntent;
        // }

        return intent;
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
