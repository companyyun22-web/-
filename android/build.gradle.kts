// 현장 명판 안드로이드 앱
// 앱 안에 번들한 index.html(웹앱과 같은 화면)을 WebView로 띄우고,
// 사진 저장만 네이티브(MediaStore)로 갤러리에 직접 넣는다.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}
