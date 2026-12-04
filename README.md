# 마트 단위가격 계산기 (Mart Unit Price)

마트에서 같은 상품을 용량이 다르게 파는 걸 비교할 때, **100g당 · 100ml당 · 1개당 가격**을 자동으로 계산해 가장 싼 쪽을 알려 주는 안드로이드 앱입니다.
가격표를 **카메라로 찍거나 갤러리에서 고르면 온디바이스 OCR(Google ML Kit 한국어)** 이 가격·용량·묶음 수량을 읽어 카드에 바로 채워 넣습니다. 사진은 기기 밖으로 나가지 않습니다.

## 기능

| 기능 | 설명 |
| --- | --- |
| 단위가격 계산 | 무게(100g당) / 부피(100ml당) / 개수(1개당) 세 가지 기준 |
| 묶음 환산 | `× 6`, `1+1`, `30입` 같은 묶음·증정 표기를 총량에 반영 |
| 최저가 판별 | 2개 이상 입력하면 가장 싼 상품과 차이(%, 원)를 표시 |
| 가격표 스캔 | 카메라 촬영 / 갤러리 선택 → ML Kit 한국어 OCR |
| 자동 파싱 | `12,900원`, `9,800`, `1.5kg`, `500ml`, `30입`, `24롤`, `100매`, `2개입`, `1+1` 등 인식 후 탭·단위 자동 맞춤 (100g당 단위가격 문구는 제외) |
| 원문 스니펫 | 인식된 글자를 카드 아래에 잠깐 보여 주고 바로 수정 가능 |
| 기록 저장 | 비교 결과를 기기에 저장(최근 8건) |

## 구조

```
mart-unit-price-app/
├── app/src/main/
│   ├── assets/www/index.html              # 웹 UI + 가격표 파서 (parsePriceTag)
│   ├── java/com/martcalc/unitprice/
│   │   └── MainActivity.kt                # WebView + 카메라/갤러리 + ML Kit OCR
│   ├── res/                                # 레이아웃·테마·아이콘·FileProvider 경로
│   └── AndroidManifest.xml
├── .github/workflows/android-build.yml    # 푸시하면 Debug APK 자동 빌드 + Artifact 업로드
└── (선택) android-release.yml              # 서명된 AAB(플레이스토어용) — 아래 부록 참고
```

웹 UI는 `window.AndroidOcr.pickImage(idx)` 를 호출해 네이티브 카메라/갤러리를 열고, 결과는 `window.onOcrResult(idx, rawText, error)` 로 돌려받습니다. 브라우저에서 열면 같은 버튼이 "글자 붙여넣기" 창으로 동작해 파서를 그대로 시험할 수 있습니다.

## 빌드

### Android Studio
1. `File > Open` 으로 이 폴더를 엽니다.
2. 첫 동기화 후 실행(`Run ▶`)하면 연결된 기기/에뮬레이터에 Debug APK가 설치됩니다.

### 명령줄
```bash
./gradlew assembleDebug
# 결과물: app/build/outputs/apk/debug/app-debug.apk
```

- JDK 17, Android SDK 35(compileSdk/targetSdk), minSdk 24
- ML Kit 한국어 모델은 `com.google.mlkit:text-recognition-korean:16.0.1` (앱에 포함되는 온디바이스 모델)

### GitHub Actions
`main` 브랜치에 푸시하거나 Actions 탭에서 `Android Debug Build` 를 수동 실행하면 빌드 후 **Artifacts → app-debug-apk** 에서 APK를 내려받을 수 있습니다.

## 설치 (서명 없이 바로 써 보기)

1. Actions 실행 결과의 `app-debug-apk` 아티팩트를 내려받아 압축을 풉니다.
2. 안드로이드 폰에서 `app-debug.apk` 를 열고 "출처를 알 수 없는 앱 설치" 를 허용합니다.
3. 첫 스캔 때 카메라 권한을 허용합니다.

## 플레이스토어 출시 준비

1. **업로드 키 만들기** (한 번만, 안전한 곳에 백업)
   ```bash
   keytool -genkeypair -v -keystore upload-keystore.jks \
     -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```
2. **Secrets 등록** — 저장소 `Settings > Secrets and variables > Actions`
   | 이름 | 값 |
   | --- | --- |
   | `ANDROID_KEYSTORE_BASE64` | `base64 -w0 upload-keystore.jks` 결과 |
   | `ANDROID_KEYSTORE_PASSWORD` | 키스토어 비밀번호 |
   | `ANDROID_KEY_ALIAS` | `upload` |
   | `ANDROID_KEY_PASSWORD` | 키 비밀번호 |
3. **릴리즈 워크플로 추가** — 아래 파일을 `.github/workflows/android-release.yml` 로 저장소에 추가합니다.
4. **릴리즈 빌드** — Actions 탭에서 `Android Release Build (Play Store)` 수동 실행 → `app-release-aab` 아티팩트가 `app-release.aab`.
5. **Play Console** 에서 새 앱 만들고 `app-release.aab` 업로드. 이후 버전을 올릴 때는 `app/build.gradle.kts` 의 `versionCode`(정수, 반드시 증가)와 `versionName` 을 수정합니다.
6. Play App Signing 을 쓰면 업로드 키는 구글에 위임되고, 위 키는 업로드 서명에만 쓰입니다.

<details>
<summary><code>.github/workflows/android-release.yml</code> 전체 내용</summary>

```yaml
name: Android Release Build (Play Store)

on:
  workflow_dispatch:

permissions:
  contents: read

jobs:
  bundle:
    name: bundleRelease
    runs-on: ubuntu-latest
    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'

      - name: Set up Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Decode keystore
        env:
          KEYSTORE_BASE64: ${{ secrets.ANDROID_KEYSTORE_BASE64 }}
        run: |
          if [ -z "$KEYSTORE_BASE64" ]; then
            echo "::error::ANDROID_KEYSTORE_BASE64 secret 이 없습니다."
            exit 1
          fi
          echo "$KEYSTORE_BASE64" | base64 -d > release-keystore.jks

      - name: Make gradlew executable
        run: chmod +x ./gradlew

      - name: Build release AAB
        env:
          ANDROID_KEYSTORE_PASSWORD: ${{ secrets.ANDROID_KEYSTORE_PASSWORD }}
          ANDROID_KEY_ALIAS: ${{ secrets.ANDROID_KEY_ALIAS }}
          ANDROID_KEY_PASSWORD: ${{ secrets.ANDROID_KEY_PASSWORD }}
        run: ./gradlew --no-daemon --stacktrace bundleRelease

      - name: Upload release AAB
        uses: actions/upload-artifact@v4
        with:
          name: app-release-aab
          path: app/build/outputs/bundle/release/app-release.aab
          if-no-files-found: error
          retention-days: 90
```

</details>

## 참고

- OCR은 전부 기기 안에서 처리됩니다(네트워크 전송 없음, ML Kit 번들 모델).
- 가격표 인식은 조명·각도에 따라 흔들릴 수 있어, 인식 결과를 카드에 채운 뒤 사용자가 확인·수정하는 흐름입니다.
- 단위가격 환산 기준: 무게 100g, 부피 100ml, 개수 1개. 묶음 수량(`× N`)은 총량에 곱해 계산합니다.
