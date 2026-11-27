# 프로젝트 UI/UX 지침

- 이 프로젝트는 Android 네이티브 Kotlin + Jetpack Compose 앱입니다. UI/UX 설계·구현·리뷰에는 `.agents/skills/ui-ux-pro-max/SKILL.md`를 적용하고, 사용자가 스택을 생략하면 항상 `jetpack-compose`를 기본 대상으로 사용하세요.
- 스택별 가이드 검색에는 반드시 `--stack jetpack-compose`를 사용하세요. 공통 색상·타이포그래피·UX 검색은 별도 `--domain` 검색으로 유지하세요.
- 기존 `LibraryApp.kt`의 Material 3 테마와 컴포넌트를 우선 재사용하고, 스킬의 웹·iOS 규칙을 Android에 그대로 적용하지 마세요. Android 검토 항목과 API 호환성 확인은 설치된 스킬의 Compose 지침을 따르세요.
- 모든 ViewModel의 외부 공개 UI 상태는 읽기 전용 `StateFlow`로 통일하세요. 직접 변경하는 상태는 `private MutableStateFlow`와 `asStateFlow()`로 노출하고, 기존 Flow에서 파생하는 상태는 `stateIn()`을 사용하세요. ViewModel에서 Compose의 `mutableStateOf`로 상태를 노출하지 마세요.
- ViewModel의 앱 의존성은 Hilt의 `@Inject` 주 생성자에서 Repository 또는 UseCase를 직접 받으세요. `SavedStateHandle`은 상태 복원에 사용하고, 화면에서 전달하는 런타임 인자가 필요하면 `@AssistedInject` 주 생성자와 `@Assisted` 인자를 사용하세요. 테스트는 같은 생성자에 테스트용 Repository 또는 UseCase를 전달하세요.
- Compose 화면은 ViewModel의 상태를 `collectAsStateWithLifecycle()`로 수집하고, 화면 인자와 `LaunchedEffect`의 키·본문에는 수집한 값을 사용하세요. 화면에서 `StateFlow.value`를 직접 읽어 관찰을 대체하지 마세요. 화면 내부의 일시적인 UI 상태는 기존 `remember`·`rememberSaveable`을 사용할 수 있습니다.
- 상태 저장 방식 변경 시 `SavedStateHandle` 복원·저장, 입력 검증, 오류 처리, 작업 취소·정리 동작을 보존하세요. `stateIn()`의 `SharingStarted` 정책은 해당 작업의 수명 요구에 맞게 선택하고, `StateFlow` 사용만으로 상위 Flow 수집이 중단된다고 가정하지 마세요.
- Compose 호출에서 전달하는 인자는 Kotlin 문법이 허용하면 `text = ...`, `modifier = ...`처럼 이름을 명시하세요. 마지막 람다는 기존 trailing lambda 형태를 유지하고, 생략된 기본 인자를 새로 나열하지 마세요. 함수 타입 호출과 vararg처럼 이름 지정에 제약이 있는 경우는 예외입니다. 이는 작성 규칙이며 ktlint가 인자 이름을 자동으로 추가하지는 않습니다.
- Compose 호출의 괄호 안 인자가 1개이면 기존 줄 길이·줄바꿈 규칙 안에서 한 줄 작성을 허용하고, 2개 이상이면 여는 괄호 다음 줄부터 인자를 각각 별도 줄에 작성하세요. 여러 줄 호출은 마지막 인자 뒤에도 쉼표를 붙이고 닫는 괄호를 별도 줄에 두세요. 괄호 밖 trailing lambda는 인자 개수에서 제외하고 기존 형태를 유지하세요. 이는 작성 규칙이며 ktlint 기본 설정은 인자 개수에 따른 줄바꿈을 강제하지 않습니다. 다른 포맷 규칙은 그대로 유지하세요.
- Modifier 체인은 `modifier = Modifier` 또는 `modifier = modifier`까지 같은 줄에 쓰고, 이어지는 `.fillMaxWidth()` 등의 호출부터 줄바꿈하세요. `.editorconfig`의 `multiline-expression-wrapping` 규칙만 비활성화하며 다른 포맷 규칙은 유지하세요.
- 새로 추가하거나 교체하는 아이콘은 공식 **Material Symbols Rounded**로 통일하세요. 현재의 Android VectorDrawable 포함 방식을 유지하고, `material-icons-extended`나 다른 아이콘 스타일을 혼용하지 마세요.
- 필요한 아이콘만 `core/ui/src/main/res/drawable/ms_<name>_24.xml`에 추가하고, 공통 `AppSymbol`·`AppIcon`을 통해 사용하세요. 기존 기본값(weight 400, grade 0, fill 0, optical size 24)을 따르며, 출처·변환 내역과 `core/ui/src/main/assets/licenses/material-symbols.txt`의 아이콘 목록을 함께 갱신하세요.
- 프로젝트 맞춤 설정과 원본 자료의 구분 및 업데이트 절차는 `docs/ui-ux-pro-max.md`에 있습니다. 업데이트 후에도 Compose 기본값과 이 프로젝트 지침을 보존하세요.

