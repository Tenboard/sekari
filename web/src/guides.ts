import shareChooser from "./assets/guide/share-chooser.webp";
import shareInfo from "./assets/guide/share-info.webp";
import sharePlatform from "./assets/guide/share-platform.webp";
import shareRange from "./assets/guide/share-range.webp";
import shareDetail from "./assets/guide/share-detail.webp";
import empty from "./assets/guide/empty.webp";
import title from "./assets/guide/title.webp";
import platform from "./assets/guide/platform.webp";
import register from "./assets/guide/register.webp";
import registered from "./assets/guide/registered.webp";
import work from "./assets/guide/work.webp";
import editMenu from "./assets/guide/edit-menu.webp";
import edit from "./assets/guide/edit.webp";
import updated from "./assets/guide/updated.webp";
import quickPlatform from "./assets/guide/quick-platform.webp";
import quickConfirm from "./assets/guide/quick-confirm.webp";
import quickResult from "./assets/guide/quick-result.webp";
import mergeMenu from "./assets/guide/merge-menu.webp";
import choose from "./assets/guide/choose.webp";
import review from "./assets/guide/review.webp";
import merged from "./assets/guide/merged.webp";

export interface Step {
    label: string;
    heading: string;
    description: string;
    image: string;
    alt: string;
    // 원본 캡처(1080 × 2400) 기준으로 표시할 시작 높이와 강조 영역을 지정합니다.
    top: number;
    focus: [left: number, top: number, width: number, height: number];
}

