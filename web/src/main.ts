import fontLicense from "pretendard/dist/LICENSE.txt?raw";
import iconLicense from "@material-symbols/svg-400/LICENSE?raw";
import { guides, type Step } from "./guides";

declare const __APP_VERSION__: string;
declare const __PUBLISHED__: boolean;

const menu = document.querySelector<HTMLButtonElement>("#menu")!;
const header = document.querySelector("header")!;

function setMenu(open: boolean) {
    menu.ariaExpanded = String(open);
    menu.ariaLabel = open ? "메뉴 닫기" : "메뉴 열기";
}

menu.addEventListener("click", () => setMenu(menu.ariaExpanded !== "true"));
document.addEventListener("click", (event) => {
    if (menu.ariaExpanded === "true" && !event.composedPath().includes(menu)) setMenu(false);
});
document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && menu.ariaExpanded === "true") {
        setMenu(false);
        menu.focus();
    }
});
header.addEventListener("focusout", (event) => {
    if (event.relatedTarget instanceof Node && !header.contains(event.relatedTarget)) setMenu(false);
});
matchMedia("(max-width: 56rem)").addEventListener("change", () => setMenu(false));

const preview = document.querySelector<HTMLDialogElement>("#preview")!;
const previewTitle = preview.querySelector("h2")!;
const previewScroll = preview.querySelector<HTMLElement>(".preview-scroll")!;
const enlarged = preview.querySelector("img")!;
const previewHighlight = preview.querySelector<HTMLElement>(".preview-highlight")!;

function positionHighlight(marker: HTMLElement, step: Step, top: number, frameHeight: number) {
    const [x, y, width, height] = step.focus;
    marker.style.left = `${x / 1080 * 100}%`;
    marker.style.top = `${(y - top) / frameHeight * 100}%`;
    marker.style.width = `${width / 1080 * 100}%`;
    marker.style.height = `${height / frameHeight * 100}%`;
}

function centerPreviewHighlight() {
    if (!preview.open || previewHighlight.hidden) return;
    previewScroll.scrollTop = previewHighlight.offsetTop
        + (previewHighlight.offsetHeight - previewScroll.clientHeight) / 2;
}

matchMedia("(orientation: landscape)").addEventListener("change", centerPreviewHighlight);

function openPreview(image: HTMLImageElement, title: string, step?: Step) {
    previewTitle.textContent = title;
    enlarged.src = image.src;
    enlarged.alt = image.alt;
    // 처음 열 때도 원본 비율로 높이를 확보한 뒤 안내 지점을 가운데에 놓습니다.
    enlarged.style.aspectRatio = `${image.naturalWidth} / ${image.naturalHeight}`;
    previewHighlight.hidden = !step;
    if (step) positionHighlight(previewHighlight, step, 0, 2400);
    preview.showModal();
    if (step) centerPreviewHighlight();
    else previewScroll.scrollTop = 0;
}

for (const screen of document.querySelectorAll<HTMLButtonElement>(".screen")) {
    screen.addEventListener("click", () => openPreview(screen.querySelector("img")!, screen.ariaLabel!));
}
preview.addEventListener("click", (event) => {
    if (event.target === preview) preview.close();
});

const download = document.querySelector<HTMLAnchorElement>("#download")!;
const version = `v${__APP_VERSION__}`;
document.querySelector("#version")!.textContent = __PUBLISHED__ ? version : `${version} 출시 예정`;
if (__PUBLISHED__) {
    download.href = `https://github.com/Tenboard/sekari/releases/download/${version}/sekari.apk`;
} else {
    download.setAttribute("aria-haspopup", "dialog");
    download.addEventListener("click", (event) => {
        event.preventDefault();
        document.querySelector<HTMLDialogElement>("#upcoming")!.showModal();
    });
}

