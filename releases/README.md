# 세카리 APK 배포

## 버전과 서명

앱 ID는 `io.github.sekari`입니다. 첫 배포 전에 배포 전용 키를 정하고 저장소 밖에 별도로 백업하세요. 같은 ID와 서명을 유지해야 기존 서재를 지우지 않고 업데이트할 수 있습니다. 개발용 디버그 서명으로 설치한 앱과는 호환되지 않습니다.

버전은 루트 `gradle.properties`에서 한 번만 지정합니다. 매 배포마다 `sekari.versionCode`를 증가시키고 `sekari.versionName`을 변경하세요. 첫 버전은 `1`과 `0.1.0`입니다. 첫 Git 태그부터 Room 스키마 변경에 마이그레이션이 필요합니다.

로컬에서 서명할 때는 해당 빌드 프로세스에만 다음 환경 변수를 설정하고 `./gradlew --no-daemon :app:assembleRelease`를 실행하세요.

| 환경 변수 | 값 |
| --- | --- |
| `SEKARI_KEYSTORE_PATH` | 키 저장소의 절대 경로 또는 프로젝트 루트 기준 경로 |
| `SEKARI_STORE_PASSWORD` | 키 저장소 비밀번호 |
| `SEKARI_KEY_ALIAS` | 배포 키 별칭 |
| `SEKARI_KEY_PASSWORD` | 배포 키 비밀번호 |

Debug 빌드는 위 환경 변수가 일부만 설정돼 있어도 기본 디버그 키로 서명합니다.

Release 빌드에서는 `SEKARI_KEYSTORE_PATH`를 지정하면 나머지 세 변수가 필요합니다. 빠진 값이 있으면 해당 변수 이름을 표시하고 빌드를 중단합니다. 경로를 지정하지 않으면 미서명 APK가 생성되므로 배포할 수 없습니다.

서명된 결과물은 `app/build/outputs/apk/release/app-release.apk`입니다. 배포 전에 Android SDK Build Tools의 `apksigner verify --print-certs`로 배포 인증서 SHA-256을 확인하세요. 키와 비밀번호는 커밋하거나 로그에 출력하지 마세요.

## GitHub Actions 최초 설정

1. 저장소의 **Settings → Environments**에서 `release` 환경을 만들고 배포 대상을 신뢰하는 `v*` 태그로 제한하세요. 태그 생성·수정 권한을 제한하고 배포 전에 태그가 가리키는 커밋을 검토하세요.
2. 이 환경의 **Secrets**에 키 저장소 파일을 한 줄짜리 Base64로 인코딩한 `SEKARI_KEYSTORE_BASE64`와 위 표의 `SEKARI_STORE_PASSWORD`, `SEKARI_KEY_ALIAS`, `SEKARI_KEY_PASSWORD`를 등록하세요. Base64 문자열도 키와 동일하게 보호하세요. 키 파일 경로는 실행기가 지정합니다.
3. **Variables**에 배포 인증서의 SHA-256 지문을 `SEKARI_CERT_SHA256`으로 등록하세요. 신뢰할 수 있는 배포 키의 인증서에서 얻은 64자리 16진수를 사용하세요. 콜론으로 구분한 지문도 허용합니다.
4. 첫 공개 전에는 저장소 이력에 비밀 정보가 없는지 확인하세요. 저장소를 공개해야 로그인하지 않은 사용자도 업데이트 파일을 받을 수 있습니다.

## 버전별 배포 절차

1. 첫 배포 이후에는 사전 출시를 포함해 직전 게시본보다 높은 버전 코드를 사용하세요. 버전 이름은 정식 버전은 `0.1.0`, 사전 출시 버전은 `0.2.0-beta.1`처럼 지정하세요.
2. [0.1.0.md](0.1.0.md)처럼 `releases/<버전 이름>.md`에 변경 사항을 적으세요. 각 항목은 `- `로 시작하는 한 줄입니다. 같은 파일을 GitHub 본문과 앱에 표시할 목록으로 사용합니다.
3. 프로젝트 루트에서 `./gradlew :build-logic:test`를 실행해 배포 검증과 `update.json` 생성 규칙을 검사하세요. Windows PowerShell에서는 `.\gradlew.bat :build-logic:test`를 사용하세요. 테스트에는 태그나 서명 키가 필요하지 않습니다.
4. 배포할 커밋에 새 태그를 만들어 원격에 푸시하면 [배포 워크플로](../.github/workflows/release.yml)가 실행됩니다. 태그는 버전 이름 앞에 `v`를 붙입니다. `v0.1.0`은 Latest로 게시하고 `v0.2.0-beta.1`은 Pre-release로 게시해 기존 Latest를 유지합니다.

[공통 검사](../.github/workflows/android.yml)를 통과하면 배포 작업을 한 번에 하나씩 실행합니다. 초안을 제외하고 게시 시간이 가장 최근인 릴리스의 `update.json`을 가져옵니다. 게시된 릴리스가 없을 때만 첫 배포로 처리합니다. 이전 파일 다운로드나 버전 확인에 실패하면 게시를 중단합니다.

## 업데이트 정보 생성

배포 워크플로는 Release 빌드와 Lint를 마친 뒤 `apksigner`로 APK 서명을 검증하고 `aapt2`로 APK 정보를 추출합니다. 이어서 `./gradlew --no-daemon :app:generateReleaseMetadata`를 실행합니다.

| 입력 | 용도 |
| --- | --- |
| `RUNNER_TEMP` | 서명된 `sekari.apk`, 서명 검증 결과 `certificate.txt`, APK 정보 `badging.txt`가 있는 작업 디렉터리입니다. 첫 배포 이후에는 직전 배포의 `update.json`을 `previous.json`으로 함께 둡니다. |
| `GITHUB_REF_NAME` | APK의 버전 이름과 대조할 Git 태그입니다. |
| `SEKARI_CERT_SHA256` | APK 서명 인증서와 대조할 배포 인증서의 SHA-256 지문입니다. |
| `releases/<버전 이름>.md` | 앱에 표시할 변경 사항입니다. |

Gradle Task는 인증서, 앱 ID, 디버그 가능 여부, 태그, 버전 코드 증가 여부와 변경 사항을 검사합니다. 검증에 성공하면 `$RUNNER_TEMP/update.json`을 생성합니다. `versionCode`, `versionName`, `minSdk`는 APK에서 읽습니다. `releaseDate`는 생성 시점의 UTC 날짜이며 `changes`는 Markdown 항목의 순서를 따릅니다.

서명 검증을 마친 `sekari.apk`의 크기는 `apkSizeBytes`에 바이트 단위 정수로, 파일 전체의 SHA-256은 `apkSha256`에 소문자 16진수 64자리로 기록합니다. `SEKARI_CERT_SHA256`은 서명 인증서를 확인할 때 사용합니다. APK가 없거나 비어 있으면 배포를 중단합니다.

## 정식 배포 후 확인

로그아웃 상태에서 다음 파일을 확인하세요.

- 최신 정보는 `https://github.com/Tenboard/sekari/releases/latest/download/update.json`에서 확인합니다.
- APK는 확인한 버전에 맞춰 `https://github.com/Tenboard/sekari/releases/download/v<버전 이름>/sekari.apk`에서 받습니다.
- 내려받은 APK의 바이트 수와 SHA-256이 같은 버전의 `update.json`에 기록된 `apkSizeBytes`, `apkSha256`과 각각 일치하는지 확인하세요.
