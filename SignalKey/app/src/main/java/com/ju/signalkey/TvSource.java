package com.ju.signalkey;

import android.content.Context;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 直连海信 TV 服务的信号源接口。
 *
 * 实机取证（不是推测）：
 *  1. /system/framework/com.jamdeo.flow.jar 在 BOOTCLASSPATH（/init.environ.rc 明写），
 *     所以 com.jamdeo.tv.SourceManager 任何 App 都能加载（Class.forName 已实测成功）。
 *  2. SourceManager 构造时 createServiceBinding 到
 *     com.jamdeo.tv.service / com.jamdeo.tv.service.SourceService；
 *     该 service 在 TVServices.apk 清单里 exported=true 且没有 android:permission。
 *  3. TVServices classes.dex 里搜不到 enforceCallingPermission / checkCallingPermission /
 *     SecurityException —— 服务端不校验调用者权限。
 *
 * 坑：构造器 access flags = 0x10000 (CONSTRUCTOR)，没有 PUBLIC（包级私有）；
 *     必须 getDeclaredConstructor + setAccessible，否则报
 *     NoSuchMethodException: com.jamdeo.tv.SourceManager.<init> [class android.content.Context]
 *
 * API（dexdump 方法签名）：
 *   SourceManager(Context)
 *   List getInputSources()          -> List&lt;Integer&gt;，内部走 getInputSourceArray():[I
 *   int  getCurrentInputSource()
 *   String getInputSourceName(int)
 *   boolean isSourceConnected(int)
 *   boolean setCurrentInputSource(int)
 */
public final class TvSource {

    private static final String TAG = "signalkey";
    private static final String CLS = "com.jamdeo.tv.SourceManager";

    private static Object sMgr;
    private static Throwable sInitError;
    private static String sLastError = "";

    private TvSource() {
    }

    public static synchronized boolean ensure(Context ctx) {
        if (sMgr != null) {
            return true;
        }
        try {
            Class<?> c = Class.forName(CLS);
            Constructor<?> ctor;
            try {
                ctor = c.getConstructor(Context.class);
            } catch (NoSuchMethodException nme) {
                ctor = c.getDeclaredConstructor(Context.class);
                ctor.setAccessible(true);
            }
            sMgr = ctor.newInstance(ctx.getApplicationContext());
            Log.i(TAG, "SourceManager created");
            return true;
        } catch (Throwable t) {
            sInitError = t;
            Log.e(TAG, "SourceManager init failed", t);
            return false;
        }
    }

    public static String initError() {
        return sInitError == null ? "" : (sInitError.getClass().getSimpleName() + ": " + sInitError.getMessage());
    }

    public static String lastError() {
        return sLastError;
    }

    private static Method find(String name, Class<?>... types) throws NoSuchMethodException {
        try {
            return sMgr.getClass().getMethod(name, types);
        } catch (NoSuchMethodException nme) {
            Method m = sMgr.getClass().getDeclaredMethod(name, types);
            m.setAccessible(true);
            return m;
        }
    }

    /** 源 id 列表；服务绑定是异步的，未绑定时返回空表。 */
    public static List<Integer> ids(Context ctx) {
        List<Integer> out = new ArrayList<Integer>();
        if (!ensure(ctx)) {
            return out;
        }
        try {
            Object r = find("getInputSources").invoke(sMgr);
            if (r instanceof List) {
                for (Object o : (List<?>) r) {
                    if (o instanceof Integer) {
                        int id = (Integer) o;
                        // 0xA00 段是“应用级自定义源”（2561 直播电视 / 2562 在线点播）。
                        // 实机：切过去 sIsInCustomSource=true，视频层交给应用，LiveTV 不接管 → 白屏。
                        // 面板只保留真实输入源。
                        if ((id & 0xF00) == 0xA00) {
                            Log.i(TAG, "skip custom silo source " + id);
                            continue;
                        }
                        out.add(id);
                    }
                }
            }
        } catch (Throwable t) {
            sLastError = t.getClass().getSimpleName() + ": " + t.getMessage();
            Log.e(TAG, "getInputSources failed", t);
        }
        return out;
    }

    public static String name(Context ctx, int id) {
        if (ensure(ctx)) {
            try {
                Object r = find("getInputSourceName", int.class).invoke(sMgr, id);
                if (r instanceof String && ((String) r).length() > 0) {
                    return (String) r;
                }
            } catch (Throwable t) {
                Log.w(TAG, "getInputSourceName(" + id + ") failed: " + t);
            }
        }
        return fallbackName(id);
    }

    public static int current(Context ctx) {
        if (ensure(ctx)) {
            try {
                Object r = find("getCurrentInputSource").invoke(sMgr);
                if (r instanceof Integer) {
                    return (Integer) r;
                }
            } catch (Throwable t) {
                Log.w(TAG, "getCurrentInputSource failed: " + t);
            }
        }
        return -1;
    }

    /** 1=已连接 0=未连接 -1=未知 */
    public static int connectedState(Context ctx, int id) {
        if (ensure(ctx)) {
            try {
                Object r = find("isSourceConnected", int.class).invoke(sMgr, id);
                if (r instanceof Boolean) {
                    return ((Boolean) r) ? 1 : 0;
                }
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    /** 真正切源。返回 false 时 lastError() 里有原因。 */
    public static boolean switchTo(Context ctx, int id) {
        if (!ensure(ctx)) {
            sLastError = "SourceManager 初始化失败: " + initError();
            return false;
        }
        try {
            Object r = find("setCurrentInputSource", int.class).invoke(sMgr, id);
            Log.i(TAG, "setCurrentInputSource(" + id + ") -> " + r);
            if (!(r instanceof Boolean) || !((Boolean) r)) {
                sLastError = "服务返回 false: 源 " + id + " 可能不可用或被锁定";
                return false;
            }
        } catch (Throwable t) {
            sLastError = t.getClass().getSimpleName() + ": " + t.getMessage();
            Log.e(TAG, "setCurrentInputSource(" + id + ") failed", t);
            return false;
        }
        // 只调 setCurrentInputSource 只改服务的“当前源”状态，画面不会出来：
        // TVServices 里它是两次独立的原生调用，source_setOutputFullscreen_native
        // 才把该源推成全屏输出（dexdump：SourceRemoteServiceHandler.setOutputFullscreen:
        // invoke-static TvNative.source_setOutputFullscreen_native:()I，非 0 才算成功）。
        try {
            Thread.sleep(120);
        } catch (InterruptedException ignored) {
        }
        fullscreen();
        // 关键一步：状态改完后必须让 LiveTV 上前台，它才会按新状态真正切输入/出画面。
        showSource(ctx);
        return true;
    }

    /** 把当前源推成全屏输出（原 setOutputFullscreen）。 */
    public static boolean fullscreen() {
        if (sMgr == null) {
            sLastError = "SourceManager 未初始化";
            return false;
        }
        try {
            Object r = find("setOutputFullscreen").invoke(sMgr);
            Log.i(TAG, "setOutputFullscreen -> " + r);
            return r instanceof Boolean && ((Boolean) r);
        } catch (Throwable t) {
            Log.e(TAG, "setOutputFullscreen failed", t);
            sLastError = "全屏输出失败: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            return false;
        }
    }

    /** 只调 setCurrentInputSource，不做全屏输出（调试用）。 */
    public static boolean setOnly(Context ctx, int id) {
        if (!ensure(ctx)) {
            return false;
        }
        try {
            Object r = find("setCurrentInputSource", int.class).invoke(sMgr, id);
            Log.i(TAG, "setOnly setCurrentInputSource(" + id + ") -> " + r);
            return r instanceof Boolean && ((Boolean) r);
        } catch (Throwable t) {
            Log.e(TAG, "setOnly failed", t);
            return false;
        }
    }

    /** 把“屏幕输出”矩形设为整屏。 */
    public static boolean screenRectFull(Context ctx) {
        if (sMgr == null) {
            return false;
        }
        try {
            android.graphics.Rect r = fullRect(ctx);
            Object o = find("setScreenOutputRect", android.graphics.Rect.class).invoke(sMgr, r);
            Log.i(TAG, "setScreenOutputRect(" + r + ") -> " + o);
            return o instanceof Boolean && ((Boolean) o);
        } catch (Throwable t) {
            Log.e(TAG, "setScreenOutputRect failed", t);
            return false;
        }
    }

    public static boolean stopOutput() {
        if (sMgr == null) {
            return false;
        }
        try {
            Object o = find("stopScreenOutput").invoke(sMgr);
            Log.i(TAG, "stopScreenOutput -> " + o);
            return o instanceof Boolean && ((Boolean) o);
        } catch (Throwable t) {
            Log.e(TAG, "stopScreenOutput failed", t);
            return false;
        }
    }

    private static android.graphics.Rect fullRect(Context ctx) {
        int w = 1920;
        int h = 1080;
        if (ctx != null) {
            android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
            w = dm.widthPixels;
            h = dm.heightPixels;
        }
        return new android.graphics.Rect(0, 0, w, h);
    }

    /** 一次性打出当前源、屏幕输出矩形、PIP 状态，便于对照。 */
    public static void dumpState(Context ctx) {
        if (sMgr == null) {
            Log.w(TAG, "dumpState: mgr null");
            return;
        }
        try {
            Object cur = find("getCurrentInputSource").invoke(sMgr);
            Object rect = find("getScreenOutputRect").invoke(sMgr);
            Object inCustom = find("isInCustomSource").invoke(sMgr);
            Object pip = find("isPipEnabled").invoke(sMgr);
            Object conn = find("getConectedSourcesArray").invoke(sMgr);
            String connStr = "null";
            if (conn instanceof int[]) {
                int[] a = (int[]) conn;
                StringBuilder sb = new StringBuilder("[");
                for (int i = 0; i < a.length; i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append(a[i]);
                }
                connStr = sb.append(']').toString();
            }
            Log.i(TAG, "STATE current=" + cur + " screenRect=" + rect + " inCustom=" + inCustom
                    + " pip=" + pip + " connected=" + connStr);
        } catch (Throwable t) {
            Log.e(TAG, "dumpState failed", t);
        }
    }

    // ================= 原生 JNI 直调（绕过服务层的 no-op 逻辑）=================
    //
    // 取证：/system/framework/com.jamdeo.flow.jar 里
    //   Lcom/jamdeo/tv/service/handlers/TvNative;
    //   .source_setCurrentInputSource_native:(I)I   access=0x0129 (PUBLIC STATIC SYNCHRONIZED NATIVE)
    //   .source_setOutputFullscreen_native:()I       access=0x0109 (PUBLIC STATIC NATIVE)
    //   .source_getCurrentInputSource_native:(Lcom/jamdeo/tv/common/ConfigValue;)I
    // <clinit> 里 System.loadLibrary("tvservicesframework_jni")
    // 设备上实体：/system/lib/libtvservicesframework_jni.so (292,540 B)

    private static Class<?> sNativeCls;

    private static Class<?> nativeClass() throws Throwable {
        if (sNativeCls == null) {
            sNativeCls = Class.forName("com.jamdeo.tv.service.handlers.TvNative");
        }
        return sNativeCls;
    }

    /** 直接下发原生切源。返回原生返回值（0 通常为成功），-999 表示异常。 */
    public static int nativeSetSource(int tilOrHsId) {
        try {
            Class<?> c = nativeClass();
            Method m = c.getDeclaredMethod("source_setCurrentInputSource_native", int.class);
            m.setAccessible(true);
            Object r = m.invoke(null, tilOrHsId);
            int rc = (r instanceof Integer) ? (Integer) r : -998;
            Log.i(TAG, "nativeSetSource(" + tilOrHsId + ") -> " + rc);
            return rc;
        } catch (Throwable t) {
            sLastError = "native: " + t;
            Log.e(TAG, "nativeSetSource failed", t);
            return -999;
        }
    }

    public static int nativeFullscreen() {
        try {
            Class<?> c = nativeClass();
            Method m = c.getDeclaredMethod("source_setOutputFullscreen_native");
            m.setAccessible(true);
            Object r = m.invoke(null);
            int rc = (r instanceof Integer) ? (Integer) r : -998;
            Log.i(TAG, "nativeFullscreen -> " + rc);
            return rc;
        } catch (Throwable t) {
            Log.e(TAG, "nativeFullscreen failed", t);
            return -999;
        }
    }

    /** 读原生层真正生效的当前源（不走服务缓存）。-999=异常 */
    public static int nativeCurrent() {
        try {
            Class<?> c = nativeClass();
            Class<?> cv = Class.forName("com.jamdeo.tv.common.ConfigValue");
            java.lang.reflect.Constructor<?> ct = cv.getDeclaredConstructor();
            ct.setAccessible(true);
            Object val = ct.newInstance();
            Method m = c.getDeclaredMethod("source_getCurrentInputSource_native", cv);
            m.setAccessible(true);
            m.invoke(null, val);
            java.lang.reflect.Field f = cv.getDeclaredField("intValue");
            f.setAccessible(true);
            Object iv = f.get(val);
            int out = (iv instanceof Integer) ? (Integer) iv : -998;
            Log.i(TAG, "nativeCurrent -> " + out);
            return out;
        } catch (Throwable t) {
            Log.e(TAG, "nativeCurrent failed", t);
            return -999;
        }
    }

    // ================= 出画面：把系统 TV 应用拉到前台 =================
    //
    // 取证：/system/priv-app/LiveTV_V6/LiveTV_V6.apk，uid=1000，
    //   主 Activity com.jamdeo.tv.livetv/.LiveTvActivity（清单 exported 可外部启动，
    //   adb shell am start 实测成功，启动后按 SourceManager 状态渲染该信号源）。
    // 服务层 setCurrentInputSource 只改状态，画面是 LiveTV 读状态后真正切硬件/出图的，
    // 所以“切源 + 拉起 LiveTV”两步必须都做。

    public static boolean showSource(Context ctx) {
        try {
            android.content.Intent it = new android.content.Intent();
            it.setClassName("com.jamdeo.tv.livetv", "com.jamdeo.tv.livetv.LiveTvActivity");
            it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(it);
            Log.i(TAG, "showSource: start LiveTvActivity");
            return true;
        } catch (Throwable t) {
            sLastError = "拉起 LiveTV 失败: " + t;
            Log.e(TAG, "showSource failed", t);
            return false;
        }
    }

    /** 服务没绑上/读不到时的兜底：只留真实输入源（不含 2561/2562 应用级 silo）。 */
    public static List<Integer> fallbackIds() {
        return Arrays.asList(257, 513, 1281, 1282, 1025);
    }

    /** 界面显示名：已知 id 用中文，其余用服务返回的名字。 */
    public static String label(Context ctx, int id) {
        switch (id) {
            case 257:
                return "模拟电视";
            case 513:
                return "数字电视";
            case 1025:
                return "AV 输入";
            case 1281:
                return "HDMI 1";
            case 1282:
                return "HDMI 2";
            case 2561:
                return "直播电视";
            case 2562:
                return "在线点播";
            default:
                return name(ctx, id);
        }
    }

    public static String fallbackName(int id) {
        switch (id) {
            case 257:
                return "模拟电视";
            case 513:
                return "数字电视";
            case 1281:
                return "HDMI 1";
            case 1282:
                return "HDMI 2";
            case 1025:
                return "AV 输入";
            case 2561:
                return "直播电视";
            case 2562:
                return "在线点播";
            default:
                return "源 " + id;
        }
    }
}
