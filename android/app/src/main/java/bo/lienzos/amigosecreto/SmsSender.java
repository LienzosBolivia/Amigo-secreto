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
import java.util.Collections;
import java.util.Comparator;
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

    public static final class SendReceipt {
        private final int partCount;
        private final String simLabel;

        public SendReceipt(int partCount, String simLabel) {
            this.partCount = partCount;
            this.simLabel = simLabel;
        }

        public int getPartCount() {
            return partCount;
        }

        public String getSimLabel() {
            return simLabel;
        }
    }

    private static final AtomicInteger REQUEST_CODE_SEQ = new AtomicInteger(1000);

    private SmsSender() {
    }

    public static List<SimOption> getActiveSims(Context context) {
        List<SimOption> options = new ArrayList<SimOption>();
        options.add(new SimOption(-1, "SIM predeterminada del teléfono"));
        options.addAll(queryHardwareSims(context));
        return options;
    }

    public static List<SimOption> queryHardwareSims(Context context) {
        List<SimOption> sims = new ArrayList<SimOption>();
        if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return sims;
        }
        try {
            SubscriptionManager subMgr = (SubscriptionManager) context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            if (subMgr == null) {
                return sims;
            }
            List<SubscriptionInfo> list = subMgr.getActiveSubscriptionInfoList();
            if (list != null) {
                List<SubscriptionInfo> sorted = new ArrayList<SubscriptionInfo>(list);
                Collections.sort(sorted, new Comparator<SubscriptionInfo>() {
                    @Override
                    public int compare(SubscriptionInfo a, SubscriptionInfo b) {
                        return Integer.compare(a.getSimSlotIndex(), b.getSimSlotIndex());
                    }
                });
                for (int i = 0; i < sorted.size(); i++) {
                    SubscriptionInfo info = sorted.get(i);
                    int slot = info.getSimSlotIndex() + 1;
                    CharSequence carrier = info.getCarrierName();
                    CharSequence display = info.getDisplayName();
                    String name = (carrier != null && carrier.length() > 0)
                            ? carrier.toString()
                            : (display != null && display.length() > 0 ? display.toString() : "Operadora");
                    sims.add(new SimOption(info.getSubscriptionId(), "SIM " + slot + " · " + name));
                }
            }
        } catch (SecurityException ignored) {
        } catch (Exception ignored) {
        }
        return sims;
    }

    public static SimOption resolveEffectiveSim(Context context, int requestedSubscriptionId) {
        List<SimOption> hardwareSims = queryHardwareSims(context);
        if (requestedSubscriptionId != -1) {
            for (int i = 0; i < hardwareSims.size(); i++) {
                if (hardwareSims.get(i).getSubscriptionId() == requestedSubscriptionId) {
                    return hardwareSims.get(i);
                }
            }
            return new SimOption(requestedSubscriptionId, "SIM seleccionada");
        }

        if (hardwareSims.size() == 1) {
            return hardwareSims.get(0);
        }

        if (hardwareSims.size() > 1) {
            int defaultSmsSubId = SubscriptionManager.getDefaultSmsSubscriptionId();
            if (defaultSmsSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                for (int i = 0; i < hardwareSims.size(); i++) {
                    if (hardwareSims.get(i).getSubscriptionId() == defaultSmsSubId) {
                        return hardwareSims.get(i);
                    }
                }
            }
            return hardwareSims.get(0);
        }

        return new SimOption(-1, "SIM predeterminada");
    }

    public static SendReceipt sendSms(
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

        SimOption effectiveSim = resolveEffectiveSim(context, subscriptionId);
        SmsManager smsManager = resolveSmsManager(context, effectiveSim.getSubscriptionId());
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
        for (int i = 0; i < partCount; i++) {
            sentIntents.add(buildStatusPendingIntent(
                    context, SmsStatusReceiver.ACTION_SENT, sendId, i, partCount));
        }

        if (partCount == 1) {
            smsManager.sendTextMessage(
                    normalizedPhone,
                    null,
                    parts.get(0),
                    sentIntents.get(0),
                    null);
        } else {
            smsManager.sendMultipartTextMessage(
                    normalizedPhone,
                    null,
                    parts,
                    sentIntents,
                    null);
        }
        return new SendReceipt(partCount, effectiveSim.getLabel());
    }

    private static PendingIntent buildStatusPendingIntent(
            Context context,
            String actionType,
            String sendId,
            int partIndex,
            int partCount) {
        int reqCode = REQUEST_CODE_SEQ.getAndIncrement();
        Intent intent = new Intent(context, SmsStatusReceiver.class);
        intent.setAction("bo.lienzos.amigosecreto.SMS_STATUS." + reqCode);
        intent.putExtra(SmsStatusReceiver.EXTRA_ACTION_TYPE, actionType);
        intent.putExtra(SmsStatusReceiver.EXTRA_SEND_ID, sendId);
        intent.putExtra(SmsStatusReceiver.EXTRA_PART_INDEX, partIndex);
        intent.putExtra(SmsStatusReceiver.EXTRA_PART_COUNT, partCount);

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
