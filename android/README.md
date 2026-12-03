# 현장 명판 안드로이드 앱

웹앱(저장소 루트의 `index.html`)을 그대로 앱 안에 넣고 WebView로 띄우는 껍데기 앱입니다.
웹앱과 다른 점은 두 가지입니다.

1. **사진 저장이 갤러리로 바로 갑니다.** 웹브라우저에서는 권한상 다운로드 폴더로만 저장되지만,
   앱에서는 `MediaStore`에 넣어 `Pictures/현장명판/` 에 저장합니다.
   (안드로이드 10 미만은 Pictures 폴더에 파일로 쓰고 미디어 스캐너로 알립니다.)
2. **사진 찍기·앨범 고르기가 네이티브 선택기로 열립니다.** `input[type=file]` 의 `capture` 속성을 보고
   카메라 앱 또는 갤러리 선택기로 연결합니다.

- 앱 이름: `현장 명판`
- 패키지명: `com.companyyun22.nameplate`
- minSdk 24 / targetSdk 35, Kotlin, AGP 8.7.3 / Gradle 8.9
- 인터넷 권한 없음(모든 처리가 기기 안에서 끝남)

## 빌드

로컬에서 빌드하려면 JDK 17 + Android SDK(platform 35, build-tools 35.0.0)가 필요합니다.

    cd android
    gradle wrapper --gradle-version 8.9      # 처음 한 번
    ./gradlew assembleDebug
    # 결과: android/app/build/outputs/apk/debug/app-debug.apk

GitHub Actions로 자동 빌드하려면 `.github/workflows/android.yml` 을 이 저장소에 넣으면 됩니다.
(현재는 GitHub 연결 앱에 `workflows` 권한이 없어 이 파일을 저장소에 올릴 수 없습니다. 파일은 따로 보관 중입니다.)

## 웹앱 화면을 고칠 때

화면은 이 폴더가 아니라 웹앱 원본에서 고칩니다. 원본을 고친 뒤 배포본을 다시 만들고 나면
빌드 워크플로가 배포본 `index.html` 을 앱 자산으로 넣습니다. (로컬 사본은 `deploy/make_app_asset.py`)

## 플레이스토어 배포는 아직

테스트용 debug APK만 만듭니다. 정식 배포에는 사용자의 플레이스토어 개발자 계정과 서명 키,
스토어 등록 정보가 필요합니다.
