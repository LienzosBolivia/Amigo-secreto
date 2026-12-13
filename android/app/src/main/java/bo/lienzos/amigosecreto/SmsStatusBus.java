package bo.lienzos.amigosecreto;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SmsManager;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

import bo.lienzos.amigosecreto.core.SmsPartTracker;
import bo.lienzos.amigosecreto.core.SmsPartTracker.Outcome;

public final class SmsStatusBus {

    public interface Listener {
        void onSentResult(String sendId, boolean success, String errorMessage);
        void onDeliveredResult(String sendId, boolean delivered);
    }

    private static final class PendingSentEvent {
        final String sendId;
        final boolean success;
        final String errorMessage;

        PendingSentEvent(String sendId, boolean success, String errorMessage) {
            this.sendId = sendId;
            this.success = success;
            this.errorMessage = errorMessage;
        }
    }

    private static final SmsStatusBus INSTANCE = new SmsStatusBus();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SmsPartTracker tracker = new SmsPartTracker();
    private final String sessionToken = UUID.randomUUID().toString();
    private final List<PendingSentEvent> pendingEvents = new ArrayList<PendingSentEvent>();
    private Listener listener;
    private boolean dynamicReceiverRegistered = false;

    private SmsStatusBus() {
    }

    public static SmsStatusBus getInstance() {
        return INSTANCE;
    }

    public String getSessionToken() {
        return sessionToken;
    }

    public boolean isValidSessionToken(String token) {
        return token != null && sessionToken.equals(token);
    }

    public synchronized void ensureRegistered(Context context) {
        if (dynamicReceiverRegistered || context == null) {
            return;
        }
        Context appContext = context.getApplicationContext();
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                SmsStatusReceiver.handleBroadcast(intent, getResultCode());
            }
        };
        IntentFilter filter = new IntentFilter(SmsStatusReceiver.INTENT_ACTION_SENT);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                appContext.registerReceiver(receiver, filter);
            }
            dynamicReceiverRegistered = true;
        } catch (Exception ignored) {
        }
    }

    public void setListener(final Listener listener) {
        final List<PendingSentEvent> toReplay;
        synchronized (this) {
            this.listener = listener;
            if (listener == null || pendingEvents.isEmpty()) {
                return;
            }
            toReplay = new ArrayList<PendingSentEvent>(pendingEvents);
            pendingEvents.clear();
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < toReplay.size(); i++) {
                    synchronized (SmsStatusBus.this) {
                        if (SmsStatusBus.this.listener != listener) {
                            for (int j = i; j < toReplay.size(); j++) {
                                pendingEvents.add(toReplay.get(j));
                            }
                            return;
                        }
                    }
                    PendingSentEvent ev = toReplay.get(i);
                    listener.onSentResult(ev.sendId, ev.success, ev.errorMessage);
                }
            }
        });
    }

    public void expect(String sendId, int partCount) {
        tracker.expect(sendId, partCount);
    }

    public void cancel(String sendId) {
        tracker.cancel(sendId);
        if (sendId == null) {
            return;
        }
        synchronized (this) {
            Iterator<PendingSentEvent> it = pendingEvents.iterator();
            while (it.hasNext()) {
                if (sendId.equals(it.next().sendId)) {
                    it.remove();
                }
            }
        }
    }

    public void clear() {
        tracker.clear();
        synchronized (this) {
            pendingEvents.clear();
        }
    }

    public void handleStatus(
            final String actionType,
            final String sendId,
            final int partIndex,
            final int partCount,
            final int resultCode,
            final int radioErrorCode) {
        if (sendId == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                dispatchOnMain(actionType, sendId, partIndex, partCount, resultCode, radioErrorCode);
            }
        });
    }

    private void dispatchOnMain(
            String actionType,
            String sendId,
            int partIndex,
            int partCount,
            int resultCode,
            int radioErrorCode) {
        if (SmsStatusReceiver.ACTION_SENT.equals(actionType)) {
            boolean ok = (resultCode == Activity.RESULT_OK);
            Outcome outcome = tracker.recordSentPart(
                    sendId, partIndex, partCount, ok, resultCode, radioErrorCode);
            if (!outcome.shouldNotify()) {
                return;
            }
            String errorMsg = outcome.isSuccess()
                    ? null
                    : describeError(outcome.getResultCode(), outcome.getRadioErrorCode());
            Listener currentListener;
            synchronized (this) {
                currentListener = this.listener;
                if (currentListener == null) {
                    pendingEvents.add(new PendingSentEvent(sendId, outcome.isSuccess(), errorMsg));
                    return;
                }
            }
            currentListener.onSentResult(sendId, outcome.isSuccess(), errorMsg);
        } else if (SmsStatusReceiver.ACTION_DELIVERED.equals(actionType)) {
            Listener currentListener;
            synchronized (this) {
                currentListener = this.listener;
            }
            if (currentListener != null) {
                currentListener.onDeliveredResult(sendId, resultCode == Activity.RESULT_OK);
            }
        }
    }

    public static String describeError(int resultCode, int radioErrorCode) {
        String detail = "código " + resultCode + (radioErrorCode >= 0 ? ", red " + radioErrorCode : "");
        switch (resultCode) {
            case SmsManager.RESULT_ERROR_NO_SERVICE:
                return "Sin señal de red celular (" + detail + ").";
            case SmsManager.RESULT_ERROR_RADIO_OFF:
                return "Modo avión o SIM apagada (" + detail + ").";
            case SmsManager.RESULT_ERROR_NULL_PDU:
                return "Error interno de formato PDU al enviar (" + detail + ").";
            case SmsManager.RESULT_ERROR_LIMIT_EXCEEDED:
                return "Límite de envíos SMS de Android superado. Espera un minuto (" + detail + ").";
            case SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE:
                return "Bloqueado por marcación fija (FDN) de la SIM (" + detail + ").";
            case SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED:
            case SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED:
                return "El dispositivo bloqueó el envío a número corto (" + detail + ").";
            case SmsManager.RESULT_RADIO_NOT_AVAILABLE:
                return "Módem o radio celular no disponible (" + detail + ").";
            case SmsManager.RESULT_NETWORK_REJECT:
                return "La operadora rechazó el envío (" + detail + ").";
            case SmsManager.RESULT_INVALID_STATE:
                return "La SIM no está lista para enviar SMS (" + detail + ").";
            case SmsManager.RESULT_MODEM_ERROR:
                return "Error del módem celular al transmitir (" + detail + ").";
            case SmsManager.RESULT_NETWORK_ERROR:
                return "Error temporal de la red celular (" + detail + ").";
            case SmsManager.RESULT_INVALID_SMSC_ADDRESS:
                return "Centro de mensajes (SMSC) inválido o no configurado en la SIM (" + detail + ").";
            case SmsManager.RESULT_OPERATION_NOT_ALLOWED:
                return "Envío SMS no permitido por la línea o el sistema (" + detail + ").";
            case SmsManager.RESULT_CANCELLED:
                return "Envío cancelado antes de completarse (" + detail + ").";
            case SmsManager.RESULT_NO_DEFAULT_SMS_APP:
                return "No hay app SMS predeterminada activa (" + detail + ").";
            case SmsManager.RESULT_ERROR_GENERIC_FAILURE:
            default:
                return "Error de envío (" + detail + "). Revisa saldo, señal o SIM seleccionada.";
        }
    }
}
