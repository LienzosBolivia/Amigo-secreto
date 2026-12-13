package bo.lienzos.amigosecreto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class SmsStatusReceiver extends BroadcastReceiver {

    public static final String INTENT_ACTION_SENT = "bo.lienzos.amigosecreto.ACTION_SMS_SENT";

    public static final String ACTION_SENT = "SENT";
    public static final String ACTION_DELIVERED = "DELIVERED";

    public static final String EXTRA_SESSION_TOKEN = "session_token";
    public static final String EXTRA_ACTION_TYPE = "action_type";
    public static final String EXTRA_SEND_ID = "send_id";
    public static final String EXTRA_PART_INDEX = "part_index";
    public static final String EXTRA_PART_COUNT = "part_count";

    @Override
    public void onReceive(Context context, Intent intent) {
        handleBroadcast(intent, getResultCode());
    }

    public static void handleBroadcast(Intent intent, int resultCode) {
        if (intent == null) {
            return;
        }
        String token = intent.getStringExtra(EXTRA_SESSION_TOKEN);
        if (!SmsStatusBus.getInstance().isValidSessionToken(token)) {
            return;
        }
        String actionType = intent.getStringExtra(EXTRA_ACTION_TYPE);
        String sendId = intent.getStringExtra(EXTRA_SEND_ID);
        int partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0);
        int partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1);
        int radioErrorCode = intent.getIntExtra("errorCode", -1);

        SmsStatusBus.getInstance().handleStatus(
                actionType, sendId, partIndex, partCount, resultCode, radioErrorCode);
    }
}
