import { readFileSync } from "node:fs";
import { defineConfig } from "vite";
import { getPublishedApkUrl } from "./release.ts";

const properties = readFileSync(new URL("../gradle.properties", import.meta.url), "utf8");
const appVersion = /^sekari\.versionName=(.+)$/m.exec(properties)?.[1].trim();
if (!appVersion) throw new Error("gradle.properties에서 세카리 버전을 찾을 수 없습니다.");

export default defineConfig(async ({ command }) => {
    const tag = command === "build" ? process.env.SEKARI_RELEASE_TAG : undefined;
    // 홈페이지 단독 배포 시 main의 앱 버전은 아직 출시 전일 수 있습니다.
    const version = tag && process.env.SEKARI_WEBSITE_ONLY === "true" ? tag.slice(1) : appVersion;
    const apkUrl = await getPublishedApkUrl(version, tag);
    return {
        base: "./",
        define: {
            __APP_VERSION__: JSON.stringify(version),
            __APK_URL__: JSON.stringify(apkUrl),
        },
    };
});