## 시간값 작성 규칙

- 시간 간격·지연·타임아웃은 `kotlin.time.Duration`을 우선 사용하고, `5_000.milliseconds`, `5.seconds`처럼 단위를 명시하세요. `withTimeoutOrNull` 등 `Duration` 오버로드를 지원하는 API에는 단위 없는 숫자 대신 `Duration`을 전달하세요.
- 숫자 타입의 시간값만 받는 API에는 호출 경계에서 `inWholeMilliseconds` 등 해당 API의 단위에 맞게 변환하세요. 기존 시간 단위와 실제 대기 시간은 유지하세요.

## Repository 구현 규칙

- Repository는 `<Name>Repository` 인터페이스로 정의하고, data 계층의 구현체는 `<Name>RepositoryImpl`로 명명하세요.
- 인터페이스는 `<Name>Repository.kt`, 구현체는 `<Name>RepositoryImpl.kt`에 각각 선언하세요. Repository 인터페이스와 구현체를 같은 파일에 작성하지 마세요.

## 브랜치 이름

- 새 작업 브랜치는 `type/작업-설명` 형식으로 이름을 지으세요. 접두사는 작업의 주된 목적에 따라 기능 추가는 `feat/`, 버그 수정은 `fix/`, 리팩터링은 `refactor/`처럼 정하세요. 예시는 `fix/merge-platform-holding-ranges`입니다.

## PR 제목

- 새 PR의 제목은 `type: 한국어로 변경 결과` 형식으로 작성하세요. PR의 주된 목적에 맞는 영문 소문자 유형(`feat`, `fix`, `refactor` 등)을 하나 고르고, 무엇이 달라지는지 한국어로 구체적으로 적으세요. 예시는 `feat: 작품 상세에서 플랫폼 링크 열기`입니다.

## 후속 작업 메모

