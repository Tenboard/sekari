const repository = "Tenboard/sekari";

interface GitHubRelease {
    tag_name: string;
    draft: boolean;
    prerelease: boolean;
    assets: {
        name: string;
        state: string;
        size: number;
        browser_download_url: string;
    }[];
}

export async function getPublishedApkUrl(version: string, tag: string | undefined): Promise<string | null> {
    if (!tag) return null;
    if (tag !== `v${version}`) {
        throw new Error("배포 태그와 앱 버전이 일치하지 않습니다.");
    }
    if (!/^v[0-9]+\.[0-9]+\.[0-9]+$/.test(tag)) {
        throw new Error(`${tag}는 홈페이지 다운로드에 사용할 수 있는 정식 버전 태그가 아닙니다.`);
    }

    // 방문자와 같은 조건으로 확인하기 위해 인증 없이 최신 정식 릴리스를 조회합니다.
    const response = await fetch(`https://api.github.com/repos/${repository}/releases/latest`, {
        headers: { Accept: "application/vnd.github+json" },
        signal: AbortSignal.timeout(10_000),
    });
    if (!response.ok) {
        throw new Error(`GitHub의 최신 정식 릴리스를 확인하지 못했습니다 (HTTP ${response.status}).`);
    }
    const release: GitHubRelease = await response.json();
    if (release?.tag_name !== tag || release.draft !== false || release.prerelease !== false) {
        throw new Error(`${tag}는 GitHub에 공개된 최신 정식 릴리스가 아닙니다.`);
    }

    const url = `https://github.com/${repository}/releases/download/${tag}/sekari.apk`;
    const apk = Array.isArray(release.assets)
        ? release.assets.find(asset => asset?.name === "sekari.apk")
        : undefined;
    if (
        apk?.state !== "uploaded" ||
        !Number.isSafeInteger(apk.size) ||
        apk.size <= 0 ||
        apk.browser_download_url !== url
    ) {
        throw new Error(`${tag}에 공개된 sekari.apk 파일을 확인하지 못했습니다.`);
    }
    return url;
}
