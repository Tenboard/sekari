# 작품 등록 팝업 두 건의 수정 계획

## 1. 같은 제목의 작품 등록 확인창

현재 확인창에는 서재에 저장된 보유 범위만 보입니다. 예를 들어 리디에서 1~3권을 보유한 작품에 4~6권을 추가할 때, 사용자가 저장을 확정하기 전에 두 범위를 한 화면에서 대조할 수 있도록 합니다.

1. 저장 직전 검증을 마친 `NewWorkRequest.items`에서 이번에 입력한 플랫폼·권/화·범위를 가져와 `RegistrationWorkChoice`에 전달합니다. 플랫폼이 여러 개거나 범위가 떨어져 있어도 실제로 저장할 항목을 모두 표시합니다. [저장 요청 생성](feature/library/src/main/kotlin/io/github/sekari/feature/library/registration/RegistrationSaveRequest.kt) · [후보 조회와 저장 분기](feature/library/src/main/kotlin/io/github/sekari/feature/library/registration/RegistrationViewModel.kt)
2. 확인창 상단 오른쪽에 **취소**를 두고, 본문에는 **이번에 입력한 항목**과 **내 서재의 작품**을 차례로 배치합니다. 하단에는 기존 작품에 추가하는 기본 버튼과 **새 작품으로 등록** 보조 버튼을 전체 너비로 쌓습니다. 후보가 하나이면 **이 작품에 추가**, 여러 개이면 **선택한 작품에 추가**로 표시하고 후보를 고른 뒤 활성화합니다. [등록 확인창](feature/library/src/main/kotlin/io/github/sekari/feature/library/registration/RegistrationWorkChoiceDialog.kt)
3. **완료 기준**은 기존 보유분 1~3권과 이번 입력 4~6권이 각각 올바른 위치에 보이고, 추가하면 선택한 작품에만 입력분이 반영되는 것입니다. 취소하면 초안으로 돌아가고, **새 작품으로 등록**을 누르면 별도 작품이 저장되어야 합니다. 보유 단위를 지정하지 않은 경우에는 기존 작품에 추가할 수 없는 이유도 표시합니다. 단일·복수 후보와 각 저장 결과를 기존 [등록 통합 테스트](feature/library/src/androidTest/kotlin/io/github/sekari/feature/library/registration/RegistrationMetadataIntegrationTest.kt)에서 검증합니다.

## 2. 등록 폼의 링크 정보

현재 **링크 정보**를 누르면 플랫폼 항목 안에서 설명이 펼쳐져 아래의 보유 범위 입력란이 밀립니다. 시안처럼 해당 플랫폼의 링크 버튼 옆에서 별도 팝업을 열고, 닫으면 입력하던 위치로 돌아오도록 합니다.

1. 직접 등록과 공유 등록이 함께 쓰는 플랫폼 입력란에서 **링크 정보**를 누르면 그 항목의 현재 입력을 읽습니다. 원본 링크를 표시하고, 같은 원본을 조회해 확인한 최종 주소가 원본과 다를 때만 **확인한 최종 링크**를 함께 표시합니다. 빈 입력이나 주소를 해석할 수 없는 입력에는 기존 파서에 맞는 안내를 표시합니다. [플랫폼 입력란과 기존 링크 표시](feature/library/src/main/kotlin/io/github/sekari/feature/library/registration/RegistrationForm.kt)
2. **닫기**와 시스템 뒤로 가기는 모두 팝업만 닫도록 합니다. 팝업을 열기 위해 링크를 다시 조회하지 않으며, 주소를 편집한 직후에도 이전 주소의 최종 링크가 섞이지 않게 합니다.
3. **완료 기준**은 직접·공유 등록에서 원본만 있는 링크, 최종 주소가 같은 링크, 최종 주소가 다른 단축 링크를 각각 열었을 때 표시가 위 규칙과 일치하는 것입니다. 두 플랫폼 중 두 번째 항목을 누르거나 주소를 바꾼 직후에도 선택한 항목의 최신 주소만 보이고, 닫은 뒤 입력값과 스크롤 위치가 유지되는지 Compose UI 테스트로 확인합니다.

## 시안 대조

두 변경은 각각 구현하고 검증합니다. 기존 비교와 같은 360dp 세로 화면에서 동일한 입력으로 다시 캡처해 등록 확인창의 두 범위·버튼 순서와 링크 정보 팝업의 주소·닫기 위치를 시안 옆에서 대조합니다. 큰 글꼴에서도 긴 주소와 하단 버튼을 끝까지 읽고 누를 수 있는지 확인합니다.
