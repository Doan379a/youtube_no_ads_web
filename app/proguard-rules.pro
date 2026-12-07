# Giữ các method được gọi từ JavaScript
-keepclassmembers class com.ytlite.web.JsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
