import { expect, test, type Page, type Route } from "@playwright/test";

for (const [title, count] of [
    ["공유로 작품 등록하기", 5],
    ["직접 작품 등록하기", 5],
    ["보유 범위 관리하기", 4],
    ["길게 눌러 다음 화 추가", 3],
    ["작품 합치기", 5],
] as const) {
    test(`${title}의 모든 단계에서 사진과 강조 영역을 확인하고 목록으로 돌아온다`, async ({ page }) => {
        await page.goto("./");
        const link = page.getByRole("link", { name: title });
        await link.click();
        await expect(page.getByRole("heading", { name: title })).toBeVisible();
        const steps = page.getByRole("group", { name: "단계 선택" }).getByRole("button");
        await expect(steps).toHaveCount(count);

        for (let i = 0; i < count; i++) {
            await expect(steps.nth(i)).toHaveAttribute("aria-current", "step");
            await expect(page.locator(".highlight")).toBeVisible();
            await page.locator(".example img").evaluate((img: HTMLImageElement) => img.decode());
            await expect(page.locator(".previous")).toBeVisible({ visible: i > 0 });
            const last = i === count - 1;
            await page.getByRole("button", { name: last ? "가이드 목록" : "다음 단계" }).click();
        }
        await expect(page).toHaveURL(/#guide$/);
        await expect(link).toBeVisible();
    });
}

test("가이드로 바로 들어가 새로고침해도 단계 선택과 이전 단계 이동이 동작한다", async ({ page }) => {
    await page.goto("#guide/quick-add");
    await page.reload();
    await page.getByRole("button", { name: "3단계 결과" }).click();
    await expect(page.locator(".instruction h2")).toContainText("43화만");
    await page.getByRole("button", { name: "이전 단계" }).click();
    await expect(page.locator(".instruction h2")).toContainText("회차를 확인");
});

// 실제 네트워크 속도에 따라 결과가 달라지지 않도록 다음 단계의 사진 요청을 보류합니다.
async function nextWithPendingImage(page: Page, pattern: string) {
    let intercept!: (route: Route) => void;
    const request = new Promise<Route>(resolve => { intercept = resolve; });
    await page.route(pattern, intercept, { times: 1 });
    await page.getByRole("button", { name: "다음 단계" }).click();
    return request;
}

test("사진이 늦으면 이전 강조를 숨기고 실패하면 같은 단계에서 다시 불러온다", async ({ page }) => {
    await page.goto("#guide/quick-add");
    await expect(page.locator(".highlight")).toBeVisible();
    const request = await nextWithPendingImage(page, "**/quick-confirm-*.webp");
    await expect(page.getByRole("status")).toContainText("불러오는 중");
    await expect(page.locator(".highlight")).toBeHidden();
    await expect(page.locator(".example")).toBeDisabled();
    await request.abort();
    await expect(page.getByRole("status")).toContainText("불러오지 못했어요");
    await page.getByRole("button", { name: "다시 불러오기" }).click();
    await expect(page.locator(".example")).toBeEnabled();
    await expect(page.locator(".example img")).toHaveAttribute("src", /quick-confirm-/);
    await expect(page.locator(".highlight")).toBeVisible();
    await expect(page.getByRole("status")).toBeHidden();
});

test("다음 단계로 넘어가면 이전 사진의 실패가 현재 안내를 덮지 않는다", async ({ page }) => {
    await page.goto("#guide/quick-add");
    await expect(page.locator(".highlight")).toBeVisible();
    // src가 바뀌면 브라우저가 이전 요청을 취소할 수 있어 두 번째 사진의 처리 완료 시점을 직접 제어합니다.
    const failSecond = await page.locator(".example img").evaluateHandle((image: HTMLImageElement) => {
        const decode = image.decode;
        let fail!: () => void;
        const pending = new Promise<void>((_, reject) => { fail = reject; });
        image.decode = () => {
            image.decode = decode;
            return pending;
        };
        return fail;
    });
    await page.getByRole("button", { name: "다음 단계" }).click();
    const third = await nextWithPendingImage(page, "**/quick-result-*.webp");
    await failSecond.evaluate(fail => fail());
    await expect(page.getByRole("status")).toContainText("불러오는 중");
    await expect(page.getByRole("button", { name: "다시 불러오기" })).toBeHidden();
    await third.continue();
    await expect(page.locator(".example")).toBeEnabled();
    await expect(page.locator(".instruction h2")).toContainText("43화만");
    await expect(page.locator(".example img")).toHaveAttribute("src", /quick-result-/);
    await expect(page.locator(".highlight")).toBeVisible();
    await expect(page.getByRole("status")).toBeHidden();
});

test("확대하면 사진이 더 커지고 세로로 스크롤해도 닫기 버튼이 보인다", async ({ page }) => {
    await page.goto("#guide/merge");
    await page.getByRole("button", { name: "4단계 미리보기" }).click();
    const example = page.getByRole("button", { name: /화면 크게 보기/ });
    await expect(example).toBeVisible();
    const width = await example.evaluate(element => element.clientWidth);
    await example.click();

    const preview = page.getByRole("dialog", { name: "4단계 · 미리보기" });
    const image = preview.locator("img");
    await image.evaluate((img: HTMLImageElement) => img.decode());
    expect(await image.evaluate(element => element.clientWidth)).toBeGreaterThan(width);
    await expect(preview.locator(".preview-highlight")).toBeInViewport({ ratio: 0.95 });
    const scroll = preview.locator(".preview-scroll");
    expect(await scroll.evaluate(element => element.scrollTop)).toBeGreaterThan(0);
    await scroll.press("Home");
    await expect(scroll).toHaveJSProperty("scrollTop", 0);
    const close = preview.getByRole("button", { name: "닫기" });
    await expect(close).toBeInViewport();
    await close.click();
    await expect(preview).toBeHidden();
    await expect(page.getByRole("button", { name: "4단계 미리보기" })).toHaveAttribute("aria-current", "step");
});
