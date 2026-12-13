package bo.lienzos.amigosecreto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class MmsPushReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        // Requerido para calificar al rol ROLE_SMS; no procesa MMS entrantes.
    }
}
