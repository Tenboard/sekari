import assert from "node:assert/strict";
import { test, type TestContext } from "node:test";
import { resolveConfig } from "vite";
import { getPublishedApkUrl } from "../release.ts";

const version = "12.3.45";
const tag = `v${version}`;
const url = `https://github.com/Tenboard/sekari/releases/download/${tag}/sekari.apk`;
const apk = { name: "sekari.apk", state: "uploaded", size: 1024, browser_download_url: url };
const release = { tag_name: tag, draft: false, prerelease: false, assets: [{ name: "update.json" }, apk] };

test("태그가 없으면 출시 안내를 사용하고 잘못된 태그는 GitHub 조회 전에 거부한다", async t => {
    const fetch = t.mock.method(globalThis, "fetch", () => assert.fail("외부 조회가 발생했습니다."));
    assert.equal(await getPublishedApkUrl(version, undefined), null);
    assert.equal(await getPublishedApkUrl(version, ""), null);
    await assert.rejects(getPublishedApkUrl(version, "v12.3.46"), /일치하지/);
    for (const invalid of ["1.0.0-beta.1", "1.0.0-rc.1", "1.0", "1x0x0", "1.0.0+build"]) {
        await assert.rejects(getPublishedApkUrl(invalid, `v${invalid}`), /정식 버전 태그/);
    }
    assert.equal(fetch.mock.callCount(), 0);
});

test("로그인 없이 확인한 최신 정식 릴리스의 APK 주소를 반환한다", async t => {
    const fetch = t.mock.method(globalThis, "fetch", async () => Response.json(release));
    assert.equal(await getPublishedApkUrl(version, tag), url);
    assert.equal(fetch.mock.callCount(), 1);
    const [endpoint, options] = fetch.mock.calls[0].arguments;
    assert.equal(endpoint, "https://api.github.com/repos/Tenboard/sekari/releases/latest");
    assert.equal(new Headers(options?.headers).has("authorization"), false);
});

for (const [reason, changes] of Object.entries({
    "초안": { draft: true },
    "사전 출시": { prerelease: true },
    "다른 최신 태그": { tag_name: "v12.3.46" },
    "공개 여부 누락": { draft: undefined },
})) {
    test(`정식 릴리스 거부 · ${reason}`, async t => {
        t.mock.method(globalThis, "fetch", async () => Response.json({ ...release, ...changes }));
        await assert.rejects(getPublishedApkUrl(version, tag), /최신 정식 릴리스/);
    });
}

for (const [reason, assets] of Object.entries({
    "첨부 파일 누락": undefined,
    "다른 파일 이름": [{ ...apk, name: "debug.apk" }],
    "업로드 미완료": [{ ...apk, state: "starter" }],
    "빈 파일": [{ ...apk, size: 0 }],
    "잘못된 크기": [{ ...apk, size: "1024" }],
    "다른 출처": [{ ...apk, browser_download_url: "https://example.com/sekari.apk" }],
    "다른 버전": [{ ...apk, browser_download_url: url.replace(tag, "v12.3.44") }],
})) {
    test(`APK 거부 · ${reason}`, async t => {
        t.mock.method(globalThis, "fetch", async () => Response.json({ ...release, assets }));
        await assert.rejects(getPublishedApkUrl(version, tag), /sekari\.apk/);
    });
}

test("릴리스 응답이 실패하면 다운로드 주소를 만들지 않는다", async t => {
    t.mock.method(globalThis, "fetch", async () => new Response(null, { status: 404 }));
    await assert.rejects(getPublishedApkUrl(version, tag), /HTTP 404/);
});

test("네트워크 오류는 빌드에 전달한다", async t => {
    t.mock.method(globalThis, "fetch", async () => { throw new Error("offline"); });
    await assert.rejects(getPublishedApkUrl(version, tag), /offline/);
});

function setBuildEnv(t: TestContext, name: string, value: string) {
    const previous = process.env[name];
    t.after(() => {
        if (previous === undefined) delete process.env[name];
        else process.env[name] = previous;
    });
    process.env[name] = value;
}

test("Vite는 개발 서버에서 배포 태그를 무시하고 빌드에서는 검증한다", async t => {
    setBuildEnv(t, "SEKARI_RELEASE_TAG", "invalid-tag");
    setBuildEnv(t, "SEKARI_WEBSITE_ONLY", "false");
    const fetch = t.mock.method(globalThis, "fetch", () => assert.fail("외부 조회가 발생했습니다."));

    const dev = await resolveConfig({ logLevel: "silent" }, "serve");
    assert.equal(dev.define?.__APK_URL__, "null");
    await assert.rejects(resolveConfig({ logLevel: "silent" }, "build"), /일치하지/);
    assert.equal(fetch.mock.callCount(), 0);
});

test("홈페이지 단독 배포는 개발 중인 앱 버전과 무관하게 최신 정식 APK의 버전과 주소를 함께 표시한다", async t => {
    setBuildEnv(t, "SEKARI_RELEASE_TAG", tag);
    setBuildEnv(t, "SEKARI_WEBSITE_ONLY", "true");
    const fetch = t.mock.method(globalThis, "fetch", async () => Response.json(release));

    const config = await resolveConfig({ logLevel: "silent" }, "build");
    assert.equal(config.define?.__APP_VERSION__, JSON.stringify(version));
    assert.equal(config.define?.__APK_URL__, JSON.stringify(url));

    fetch.mock.mockImplementation(async () => Response.json({ ...release, tag_name: "v12.3.46" }));
    await assert.rejects(resolveConfig({ logLevel: "silent" }, "build"), /최신 정식 릴리스/);

    process.env.SEKARI_WEBSITE_ONLY = "false";
    await assert.rejects(resolveConfig({ logLevel: "silent" }, "build"), /일치하지/);
});
