package bo.lienzos.amigosecreto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class SmsStatusReceiver extends BroadcastReceiver {

    public static final String ACTION_SENT = "SENT";
    public static final String ACTION_DELIVERED = "DELIVERED";

    public static final String EXTRA_ACTION_TYPE = "action_type";
    public static final String EXTRA_SEND_ID = "send_id";
    public static final String EXTRA_PART_INDEX = "part_index";
    public static final String EXTRA_PART_COUNT = "part_count";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String actionType = intent.getStringExtra(EXTRA_ACTION_TYPE);
        String sendId = intent.getStringExtra(EXTRA_SEND_ID);
        int partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0);
        int partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1);
        int resultCode = getResultCode();
        int radioErrorCode = intent.getIntExtra("errorCode", -1);

        SmsStatusBus.getInstance().handleStatus(
                actionType, sendId, partIndex, partCount, resultCode, radioErrorCode);
    }
}
