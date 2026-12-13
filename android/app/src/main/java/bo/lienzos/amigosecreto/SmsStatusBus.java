package bo.lienzos.amigosecreto;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.telephony.SmsManager;

import java.util.HashMap;
import java.util.Map;

public final class SmsStatusBus {

    public interface Listener {
        void onSentResult(String sendId, boolean success, String errorMessage);
        void onDeliveredResult(String sendId, boolean delivered);
    }

    private static final class TrackState {
        final int partCount;
        int sentCompleted;
        int sentFailures;
        int firstErrorCode;
        int deliveredCompleted;
        int deliveredOk;

        TrackState(int partCount) {
            this.partCount = partCount;
        }
    }

    private static final SmsStatusBus INSTANCE = new SmsStatusBus();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, TrackState> tracking = new HashMap<String, TrackState>();
    private Listener listener;

    private SmsStatusBus() {
    }

    public static SmsStatusBus getInstance() {
        return INSTANCE;
    }

    public synchronized void setListener(Listener listener) {
        this.listener = listener;
    }

    public synchronized void expect(String sendId, int partCount) {
        tracking.put(sendId, new TrackState(Math.max(1, partCount)));
    }

    public synchronized void clear() {
        tracking.clear();
    }

    public void handleStatus(
            final String actionType,
            final String sendId,
            final int partIndex,
            final int partCount,
            final int resultCode) {
        if (sendId == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                dispatchOnMain(actionType, sendId, partCount, resultCode);
            }
        });
    }

    private void dispatchOnMain(String actionType, String sendId, int partCount, int resultCode) {
        Listener currentListener;
        boolean notifySent = false;
        boolean sentSuccess = false;
        String sentErrorMsg = null;
        boolean notifyDelivered = false;
        boolean deliveredOk = false;

        synchronized (this) {
            currentListener = this.listener;
            TrackState state = tracking.get(sendId);
            if (state == null) {
                state = new TrackState(Math.max(1, partCount));
                tracking.put(sendId, state);
            }

            if (SmsStatusReceiver.ACTION_SENT.equals(actionType)) {
                state.sentCompleted++;
                if (resultCode != Activity.RESULT_OK) {
                    if (state.sentFailures == 0) {
                        state.firstErrorCode = resultCode;
                    }
                    state.sentFailures++;
                }
                if (state.sentCompleted >= state.partCount) {
                    notifySent = true;
                    sentSuccess = (state.sentFailures == 0);
                    if (!sentSuccess) {
                        sentErrorMsg = describeError(state.firstErrorCode);
                    }
                }
            } else if (SmsStatusReceiver.ACTION_DELIVERED.equals(actionType)) {
                state.deliveredCompleted++;
                if (resultCode == Activity.RESULT_OK) {
                    state.deliveredOk++;
                }
                if (state.deliveredCompleted >= state.partCount) {
                    notifyDelivered = true;
                    deliveredOk = (state.deliveredOk >= state.partCount);
                }
            }
        }

        if (currentListener != null) {
            if (notifySent) {
                currentListener.onSentResult(sendId, sentSuccess, sentErrorMsg);
            }
            if (notifyDelivered) {
                currentListener.onDeliveredResult(sendId, deliveredOk);
            }
        }
    }

    public static String describeError(int resultCode) {
        switch (resultCode) {
            case SmsManager.RESULT_ERROR_NO_SERVICE:
                return "Sin señal de red celular.";
            case SmsManager.RESULT_ERROR_RADIO_OFF:
                return "Modo avión o radio celular apagada.";
            case SmsManager.RESULT_ERROR_NULL_PDU:
                return "Error interno de formato PDU al enviar.";
            case SmsManager.RESULT_ERROR_LIMIT_EXCEEDED:
                return "Límite de envíos SMS de Android superado. Espera un minuto.";
            case SmsManager.RESULT_ERROR_FDN_CHECK_FAILURE:
                return "Bloqueado por marcación fija (FDN) de la SIM.";
            case SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED:
            case SmsManager.RESULT_ERROR_SHORT_CODE_NEVER_ALLOWED:
                return "El dispositivo bloqueó el envío a número corto.";
            case SmsManager.RESULT_ERROR_GENERIC_FAILURE:
            default:
                return "Error de envío (revisa saldo, paquete SMS o señal de la SIM).";
        }
    }
}
