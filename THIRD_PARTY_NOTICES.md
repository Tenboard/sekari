# 외부 라이브러리와 자료 출처

세카리의 라이선스는 [Apache License 2.0](LICENSE)입니다. 아래는 앱에서 사용하는 주요 외부 구성요소와 테스트 자료의 출처입니다. 각 자료에는 해당 프로젝트의 라이선스와 고지가 적용됩니다.

## 아이콘

[Material Symbols Rounded](https://developers.google.com/fonts/docs/material_symbols)는 Google LLC의 아이콘으로 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)에 따라 사용합니다.

[원본 SVG](https://github.com/google/material-design-icons/tree/master/symbols/web)를 Android VectorDrawable로 변환했습니다. 뒤로 가기와 다음 화살표는 오른쪽에서 왼쪽으로 쓰는 언어에서 방향을 반전하고, 런처 아이콘은 `library_books`의 크기를 조정해 사용합니다. [사용한 아이콘 목록과 변경 내역, 라이선스 전문](core/ui/src/main/assets/licenses/material-symbols.txt)은 APK의 `assets/licenses/material-symbols.txt`에도 포함됩니다.

## 주요 라이브러리

| 사용처 | 프로젝트 | 라이선스 |
| --- | --- | --- |
| 화면, 탐색, 데이터 저장 | [AndroidX](https://github.com/androidx/androidx) · Compose, Material 3, Navigation 3, Room, DataStore | [Apache 2.0](https://github.com/androidx/androidx/blob/androidx-main/LICENSE.txt) |
| 언어와 비동기 처리, 직렬화 | [Kotlin](https://github.com/JetBrains/kotlin), [Coroutines](https://github.com/Kotlin/kotlinx.coroutines), [Serialization](https://github.com/Kotlin/kotlinx.serialization) | Apache 2.0 |
| 의존성 주입 | [Dagger / Hilt](https://github.com/google/dagger) | Apache 2.0 |
| 네트워크와 입출력 | [OkHttp](https://github.com/square/okhttp), [Okio](https://github.com/square/okio) | Apache 2.0 |
| 표지 표시, 목록 정렬 | [Coil](https://github.com/coil-kt/coil), [Reorderable](https://github.com/Calvin-LL/Reorderable) | Apache 2.0 |
| 작품 페이지 HTML 분석 | [jsoup](https://jsoup.org/) | [MIT](https://jsoup.org/license) |

프로젝트에서 지정한 버전은 [Gradle 버전 카탈로그](gradle/libs.versions.toml)에서 확인할 수 있습니다. APK의 `META-INF`에는 jsoup의 `jsoup/LICENSE`, Jakarta Dependency Injection의 `NOTICE.md`, DataStore에 포함된 [Protocol Buffers](https://github.com/protocolbuffers/protobuf/blob/main/LICENSE)의 `androidx/datastore/datastore-preferences-external-protobuf/LICENSE.txt` 등이 있습니다.

OkHttp에서 제공하는 `assets/PublicSuffixDatabase.list`는 [Public Suffix List](https://publicsuffix.org/list/)를 사용합니다. [목록 원본](https://publicsuffix.org/list/public_suffix_list.dat)과 [Mozilla Public License 2.0](https://www.mozilla.org/MPL/2.0/)을 참고하세요.

## 테스트 자료

작품 정보 추출 테스트에는 리디, 네이버 시리즈, 카카오페이지의 [공개 응답 발췌본](core/data/src/test/resources/metadata/public/2026-11-18)과 [카카오페이지 렌더링 결과 발췌본](core/data/src/test/resources/metadata/rendered/2026-11-18)을 사용합니다. 원본 주소와 수집 날짜는 각 파일의 주석에 기록했습니다.

[WebView 계측 테스트용 HTML](feature/library/src/androidTest/assets/metadata/webview)은 메타데이터가 늦게 나타나거나 누락되는 경우를 재현하기 위해 작성한 예제입니다. 위 테스트 자료는 배포 APK에 포함되지 않습니다.
