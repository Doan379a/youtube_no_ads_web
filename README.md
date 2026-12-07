# YT Lite

App Android (Kotlin) mở YouTube mobile (m.youtube.com) trong WebView, chặn quảng cáo, phát nền, có thông báo điều khiển. Dùng nội bộ.

## Build

```bash
# JAVA_HOME trỏ tới JDK 17+ (vd. JBR của Android Studio)
./gradlew assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk (ký bằng debug key)
```

## Tính năng

| Tính năng | Cách làm | File |
|---|---|---|
| Chặn quảng cáo lớp mạng | `shouldInterceptRequest` chặn doubleclick, `/pagead/`, `/api/stats/ads`… | `adblock/AdBlocker.kt` |
| Chặn quảng cáo trong player | Hook `JSON.parse`, `Response.json`, `ytInitialPlayerResponse` → xoá `adPlacements`, `playerAds`, `adSlots` | `assets/js/core.js` |
| Dự phòng | CSS ẩn quảng cáo feed/banner, tự tua + bấm Skip khi `.ad-showing` | `assets/js/core.js` |
| Ẩn "Open App" / popup mời cài app | CSS + đóng dialog chứa link `intent://` | `assets/js/core.js` |
| SponsorBlock | API hash-prefix (không gửi video ID thật) | `adblock/SponsorBlock.kt` |
| Phát nền | `BgWebView` luôn báo VISIBLE cho Chromium + override `document.hidden` + khoá `video.pause()` của YouTube khi app ở nền/PiP | `web/BgWebView.kt`, `core.js` (`ytl.lock`) |
| Thông báo / màn hình khoá / tai nghe | Media3 `MediaSessionService` + `WebPlayer` (SimpleBasePlayer bọc JS) | `playback/` |
| WebView sống qua Activity | Singleton + `MutableContextWrapper` | `web/WebViewHolder.kt` |
| PiP, fullscreen, deep link, chia sẻ link | | `ui/MainActivity.kt` |
| Hẹn giờ tắt, tắt tối ưu pin, xoá dữ liệu | | `ui/SettingsActivity.kt` |
| Script vá nóng | URL `.js` trong Cài đặt → tải về `filesDir/extra.js`, chạy sau core.js | `adblock/ScriptRepository.kt` |

Mở Cài đặt: nút bánh răng nổi (kéo thả được) hoặc giữ icon app → "Cài đặt".

## Khi YouTube thay đổi làm hỏng chặn quảng cáo

1. Cài bản debug, mở `chrome://inspect` trên PC (WebView debugging đã bật ở bản debug).
2. Sửa `core.js` hoặc viết bản vá vào một file `.js` online rồi điền URL vào **Cài đặt → URL script bổ sung** (không cần build lại). Script vá chạy sau core.js, có thể dùng `window.__ytl`.

## Ghi chú kỹ thuật

- **Không xin audio focus trong service**: Chromium WebView tự xin focus (`AudioFocusDelegate`); nếu service cũng xin, hai bên giành nhau và video bị pause ngay khi có tiếng.
- YouTube mweb tự gọi `video.pause()` (trong handler `timeupdate`) khi ở PiP / tắt màn hình. `ytl.lock(true)` chặn các lời gọi đó; lệnh pause từ app (`ytl.pause`) vẫn đi qua.
- Đăng nhập Google trong WebView có thể bị Google chặn; User-Agent đã bỏ dấu hiệu `; wv` để tăng khả năng thành công.
