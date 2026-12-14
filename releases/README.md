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
