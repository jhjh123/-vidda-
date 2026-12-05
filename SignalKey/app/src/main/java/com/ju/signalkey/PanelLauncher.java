package com.ju.signalkey;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Build;

import java.util.List;

/**
 * 本机实测结论（VIDAA 6.6 / Android 10 / D3H）：
 *  - 按下遥控器信号源键（KEYCODE_TV_INPUT=178）时，是【系统】发出 protected-broadcast
 *    com.jamdeo.tv.policy.PANEL_EVENT，聚好看（uid 10005）的动态接收器再 startService
 *    自己的 SignalViewService → 建 OSD 面板（DVBC / HDMI 1／ARC / HDMI 2 / 音视频输入）。
 *  - 第三方 APK 发这条广播会被 AMS 直接拒绝（SecurityException: not allowed to send
 *    protected broadcast from uid=10xxx），`tv.policy.SYSTEM_KEY` 同样被拒，
 *    `com.hisense.inputsource` 能发但 result=0（系统里没有任何接收者）。
 *  - 所以第三方能做的只有：不干扰系统面板 + 提供直达入口。
 */
public final class PanelLauncher {

    public static final String PKG_JU = "com.jamdeo.tv.vod";
    public static final String PKG_LIVETV = "com.jamdeo.tv.livetv";
    public static final String PKG_INPUTS = "com.hisense.tv.inputs";

    public static final String PROP_VIDAA_VER = "ro.product.vidaa.version";
    public static final String PROP_FEATURE = "ro.product.hitdeviceprefix";

    private PanelLauncher() {
    }

    public static String getProp(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            java.lang.reflect.Method m = c.getMethod("get", String.class);
            Object v = m.invoke(null, key);
            return v == null ? "" : ((String) v).trim();
        } catch (Throwable t) {
            return "";
        }
    }

    public static String vidaaVersion() {
        return getProp(PROP_VIDAA_VER);
    }

    public static String featureCode() {
        return getProp(PROP_FEATURE);
    }

    public static boolean isVidda6() {
        String v = vidaaVersion();
        return v.length() > 0 && v.startsWith("6");
    }

    public static boolean isInstalled(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 按包名拉起它的入口 Activity */
    public static boolean launchApp(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            Intent i = pm.getLaunchIntentForPackage(pkg);
            if (i == null) {
                return false;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 本机 TvInput 条目数；VIDAA 上实测为 0（海信不用 Android TvInput 框架） */
    public static int tvInputCount(Context c) {
        if (Build.VERSION.SDK_INT < 21) {
            return -1;
        }
        try {
            TvInputManager tm = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            if (tm == null) {
                return -1;
            }
            List<TvInputInfo> all = tm.getTvInputList();
            return all == null ? 0 : all.size();
        } catch (Throwable t) {
            return -1;
        }
    }
}