- 링크 등록 개선은 2026-11-27 합의한 계획입니다. 1단계 후보 조회 API는 `51631a1`, 2단계 텍스트·종류 전환과 미지정 새 등록 제한은 `66a5f20`으로 커밋했습니다. 3단계 공통 정보·표지 적용은 `2b59a62`로 커밋했습니다. 4단계 후보 선택 UI와 스낵바 연결은 `66d9e19`로 커밋했습니다. 5단계 최종 저장 회귀는 2026-11-28 로컬 자동 검증을 완료했습니다. 직접 종류를 바꾼 뒤 재조회할 때 이전 종류로 돌아가던 경계 오류를 보완했으며, 실제 종류 변경은 이전 DB 적용 기록을 종료해 다음 조회의 복귀값으로 사용합니다. 같은 종류 재선택은 기존 상태를 유지합니다. JVM 276개와 관련 계측 45개가 통과했고 S907N 실기기·실서비스 검증은 남아 있습니다. 후보 선택은 매 조회마다 초기화하고, 입력 변경·새 조회·저장·화면 종료 후 이전 스낵바를 취소·소비합니다. 저장 시 기존 작품 추가/새 작품 선택은 별도 흐름으로 유지합니다. 새 초안 저장은 v7 한 형식으로 통일하고 과거 v1~v6는 복원에서 지원합니다. 선택 정보 유무는 기존 상태 필드에 기록해 일반 초안의 저장 용량 경계를 보존합니다. `링크 일치 우선 → 제목 비교 → 애매하면 사용자 선택` 순서로 기존 작품을 찾고, 복수 후보에는 썸네일·제목·종류를 표시합니다. 기존 표지·제목·작가·종류만 초안에 적용하며 플랫폼·링크·권/화·범위는 유지합니다. 스낵바의 `링크 정보 사용`은 공통 정보를 초기화해 링크 값만 적용하고, 종류는 DB 적용 전 선택값으로 되돌립니다. 저장 표지 원본은 삭제하지 않습니다. 미지정 새 작품 등록은 화면과 Repository에서 거부하되 기존 미지정 데이터의 조회·수정·추가 API는 유지하고, 저장 시 기존 작품 추가/새 작품 선택도 유지합니다. 자세한 정책과 단계별 진행은 `docs/decisions.md`의 같은 날짜 기록을 따르며, 남은 단계는 별도 요청 시 진행합니다.
- 링크 등록 코드 리뷰 보완은 2026-11-28 로컬 검증을 완료했습니다. 저장 용량 초과로 입력이 거부될 때 기존 후보·스낵바 액션을 먼저 지우던 순서를 수정했습니다. 입력 무효화 조건은 `invalidatesWorkInfo()`, 용량 검증 후 무효화·상태 반영은 `publishState()`, 조회 Job 수명은 `launchWorkInfo()`, 공통 정보 전환 시 표지 해제는 `resetCoverSelection()`에서 담당합니다. 기존 요청 ID 검증과 원본/임시 표지 소유권을 유지합니다. JVM 276개·계측 55개가 통과했고 5단계 변경의 의도를 보존했습니다. 세부 검증과 한계는 `docs/testing.md`를 따릅니다.
- 등록 초안은 2026-11-28 유지보수성 재검토 후 새 저장을 v7 하나로 통일했습니다. v1~v6는 복원에서만 지원하고, 최신 저장 함수에 의존하지 않는 고정 데이터로 호환성을 검증합니다. v7의 기존 상태 필드에 중단/DB 정보 존재 표시를 담아 v5/v6의 128 KiB 경계에서 크기 증가 없이 재저장합니다. 앞으로 입력 내용으로 과거 저장 형식을 선택하는 분기를 늘리지 마세요. 조회/링크 전환의 길이 제한은 기존 `workTitleLengthError()`·`workAuthorError()`를 재사용합니다. JVM 283개·계측 44개와 CI 필수 검사가 통과했으며, 세부 검증·한계는 `docs/testing.md`의 통합 기록을 따릅니다. 5단계 검증·초안 통합·리뷰 개선을 이번 커밋에 함께 포함합니다.
- 서재 카드는 `workId`당 한 장입니다. 작품 상세의 단행본(권)·연재(화) 탭은 보유 단위입니다. 같은 작품에서는 각 단위에 플랫폼별 링크·범위·보유 수를 모으고, 소장판·특별판 등의 판본 이름은 사용하지 않습니다. 결정 기록은 `docs/decisions.md`에 있습니다.
- StateFlow 전환은 `637db86` (`refactor: expose ViewModel state as StateFlow`)으로 별도 커밋했습니다. 공유 파싱·메타데이터 관련 미커밋 변경은 이 커밋에 포함하지 않았습니다.
- `UiState` 통합은 StateFlow 전환과 분리한 후속 작업으로 보류합니다. 우선 `LibraryViewModel`의 목록·로딩·오류를 같은 상태로 갱신하고, 다음으로 등록 화면의 기존 폼 상태를 재사용해 표지·진행·종료 상태의 통합을 검토합니다. `AppViewModel`·`SettingsViewModel` 통합은 필요성이 생길 때 판단합니다.
- 통합 시 관련 값은 하나의 원본 상태에서 함께 갱신하세요. 여러 Flow를 `combine()`으로 묶는 것만으로 원자적 갱신을 보장한다고 보지 마세요. 등록 초안의 저장·복원 경계와 비동기 표지 정리 단계를 유지하고, 일시적인 종료·메시지 상태를 초안에 저장하지 마세요. 후속 구현은 별도 요청 시 진행합니다.
- 저장된 작품의 상세에서 빈 텍스트나 길이 제한을 넘는 Android 공유를 받으면 공용 스낵바에 전달된 오류가 상세의 별도 호스트에 표시되지 않습니다. 현재 화면과 입력을 보존하면서 거부 사유를 그 자리에서 한 번 안내하는 흐름을 검증하세요.
- 공유 등록 취소 시 `finishRegistration()`이 초안을 지운 뒤 임시 표지를 정리하고 화면을 닫습니다. 그 사이에 프로세스 상태가 저장·복원되면 `sharedDraftStarted`만 남아 빈 공유 미리보기가 열릴 수 있습니다. 종료 의도를 복원해 서재로 돌아가는지와 임시 파일 정리를 함께 검증하세요.
- 서재에 등록 성공 스낵바가 보이는 동안 상세로 이동하면 공용 `SnackbarHost`의 표시 타이머는 취소되지만 `LibraryApp`의 `showSnackbar()`는 같은 메시지를 계속 기다립니다. 2026-11-25 SM_S901N에서 등록 성공 안내 표시 → 상세에서 6초 이상 대기 → 서재 복귀 시 같은 안내 재표시를 확인했습니다. 후속 수정 시 등록 직후 첫 안내는 보이고, 상세 방문 후 돌아와서는 이미 보여 준 안내가 반복되지 않는지 검증하세요.
