import { readFileSync } from "node:fs";
import { defineConfig } from "vite";
import { getPublishedApkUrl } from "./release.ts";

const properties = readFileSync(new URL("../gradle.properties", import.meta.url), "utf8");
const version = /^sekari\.versionName=(.+)$/m.exec(properties)?.[1].trim();
if (!version) throw new Error("gradle.properties에서 세카리 버전을 찾을 수 없습니다.");

export default defineConfig(async ({ command }) => {
    const apkUrl = command === "build"
        ? await getPublishedApkUrl(version, process.env.SEKARI_RELEASE_TAG)
        : null;
    return {
        base: "./",
        define: {
            __APP_VERSION__: JSON.stringify(version),
            __APK_URL__: JSON.stringify(apkUrl),
        },
    };
});
