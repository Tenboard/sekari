import { expect, test } from "@playwright/test";

test("출시 전에는 다운로드 대신 안내를 열고 닫을 수 있다", async ({ page }) => {
    await page.goto("./");
    const download = page.getByRole("link", { name: "Android 다운로드" });
    await expect(page.locator("#version")).toHaveText(/출시 예정$/);
    await expect(download).toHaveAttribute("href", "#updates");
    await download.click();

    const dialog = page.getByRole("dialog", { name: "첫 버전을 준비하고 있어요" });
    await expect(dialog).toBeVisible();
    await dialog.getByRole("button", { name: "확인" }).click();
    await expect(dialog).toBeHidden();
});

test("정식 배포 화면에서는 표시한 버전의 APK를 요청한다", async ({ page }) => {
    const url = "https://github.com/Tenboard/sekari/releases/download/v1.2.3/sekari.apk";
    await page.route("https://github.com/**", route => route.fulfill({ status: 204 }));
    await page.goto("/published/");
    const download = page.getByRole("link", { name: "Android 다운로드" });
    await expect(page.locator("#version")).toHaveText("v1.2.3");
    await expect(download).toHaveAttribute("href", url);
    await Promise.all([page.waitForResponse(url), download.click()]);
    await expect(page.getByRole("dialog")).toBeHidden();
});
