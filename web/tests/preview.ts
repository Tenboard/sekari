import { build, preview } from "vite";

// 실제 배포 태그와 무관하게 정식 APK 주소를 받은 화면도 별도 경로에서 검사합니다.
await build({
    build: { outDir: ".test-dist/published" },
    define: {
        __APP_VERSION__: JSON.stringify("1.2.3"),
        __APK_URL__: JSON.stringify("https://github.com/Tenboard/sekari/releases/download/v1.2.3/sekari.apk"),
    },
});

await preview({
    build: { outDir: ".test-dist" },
    preview: { host: "127.0.0.1", port: 4174, strictPort: true },
});
