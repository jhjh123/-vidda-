# -vidda-
海信/vidda 第三方信号源 
本项目利用ai解决了聚好看apk 嵌套信号源问题，新的apk 安装后可解决禁用聚好看apk无法切换信号源的问题。
使用clean your tv 后，有后遗症可以安装这个apk。或按源码逻辑让ai解决这个问题。
信号源（SignalKey）— Android Studio 工程
海信 VIDAA 电视（Android 10 / API 29）上接管遥控器「信号源」键并真正切到该输入源的独立 APK。
不依赖、也不启用聚好看 com.jamdeo.tv.vod（它在本机是 disabled-user 状态）。
当前版本：com.ju.signalkey，versionCode 8，versionName 1.7。
1. 目录结构
SignalKey/
├── settings.gradle               # 仓库 + include ':app'
├── build.gradle                  # 只声明 AGP 7.4.2
├── gradle.properties             # useAndroidX=false（本工程不用 AndroidX）
├── build-aapt2.ps1               # 免 Gradle 构建脚本（aapt2+javac+d8+zipalign+apksigner）
└── app/
    ├── build.gradle              # compileSdk 30 / minSdk 17 / targetSdk 25 / versionCode 8
    ├── proguard-rules.pro        # 关混淆（反射依赖类名，混淆必炸）
    └── src/main/
        ├── AndroidManifest.xml   # 四个组件 + package="com.ju.signalkey"
        ├── java/com/ju/signalkey/
        │   ├── TvSource.java         # 反射直连系统 TV 服务 + 原生 JNI + LiveTV 出画
        │   ├── SignalActivity.java   # 自绘信号源面板（半透明盖在画面上）
        │   ├── PanelReceiver.java    # 接「信号源」键的广播，拉起面板
        │   ├── PanelLauncher.java    # 版本/环境探测、备用入口
        │   ├── ProbeReceiver.java    # 调试用：adb 单步调服务接口
        │   └── MainActivity.java     # 桌面入口：状态页 + 手动开面板
        └── res/
            ├── values/strings.xml    # app_name = 信号源
            └── mipmap-xxhdpi/ic_launcher.png
2. 两种构建方式
方式 A：Android Studio / Gradle（推荐）
# 用 AS 打开 SignalKey 目录，或命令行：
.\gradlew assembleDebug          # 产物 app\build\outputs\apk\debug\app-debug.apk
- AGP 7.4.2 + Gradle 7.6（JDK 11/17 均可）。工程故意不写 namespace，让 AGP 从清单的
package="com.ju.signalkey" 推导，这样同一份清单也能给方式 B 的 aapt2 用。
若你把 AGP 升到 8.x：必须在 app/build.gradle 加 namespace 'com.ju.signalkey' 并从清单删掉 package 属性（否则报错）。
- 需要 SDK Platform 30、Build-Tools 30+。
- 想改版本号就改 app/build.gradle 里的 versionCode / versionName。
方式 B：没有 Gradle 的机器（本机实测走这条路）
# 需要：Android SDK（build-tools 含 aapt2/d8/zipalign/apksigner）、JDK
powershell -ExecutionPolicy Bypass -File .\build-aapt2.ps1
# 也可以显式指定 SDK 路径与输出
powershell -ExecutionPolicy Bypass -File .\build-aapt2.ps1 -SdkRoot "D:\Android\Sdk" -OutApk ".\build\SignalKey-v1.7.apk"
脚本做的事：aapt2 compile → aapt2 link（清单里的 package、--version-code 8 --version-name 1.7）→
javac -encoding UTF-8 → d8 --min-api 17 → classes.dex 塞进 APK → zipalign -p 4 → 自动建 debug keystore 并用 apksigner 签名。
注意：aapt2 link 必须显式传 --version-code/--version-name，否则产物 versionCode 为空
（Gradle 是从 defaultConfig 注入的，aapt2 不会自己去读清单）。
本机实测（JDK 17 + build-tools 30.0.3 + android.jar API 30）：
APK 25,061 B，classes.dex 27,032 B，package com.ju.signalkey versionCode=8 versionName=1.7 targetSdkVersion=25，
与已装机并通过端到端验证的 v1.7 代码完全一致。
3. 为什么这些参数不能随便改
参数
值
原因（都是实机/字节码实证，不是推测）
targetSdk
25
≥28 会启用 hidden-API 限制，反射 com.jamdeo.tv.SourceManager、com.jamdeo.tv.service.handlers.TvNative、ConfigValue 会被系统拦掉。这是本工程能跑的第一前提。
compileSdk
30
本机取证用的就是 API 30 的 android.jar；用更低也能编，但没必要。
AndroidX
不用
全自绘 View + 原生 Activity，引 AndroidX 只会让 dex 变大、还要多一遍 jetifier。
混淆
关
-dontobfuscate：所有能力都靠类名/方法签名反射，混淆后链路直接断。
权限
一个都不申请
SourceService 在 TVServices.apk 里 exported=true 且没有 android:permission，服务端也不做 checkCallingPermission（dex 全文检索零命中）。切源不需要权限。
4. 切源到底怎么实现的（关键代码在 TvSource.java）
面板点选 → TvSource.switchTo(ctx, id)
            ├─ SourceManager.setCurrentInputSource(id)   // 只改状态 + notify（服务层对真实源不下发原生切源）
            ├─ sleep 120ms
            ├─ TvNative.source_setCurrentInputSource_native(id)   // JNI 兜底（实测返回 0）
            └─ showSource(ctx)  →  startActivity(com.jamdeo.tv.livetv/.LiveTvActivity)
                                   // 真正切硬件、画"无信号/画面"的是系统 TV 应用，这一步才是画面变化的来源
