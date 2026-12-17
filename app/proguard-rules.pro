# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# ---------------- R8 / minify ----------------

# LogUtil 用 StackTraceElement 打印调用类名和行号，保留行号信息
-keepattributes SourceFile,LineNumberTable

# Gson / 反射库会读泛型签名（TypeToken 等），R8 默认会裁掉
-keepattributes Signature

# ClockInfo 用 Gson 反射读写字段，JSON 直接持久化在 SharedPreferences。
# 字段名一旦被混淆，老版本保存的坐标/透明度/黑白名单就读不回来了。
-keep class com.github.AlexIllinois2.float_clock.util.ClockInfo { *; }

# EventBus 3 通过反射查找 @Subscribe 方法
-keepattributes *Annotation*
-keepclassmembers class ** {
    @org.greenrobot.eventbus.Subscribe <methods>;
}
-keep enum org.greenrobot.eventbus.ThreadMode { *; }
