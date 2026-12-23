import { readFileSync } from "node:fs";
import { defineConfig } from "vite";

const properties = readFileSync(new URL("../gradle.properties", import.meta.url), "utf8");
const version = /^sekari\.versionName=(.+)$/m.exec(properties)?.[1].trim();
if (!version) throw new Error("gradle.properties에서 세카리 버전을 찾을 수 없습니다.");

// 정식 APK가 게시된 태그로 빌드할 때만 다운로드를 연결합니다.
const releaseTag = process.env.SEKARI_RELEASE_TAG;
if (releaseTag && releaseTag !== `v${version}`) {
    throw new Error("배포 태그와 앱 버전이 일치하지 않습니다.");
}

export default defineConfig({
    base: "./",
    define: {
        __APP_VERSION__: JSON.stringify(version),
        __PUBLISHED__: Boolean(releaseTag),
    },
});