为什么必须拉起 LiveTV：SourceRemoteServiceHandler.setCurrentInputSource(I)Z（dexdump 起始 038d94）里
0x00ec: if (!sIsInCustomSource) goto 010a —— 真实输入源（HDMI/AV/DTV）走不到原生切源分支，
直接落到 0x0136 打印 setCurrentInputSource:real...no...set 并返回 false。画面由 LiveTvActivity
在收到 onInputSourceChanged 之后自己接管。
面板里只列真实输入源：257 模拟电视、513 数字电视、1281 HDMI 1、1282 HDMI 2、1025 AV。
0xA00 段的应用级源（2561 直播电视 / 2562 在线点播）已过滤 —— 切过去 sIsInCustomSource=true，
视频层交给应用、LiveTV 不接管，实测只剩白屏。
数字电视要额外带 tuner mode：DVBC = 400，DTMB = 600（LiveTV 的 change_tuner_mode_to）。
5. 装机与聚好看
adb connect 10.1.0.124:5555
adb install -r build\SignalKey-v1.7.apk

# 聚好看保持禁用（本工程不依赖它）
adb shell pm disable-user --user 0 com.jamdeo.tv.vod
adb shell pm list packages -d | findstr jamdeo      # 应输出 package:com.jamdeo.tv.vod

# 要恢复聚好看
adb shell pm enable com.jamdeo.tv.vod
覆盖安装失败 INSTALL_FAILED_UPDATE_INCOMPATIBLE 说明签名变了（换了 keystore）：先
adb uninstall com.ju.signalkey 再装。Gradle 默认用 ~/.android/debug.keystore，
脚本 A 会在 build\aapt2\debug.keystore 里自建一个，两者不通用。
6. 调试
# 面板/入口
adb shell input keyevent 178                      # 信号源键 → 应弹面板
adb shell am start -n com.ju.signalkey/.SignalActivity

# 单步调系统服务（看 logcat 里的 signalkey 标签）
adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op info
adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op set --ei src 513
adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op native --ei src 513
adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op nativeset --ei src 1281
adb shell am broadcast -a com.ju.signalkey.PROBE -p com.ju.signalkey --es op natget
adb logcat -s signalkey Live_LiveTvActivity SourceRemoteServiceHandler TVDataManager
op 取值：info（打印当前源/屏幕矩形/是否自定义源）、set（只调服务层）、full（setOutputFullscreen）、
rect（setScreenOutputRect 全屏）、stop（stopOutput）、seq（set→full→rect 连做）、
native（JNI 切源 + 全屏）、nativeset（只 JNI 切源）、natget（JNI 读当前源）。
7. 已知边界
- 没有接设备的 HDMI 口、没天线的 DTV，切过去显示的是系统的「无信号」页 —— 这是正常结果，说明切源已生效。
- TvInputManager.getTvInputList() 在本机返回 0 条（海信不用原生 TvInput 框架），所以面板数据只能来自
SourceManager.getInputSources() 反射，不要改成 TvInput 方案。
- 第三方 APK 发 com.jamdeo.tv.policy.PANEL_EVENT / tv.policy.SYSTEM_KEY 会被 AMS 拒
（SecurityException: not allowed to send protected broadcast from uid=10xxx，已实测）；
但接收这条 protected-broadcast 不受限，所以 PanelReceiver 能收到「信号源」键。
- PanelReceiver 只在聚好看禁用时才接管面板；若重新启用聚好看，两个面板会叠在一起。
<img width="1920" height="1080" alt="证据3_切回HDMI1" src="https://github.com/user-attachments/assets/2b4744c3-0717-4b2b-85cb-8772e125f121" />
<img width="1920" height="1080" alt="证据2_切到数字电视" src="https://github.com/user-attachments/assets/a7035efb-b39c-4eac-bdce-24a5ca54c02e" />
<img width="1920" height="1080" alt="证据1_面板v1 7" src="https://github.com/user-attachments/assets/6a655278-b459-4503-8804-807e60f86526" />
