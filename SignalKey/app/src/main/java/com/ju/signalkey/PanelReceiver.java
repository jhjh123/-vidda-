package com.ju.signalkey;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 接住系统的信号源按键广播，弹出本应用自己的面板。
 *
 * com.jamdeo.tv.policy.PANEL_EVENT 是系统在海信框架里发出的
 * protected-broadcast：受限制的只是“谁能发”（第三方发会 SecurityException，已实测），
 * 接收不受限 —— v1.0 的 receiver 就确实收到过这条广播（22:08:38 日志：本应用 Activity 被 displayed）。
 *
 * 以前禁用这条监听，是因为聚好看还在时它也会建 OSD 面板，两层会叠；现在聚好看被禁用，
 * 由本应用独占这个面板。
 */
public class PanelReceiver extends BroadcastReceiver {

    public static final String ACTION_SHOW = "com.ju.signalkey.SHOW";
    public static final String ACTION_PANEL_EVENT = "com.jamdeo.tv.policy.PANEL_EVENT";

    private static final String TAG = "signalkey";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        String a = intent.getAction();
        Log.i(TAG, "PanelReceiver action=" + a);
        if (!ACTION_SHOW.equals(a) && !ACTION_PANEL_EVENT.equals(a)) {
            return;
        }
        try {
            Intent show = new Intent(context, SignalActivity.class);
            show.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            context.startActivity(show);
        } catch (Throwable t) {
            Log.e(TAG, "startActivity failed", t);
        }
    }
}
