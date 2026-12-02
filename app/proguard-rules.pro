# SMH Signal Pro release shrinking rules.
# AdMob, UMP and the Unity mediation adapter ship their own consumer rules.
# Keep line numbers so crash reports stay readable.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# OkHttp optional platform classes
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# The Pro chart page calls these from JavaScript (window.Android.onReady(), ...). Nothing in Kotlin calls
# them, so without this rule R8 removes/renames them in release builds and the chart never starts.
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