export const guides: Record<string, Step[]> = {
    "#guide/share": [
        {
            label: "공유",
            heading: "작품 링크를 세카리로 공유하세요.",
            description: "리디, 네이버 시리즈, 카카오페이지에서 작품 상세 화면을 여세요. ‘공유하기’를 누르고 앱 목록에서 ‘세카리’를 선택하세요.",
            image: shareChooser, alt: "장송의 프리렌 링크를 공유할 앱 목록에서 책갈피 모양의 세카리 아이콘",
            top: 1380, focus: [222, 2048, 202, 274],
        },
        {
            label: "작품 정보",
            heading: "제목을 확인하고 작품 종류를 고르세요.",
            description: "예시에서는 ‘만화’를 골랐어요. 제목을 불러오지 못했다면 아래의 ‘정보 다시 불러오기’를 누르거나 직접 입력하세요.",
            image: shareInfo, alt: "리디에서 불러온 장송의 프리렌 제목과 작가 아래에 만화가 선택된 모습",
            top: 637, focus: [371, 1443, 338, 152],
        },
        {
            label: "플랫폼",
            heading: "구매한 곳과 작품 링크를 확인하세요.",
            description: "화면을 아래로 내려 보세요. 리디에서 공유했다면 플랫폼에 ‘리디’가 선택되고 작품 링크도 자동으로 채워져요.",
            image: sharePlatform, alt: "플랫폼에 리디가 선택되고 리디 작품 링크가 채워진 화면",
            top: 252, focus: [67, 449, 946, 512],
        },
        {
            label: "보유 범위",
            heading: "범위를 입력하고 ‘작품 등록’을 누르세요.",
            description: "단행본은 ‘권’, 연재는 ‘화’를 고르세요. 1~8권을 샀다면 시작 번호에 1, 끝 번호에 8을 입력하세요.",
            image: shareRange, alt: "보유 범위에 1~8권을 입력한 화면 오른쪽 아래의 작품 등록 버튼",
            top: 1343, focus: [539, 2184, 510, 143],
        },
        {
            label: "확인",
            heading: "서재에서 등록한 작품을 열어 보세요.",
            description: "‘장송의 프리렌’ 표지를 누르면 작품 상세 화면이 열려요. ‘단행본’ 탭에 리디에서 구매한 1~8권이 표시돼요.",
            image: shareDetail, alt: "장송의 프리렌 상세 화면에 총 8권 보유와 리디 1~8권이 표시된 모습",
            top: 197, focus: [46, 902, 985, 194],
        },
    ],
    "#guide/register": [
        {
            label: "추가",
            heading: "서재 오른쪽 위의 + 버튼을 누르세요.",
            description: "서재가 비어 있다면 가운데 ‘작품 추가’를 눌러도 됩니다. 여기서는 작품 링크 없이 직접 등록해 볼게요.",
            image: empty, alt: "빈 서재 상단의 검색과 더보기 사이에 있는 + 버튼",
            top: 64, focus: [816, 83, 128, 128],
        },
        {
            label: "정보",
            heading: "제목을 입력하고 작품 종류를 고르세요.",
            description: "예시에서는 제목에 Starlight를 입력하고 ‘만화’를 골랐어요. 작가와 표지는 나중에 추가해도 됩니다.",
            image: title, alt: "제목에 Starlight를 입력하고 만화를 선택한 작품 공통 정보",
            top: 220, focus: [368, 1019, 344, 154],
        },
        {
            label: "플랫폼",
            heading: "작품을 구매한 곳을 선택하세요.",
            description: "‘플랫폼’ 아래의 ‘선택해 주세요’를 누르세요. 예시에서는 리디를 선택하고 작품 링크는 비워 둡니다.",
            image: platform, alt: "리디, 네이버 시리즈, 카카오페이지가 보이는 플랫폼 선택 메뉴",
            top: 724, focus: [81, 1040, 302, 125],
        },
        {
            label: "범위",
            heading: "범위를 입력하고 ‘작품 등록’을 누르세요.",
            description: "단행본은 ‘권’, 연재는 ‘화’를 고르세요. 1~3권이면 시작 번호에 1, 끝 번호에 3을 적으세요. 한 권만 샀다면 두 칸에 같은 번호를 적으세요.",
            image: register, alt: "권 단위로 1부터 3까지 입력한 화면 아래의 작품 등록 버튼",
            top: 1343, focus: [539, 2184, 510, 143],
        },
        {
            label: "확인",
            heading: "서재에 새 작품이 생겼어요.",
            description: "등록한 작품을 누르면 어느 플랫폼에서 몇 권까지 샀는지 확인할 수 있어요.",
            image: registered, alt: "서재에 Starlight 한 작품이 등록된 모습",
            top: 100, focus: [12, 353, 361, 666],
        },
    ],
    "#guide/ranges": [
        {
            label: "작품 열기",
            heading: "작품을 열고 더보기(⋮)를 누르세요.",
            description: "서재에서 ‘장송의 프리렌’을 열면 리디 1~7권이 보여요. 새로 산 8권을 추가해 볼게요.",
            image: work, alt: "장송의 프리렌 7권 보유 화면의 오른쪽 위 더보기 버튼",
            top: 95, focus: [945, 106, 122, 96],
        },
        {
            label: "범위 선택",
            heading: "‘보유 범위 수정’을 선택하세요.",
            description: "여러 플랫폼이나 범위가 있다면 수정할 항목을 먼저 선택하세요.",
            image: editMenu, alt: "작품 상세 더보기 메뉴의 두 번째 항목인 보유 범위 수정",
            top: 95, focus: [715, 358, 350, 125],
        },
        {
            label: "수정",
            heading: "끝 번호를 8로 바꾸고 ‘저장’을 누르세요.",
            description: "시작 번호는 1로 두고 끝 번호만 7에서 8로 바꿉니다. 선택한 플랫폼이 리디인지도 확인하세요.",
            image: edit, alt: "리디 1~7권의 끝 번호를 8로 바꾼 보유 범위 수정 창",
            top: 694, focus: [752, 1395, 137, 123],
        },
        {
            label: "확인",
            heading: "리디 1~8권으로 바뀌었어요.",
            description: "다음에 9권을 사면 ‘1~8권’을 길게 누르세요. 확인 창에서 ‘추가’를 누르면 끝 번호를 직접 고치지 않아도 9권이 저장됩니다.",
            image: updated, alt: "총 8권 보유와 리디 1~8권이 표시된 상세 화면",
            top: 197, focus: [46, 902, 985, 194],
        },
    ],
    "#guide/quick-add": [
        {
            label: "길게 누르기",
            heading: "‘연재’ 탭에서 보유 범위를 길게 누르세요.",
            description: "네이버 시리즈에서 43화를 샀다고 해 볼게요. 작품 상세에서 ‘1~28화’를 길게 누르고, 목록이 뜨면 네이버 시리즈를 고르세요.",
            image: quickPlatform, alt: "플랫폼별 묶음에서 리디 1~42화 아래에 있는 네이버 시리즈 1~28화",
            top: 548, focus: [42, 1102, 996, 189],
        },
        {
            label: "번호 확인",
            heading: "회차를 확인하고 ‘추가’를 누르세요.",
            description: "구매처가 달라도 가장 높은 보유 회차를 기준으로 해요. 리디에서 42화까지 샀으니 네이버 시리즈에 추가할 번호는 43화예요.",
            image: quickConfirm, alt: "네이버 시리즈에 43화를 추가할지 묻는 창과 추가 후 보유 범위 1~28화, 43화",
            top: 705, focus: [749, 1405, 145, 125],
        },
        {
            label: "결과",
            heading: "네이버 시리즈에 43화만 추가됐어요.",
            description: "‘+1화’ 표시와 보유 범위 ‘1~28화, 43화’를 확인하세요. 잘못 추가했다면 화면 아래에 잠시 나타나는 ‘실행 취소’를 누르세요.",
            image: quickResult, alt: "네이버 시리즈 보유 범위가 1~28화, 43화로 바뀌고 옆에 +1화가 표시된 화면",
            top: 548, focus: [42, 1102, 996, 189],
        },
    ],
    "#guide/merge": [
        {
            label: "시작",
            heading: "더보기(⋮)에서 ‘다른 작품과 합치기’를 선택하세요.",
            description: "같은 작품이 두 번 등록됐다면 그중 하나를 여세요. 여기서는 리디 1~8권과 네이버 시리즈 9~15권을 합쳐 볼게요.",
            image: mergeMenu, alt: "작품 상세 더보기 메뉴에서 작품 삭제 바로 위에 있는 다른 작품과 합치기",
            top: 95, focus: [715, 858, 350, 130],
        },
        {
            label: "작품 선택",
            heading: "합칠 작품을 목록에서 고르세요.",
            description: "‘현재 작품’ 아래에서 제목을 검색할 수 있어요. 제목이 같아도 다른 작품일 수 있으니 작가와 표지를 확인하세요.",
            image: choose, alt: "서재 검색창 바로 아래에 표시된 두 번째 장송의 프리렌",
            top: 460, focus: [35, 1149, 1010, 246],
        },
        {
            label: "남길 정보",
            heading: "두 작품을 비교하고 남길 정보를 고르세요.",
            description: "‘남길 작품 정보’에서 제목과 표지를 유지할 작품을 고르세요. 예시에서는 표지가 있는 작품 #7을 남깁니다.",
            image: review, alt: "남길 작품 정보에서 장송의 프리렌 작품 #7을 선택한 상태",
            top: 215, focus: [32, 687, 645, 137],
        },
        {
            label: "미리보기",
            heading: "합치기 전에 미리보기를 확인하세요.",
            description: "합치면 두 작품을 다시 분리할 수 없어요. 플랫폼과 보유 범위가 맞으면 ‘이 내용으로 합치기’를, 잘못 골랐다면 ‘취소’를 누르세요.",
            image: review, alt: "두 플랫폼의 총 15권 미리보기와 이 내용으로 합치기 버튼",
            top: 1210, focus: [27, 2005, 446, 135],
        },
        {
            label: "결과",
            heading: "두 플랫폼의 15권이 한 작품에 모였어요.",
            description: "‘작품 정보 보기’를 누르면 합쳐진 작품을 열 수 있어요. 두 플랫폼에서 같은 권을 샀다면 전체 권수에는 한 번만 포함됩니다.",
            image: merged, alt: "리디 1~8권과 네이버 시리즈 9~15권이 한 작품에 모인 합치기 결과",
            top: 221, focus: [28, 1049, 381, 133],
        },
    ],
};
