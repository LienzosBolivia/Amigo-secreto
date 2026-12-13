package bo.lienzos.amigosecreto;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SmsManager;

import bo.lienzos.amigosecreto.core.SmsPartTracker;
import bo.lienzos.amigosecreto.core.SmsPartTracker.Outcome;

public final class SmsStatusBus {

    public interface Listener {
        void onSentResult(String sendId, boolean success, String errorMessage);
        void onDeliveredResult(String sendId, boolean delivered);
    }

    private static final SmsStatusBus INSTANCE = new SmsStatusBus();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final SmsPartTracker tracker = new SmsPartTracker();
    private Listener listener;

    private SmsStatusBus() {
    }

    public static SmsStatusBus getInstance() {
        return INSTANCE;
    }

    public synchronized void setListener(Listener listener) {
        this.listener = listener;
    }

    public void expect(String sendId, int partCount) {
        tracker.expect(sendId, partCount);
    }

    public void markTimedOut(String sendId) {
        tracker.markTimedOut(sendId);
    }

    public void clear() {
        tracker.clear();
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
                dispatchOnMain(actionType, sendId, partCount, resultCode, radioErrorCode);
            }
        });
    }

    private void dispatchOnMain(
            String actionType,
            String sendId,
            int partCount,
            int resultCode,
            int radioErrorCode) {
        Listener currentListener;
        synchronized (this) {
            currentListener = this.listener;
        }
        if (currentListener == null) {
            return;
        }

        if (SmsStatusReceiver.ACTION_SENT.equals(actionType)) {
            boolean ok = (resultCode == Activity.RESULT_OK);
            Outcome outcome = tracker.recordSentPart(sendId, partCount, ok, resultCode, radioErrorCode);
            if (outcome.shouldNotify()) {
                String errorMsg = outcome.isSuccess()
                        ? null
                        : describeError(outcome.getResultCode(), outcome.getRadioErrorCode());
                currentListener.onSentResult(sendId, outcome.isSuccess(), errorMsg);
            }
        } else if (SmsStatusReceiver.ACTION_DELIVERED.equals(actionType)) {
            currentListener.onDeliveredResult(sendId, resultCode == Activity.RESULT_OK);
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
            case SmsManager.RESULT_NO_DEFAULT_SMS_APP:
                return "No hay app SMS predeterminada activa (" + detail + ").";
            case SmsManager.RESULT_ERROR_GENERIC_FAILURE:
            default:
                return "Error de envío (" + detail + "). Revisa saldo, señal o SIM seleccionada.";
        }
    }
}
