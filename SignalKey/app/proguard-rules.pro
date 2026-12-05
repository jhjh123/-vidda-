# 本工程不做混淆/裁剪：反射依赖类名与方法签名，混淆会直接打断切源链路
-dontobfuscate
-dontoptimize
-dontshrink
-keep class com.ju.signalkey.** { *; }
