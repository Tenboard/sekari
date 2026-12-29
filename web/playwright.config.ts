import { defineConfig } from "@playwright/test";

const baseURL = "http://127.0.0.1:4174/sekari/";

export default defineConfig({
    testDir: "tests",
    testMatch: "**/*.spec.ts",
    forbidOnly: !!process.env.CI,
    reporter: "list",
    use: { baseURL, locale: "ko-KR", reducedMotion: "reduce" },
    projects: [
        { name: "PC", use: { viewport: { width: 1366, height: 960 } } },
        { name: "모바일", use: { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true } },
    ],
    webServer: {
        command: "npm run build -- --outDir .test-dist/sekari && node tests/preview.ts",
        env: { SEKARI_RELEASE_TAG: "" },
        url: baseURL,
    },
});
