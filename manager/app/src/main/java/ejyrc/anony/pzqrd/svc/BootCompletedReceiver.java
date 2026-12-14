package ejyrc.anony.pzqrd.svc;

import static ejyrc.anony.pzqrd.svc.AppZygotePreload.TAG;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class BootCompletedReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        var action = intent.getAction();
        if (!Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !"xm.qs.qu.svc.LAUNCH".equals(action)) {
            return;
        }
        try {
            context.startService(new Intent(context, CoreService.class));
            Log.i(TAG, "CoreService started from boot action: " + action);
        } catch (Throwable e) {

            Log.e(TAG, "Failed to start CoreService from boot action: " + action, e);
        }
    }
}
