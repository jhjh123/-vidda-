package com.ju.signalkey;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 调试用：从 adb 单步调 TV 服务的接口，逐个验证返回值。
 *
 *   adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op info
 *   adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op set --ei src 1281
 *   adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op full
 *   adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op rect
 *   adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op stop
 *   adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op seq --ei src 1281
 *   adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op native --ei src 513
 *   adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op nativeset --ei src 513
 */
public class ProbeReceiver extends BroadcastReceiver {

    private static final String TAG = "signalkey";

    @Override
    public void onReceive(Context ctx, Intent it) {
        String op = it.getStringExtra("op");
        int src = it.getIntExtra("src", -1);
        Context app = ctx.getApplicationContext();
        Log.i(TAG, "PROBE op=" + op + " src=" + src);
        if (!TvSource.ensure(app)) {
            Log.e(TAG, "PROBE ensure failed: " + TvSource.initError());
            return;
        }
        if ("info".equals(op)) {
            TvSource.dumpState(app);
        } else if ("set".equals(op)) {
            Log.i(TAG, "PROBE setCurrentInputSource(" + src + ") -> " + TvSource.setOnly(app, src));
            TvSource.dumpState(app);
        } else if ("full".equals(op)) {
            Log.i(TAG, "PROBE setOutputFullscreen -> " + TvSource.fullscreen());
        } else if ("rect".equals(op)) {
            Log.i(TAG, "PROBE setScreenOutputRect(full) -> " + TvSource.screenRectFull(app));
            TvSource.dumpState(app);
        } else if ("stop".equals(op)) {
            Log.i(TAG, "PROBE stopOutput -> " + TvSource.stopOutput());
        } else if ("seq".equals(op)) {
            Log.i(TAG, "PROBE seq set(" + src + ") -> " + TvSource.setOnly(app, src));
            try {
                Thread.sleep(250);
            } catch (InterruptedException ignored) {
            }
            Log.i(TAG, "PROBE seq fullscreen -> " + TvSource.fullscreen());
            Log.i(TAG, "PROBE seq rect(full) -> " + TvSource.screenRectFull(app));
            TvSource.dumpState(app);
        } else if ("native".equals(op)) {
            Log.i(TAG, "PROBE nativeSetSource(" + src + ") -> " + TvSource.nativeSetSource(src));
            try {
                Thread.sleep(300);
            } catch (InterruptedException ignored) {
            }
            Log.i(TAG, "PROBE nativeFullscreen -> " + TvSource.nativeFullscreen());
            TvSource.dumpState(app);
        } else if ("nativeset".equals(op)) {
            Log.i(TAG, "PROBE nativeSetSource(" + src + ") -> " + TvSource.nativeSetSource(src));
        } else if ("natget".equals(op)) {
            Log.i(TAG, "PROBE nativeCurrent -> " + TvSource.nativeCurrent());
        } else {
            Log.w(TAG, "PROBE unknown op " + op);
        }
    }
}
