package bo.lienzos.amigosecreto;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class SmsSender {

    public static final class SimOption {
        private final int subscriptionId;
        private final String label;

        public SimOption(int subscriptionId, String label) {
            this.subscriptionId = subscriptionId;
            this.label = label;
        }

        public int getSubscriptionId() {
            return subscriptionId;
        }

        public String getLabel() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final AtomicInteger REQUEST_CODE_SEQ = new AtomicInteger(1000);

    private SmsSender() {
    }

    public static List<SimOption> getActiveSims(Context context) {
        List<SimOption> options = new ArrayList<SimOption>();
        options.add(new SimOption(-1, "SIM predeterminada del teléfono"));

        if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return options;
        }

        try {
            SubscriptionManager subMgr = (SubscriptionManager) context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            if (subMgr == null) {
                return options;
            }
            List<SubscriptionInfo> list = subMgr.getActiveSubscriptionInfoList();
            if (list != null) {
                for (int i = 0; i < list.size(); i++) {
                    SubscriptionInfo info = list.get(i);
                    int slot = info.getSimSlotIndex() + 1;
                    CharSequence carrier = info.getCarrierName();
                    CharSequence display = info.getDisplayName();
                    String name = (carrier != null && carrier.length() > 0)
                            ? carrier.toString()
                            : (display != null && display.length() > 0 ? display.toString() : "Operadora");
                    options.add(new SimOption(info.getSubscriptionId(), "SIM " + slot + " · " + name));
                }
            }
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {
        }
        return options;
    }

    public static void sendSms(
            Context context,
            String sendId,
            String normalizedPhone,
            String body,
            int subscriptionId) {
        if (!SmsRoleHelper.isDefaultSmsApp(context)) {
            throw new IllegalStateException(
                    "Activa primero el rol SMS temporal para que el mensaje no se guarde en tu historial.");
        }
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            throw new IllegalStateException("Falta el permiso SEND_SMS.");
        }

        SmsManager smsManager = resolveSmsManager(context, subscriptionId);
        if (smsManager == null) {
            throw new IllegalStateException("No se pudo acceder al servicio SMS de este dispositivo.");
        }

        long now = System.currentTimeMillis();
        SmsHistoryCleaner.getInstance().recordSent(normalizedPhone, body, now - 5000L);

        ArrayList<String> parts = smsManager.divideMessage(body);
        if (parts == null || parts.isEmpty()) {
            parts = new ArrayList<String>();
            parts.add(body);
        }

        int partCount = parts.size();
        SmsStatusBus.getInstance().expect(sendId, partCount);

        ArrayList<PendingIntent> sentIntents = new ArrayList<PendingIntent>(partCount);
        ArrayList<PendingIntent> deliveryIntents = new ArrayList<PendingIntent>(partCount);

        for (int i = 0; i < partCount; i++) {
            sentIntents.add(buildStatusPendingIntent(
                    context, SmsStatusReceiver.ACTION_SENT, sendId, i, partCount));
            deliveryIntents.add(buildStatusPendingIntent(
                    context, SmsStatusReceiver.ACTION_DELIVERED, sendId, i, partCount));
        }

        if (partCount == 1) {
            smsManager.sendTextMessage(
                    normalizedPhone,
                    null,
                    parts.get(0),
                    sentIntents.get(0),
                    deliveryIntents.get(0));
        } else {
            smsManager.sendMultipartTextMessage(
                    normalizedPhone,
                    null,
                    parts,
                    sentIntents,
                    deliveryIntents);
        }
    }

    private static PendingIntent buildStatusPendingIntent(
            Context context,
            String actionType,
            String sendId,
            int partIndex,
            int partCount) {
        Intent intent = new Intent(context, SmsStatusReceiver.class);
        intent.putExtra(SmsStatusReceiver.EXTRA_ACTION_TYPE, actionType);
        intent.putExtra(SmsStatusReceiver.EXTRA_SEND_ID, sendId);
        intent.putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, partIndex);
        intent.putExtra(SmsStatusReceiver.EXTRA_PART_COUNT, partCount);

        int reqCode = REQUEST_CODE_SEQ.getAndIncrement();
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE;
        return PendingIntent.getBroadcast(context, reqCode, intent, flags);
    }

    @SuppressWarnings("deprecation")
    private static SmsManager resolveSmsManager(Context context, int subscriptionId) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SmsManager base = context.getSystemService(SmsManager.class);
            if (base == null) {
                return null;
            }
            return subscriptionId != -1 ? base.createForSubscriptionId(subscriptionId) : base;
        }
        if (subscriptionId != -1) {
            return SmsManager.getSmsManagerForSubscriptionId(subscriptionId);
        }
        return SmsManager.getDefault();
    }
}
