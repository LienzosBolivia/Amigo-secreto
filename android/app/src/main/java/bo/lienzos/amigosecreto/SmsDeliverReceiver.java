package bo.lienzos.amigosecreto;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.LinkedHashMap;
import java.util.Map;

public class SmsDeliverReceiver extends BroadcastReceiver {

    private static final String CHANNEL_ID = "incoming_sms";

    private static final class IncomingBucket {
        final String address;
        final StringBuilder body = new StringBuilder();
        long timestampMs;

        IncomingBucket(String address, long timestampMs) {
            this.address = address;
            this.timestampMs = timestampMs;
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) {
            return;
        }
        SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null || messages.length == 0) {
            return;
        }

        Map<String, IncomingBucket> grouped = new LinkedHashMap<String, IncomingBucket>();
        for (int i = 0; i < messages.length; i++) {
            SmsMessage msg = messages[i];
            if (msg == null) {
                continue;
            }
            String addr = msg.getOriginatingAddress();
            if (addr == null) {
                addr = "";
            }
            IncomingBucket bucket = grouped.get(addr);
            if (bucket == null) {
                bucket = new IncomingBucket(addr, msg.getTimestampMillis());
                grouped.put(addr, bucket);
            }
            String part = msg.getMessageBody();
            if (part != null) {
                bucket.body.append(part);
            }
        }

        int subId = intent.getIntExtra("subscription", -1);
        long now = System.currentTimeMillis();

        for (Map.Entry<String, IncomingBucket> entry : grouped.entrySet()) {
            IncomingBucket bucket = entry.getValue();
            String fullBody = bucket.body.toString();
            try {
                ContentValues values = new ContentValues();
                values.put(Telephony.Sms.ADDRESS, bucket.address);
                values.put(Telephony.Sms.BODY, fullBody);
                values.put(Telephony.Sms.DATE, Long.valueOf(now));
                values.put(Telephony.Sms.DATE_SENT, Long.valueOf(bucket.timestampMs > 0 ? bucket.timestampMs : now));
                values.put(Telephony.Sms.READ, Integer.valueOf(0));
                values.put(Telephony.Sms.SEEN, Integer.valueOf(0));
                values.put(Telephony.Sms.TYPE, Integer.valueOf(Telephony.Sms.MESSAGE_TYPE_INBOX));
                if (subId >= 0) {
                    values.put(Telephony.Sms.SUBSCRIPTION_ID, Integer.valueOf(subId));
                }
                context.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI, values);
            } catch (Exception ignored) {
            }

            postNotification(context, bucket.address, fullBody);
        }
    }

    private static void postNotification(Context context, String address, String body) {
        if (Build.VERSION.SDK_INT >= 33) {
            if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        }
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        "SMS entrantes",
                        NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription("Notifica SMS recibidos mientras Amigo Secreto tiene el rol SMS temporal.");
                nm.createNotificationChannel(channel);
            }

            Intent openApp = new Intent(context, MainActivity.class);
            openApp.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(
                    context,
                    (int) (System.currentTimeMillis() & 0x7fffffff),
                    openApp,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            String title = (address != null && !address.isEmpty()) ? "SMS de " + address : "Nuevo SMS recibido";
            String snippet = body != null ? body : "";

            Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(context, CHANNEL_ID)
                    : new Notification.Builder(context);

            builder.setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setContentTitle(title)
                    .setContentText(snippet)
                    .setStyle(new Notification.BigTextStyle().bigText(snippet))
                    .setAutoCancel(true)
                    .setContentIntent(pi);

            nm.notify((int) (System.currentTimeMillis() & 0x7fffffff), builder.build());
        } catch (Exception ignored) {
        }
    }
}