const home = document.querySelector<HTMLElement>("#home")!;
const walkthrough = document.querySelector<HTMLElement>("#walkthrough")!;
const pageTitle = document.title;
const heading = walkthrough.querySelector("h1")!;
const steps = walkthrough.querySelector<HTMLElement>(".steps")!;
const instruction = walkthrough.querySelector("h2")!;
const description = walkthrough.querySelector("p")!;
const previous = walkthrough.querySelector<HTMLButtonElement>(".previous")!;
const next = walkthrough.querySelector<HTMLButtonElement>(".next")!;
const exampleButton = walkthrough.querySelector<HTMLButtonElement>(".example")!;
const example = exampleButton.querySelector("img")!;
const highlight = walkthrough.querySelector<HTMLElement>(".highlight")!;
const imageStatus = walkthrough.querySelector<HTMLElement>(".image-feedback [role=status]")!;
const retry = walkthrough.querySelector<HTMLButtonElement>(".retry")!;
let latestImageRequest = 0;

async function loadExample(src: string) {
    const request = ++latestImageRequest;
    exampleButton.disabled = true;
    imageStatus.textContent = "예시 화면을 불러오는 중이에요.";
    if (document.activeElement === retry) imageStatus.focus({ preventScroll: true });
    retry.hidden = true;

    example.src = src;
    const ready = await example.decode().then(() => true, () => false);
    // 단계를 바꾼 뒤에 끝난 이전 요청은 현재 사진이나 오류 안내를 바꾸지 않습니다.
    if (request !== latestImageRequest || walkthrough.hidden) return;

    const restoreFocus = document.activeElement === imageStatus;
    if (ready) {
        exampleButton.disabled = false;
    } else {
        imageStatus.textContent = "예시 화면을 불러오지 못했어요.";
        retry.hidden = false;
    }
    if (restoreFocus) (ready ? exampleButton : retry).focus({ preventScroll: true });
}

retry.addEventListener("click", () => loadExample(example.src));

function showGuide() {
    const guide = guides[location.hash];
    const leavingGuide = !walkthrough.hidden;
    preview.close();
    home.hidden = Boolean(guide);
    walkthrough.hidden = !guide;
    if (!guide) {
        document.title = pageTitle;
        if (leavingGuide) {
            const target = document.getElementById(location.hash.slice(1)) ?? home;
            target.scrollIntoView({ behavior: "instant" });
            target.querySelector<HTMLElement>("a, button")?.focus({ preventScroll: true });
        }
        return;
    }

    heading.textContent = document.querySelector(`.guides a[href="${location.hash}"]`)!.textContent;
    document.title = `${heading.textContent} · 세카리 사용 가이드`;
    const buttons = guide.map((step, index) => {
        const button = document.createElement("button");
        button.textContent = step.label;
        button.ariaLabel = `${index + 1}단계 ${step.label}`;
        button.onclick = () => showStep(index);
        return button;
    });

    function showStep(index: number) {
        const step = guide[index];
        buttons.forEach((button, i) => {
            button.ariaCurrent = i === index ? "step" : null;
        });
        instruction.textContent = step.heading;
        description.textContent = step.description;
        loadExample(step.image);
        example.alt = step.alt;
        // 전체 캡처는 확대용으로 남겨 두고, 설명 옆에는 해당 구간만 표시합니다.
        example.style.transform = `translateY(-${step.top / 2400 * 100}%)`;
        positionHighlight(highlight, step, step.top, 1000);
        exampleButton.onclick = () => openPreview(example, `${index + 1}단계 · ${step.label}`, step);
        if (index === 0 && document.activeElement === previous) buttons[0].focus();
        previous.hidden = index === 0;
        previous.onclick = index === 0 ? null : () => showStep(index - 1);
        const last = index === guide.length - 1;
        next.textContent = last ? "가이드 목록" : "다음 단계";
        next.onclick = () => {
            if (last) location.hash = "#guide";
            else showStep(index + 1);
        };
        window.scrollTo({ top: 0, behavior: "instant" });
    }

    steps.replaceChildren(...buttons);
    showStep(0);
    heading.focus({ preventScroll: true });
}

window.addEventListener("hashchange", showGuide);
showGuide();

const license = document.querySelector<HTMLDialogElement>("#license")!;
for (const [id, text] of Object.entries({ "font-license": fontLicense, "icon-license": iconLicense })) {
    const button = document.getElementById(id)!;
    button.addEventListener("click", () => {
        license.querySelector("h2")!.textContent = button.textContent;
        license.querySelector("pre")!.textContent = text;
        license.showModal();
    });
}
