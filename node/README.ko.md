# jaeseongs95-commons (TypeScript)

[English](README.md) | **한국어** · [저장소 루트](../README.ko.md)

`jaeseongs95-commons`의 독립 npm 루트입니다. 패키지는 `@jaeseongs95/commons-web` 하나이며, React 19와 Inertia 3 애플리케이션(Base UI, Tailwind CSS 4)에서 쓰는 화면 부품을 담습니다. 타입 선언이 있는 ESM이고, 가져다 쓰는 애플리케이션을 알지 못합니다. 라이선스는 Apache-2.0입니다.

## 사전 요구사항

- Node.js 24 이상
- `read:packages` 권한이 있는 GitHub 토큰: 패키지와 시험 결과를 보고하는 의존성은 GitHub Packages에서 받으며, GitHub Packages는 공개 패키지에도 로그인을 요구합니다

토큰은 저장소 안의 파일이 아니라 사용자 설정(`~/.npmrc`)에 둡니다.

```ini
//npm.pkg.github.com/:_authToken=<token>
```

## 패키지 사용

프로젝트의 `.npmrc`에서 범위를 GitHub Packages로 지정한 뒤 정확한 판을 설치합니다.

```ini
@jaeseongs95:registry=https://npm.pkg.github.com
```

```sh
npm install --save-exact @jaeseongs95/commons-web
```

React, Inertia, Base UI, Tailwind CSS를 비롯해 부품이 쓰는 라이브러리는 peer 의존성입니다. 애플리케이션이 설치하므로 한 문서에 두 벌이 실리지 않습니다.

| 진입점 | 담는 것 |
|---|---|
| `.` | 화면 부품이 아닌 기능: 문구, 입력 조합, 서식, 주소, 테마, 열, 행 수, 망, 기기, 페이지 상태, 페이지 보관, 패스키 |
| `./ui` | Inertia를 모르는 화면 부품 |
| `./inertia` | 페이지 보관, 이동, 요청, 폼, 확인창, 링크 |
| `./console` | 목록, 필터, 표, 검색, 화면 틀 |
| `./console/phone`, `./console/tablet`, `./console/desktop` | 기기 종류 하나의 화면 틀. 페이지가 자기 기기의 코드만 받습니다 |
| `./vite` | 빌드 플러그인 |
| `./testing` | 애플리케이션 시험용 도구 |
| `./styles/theme.css`, `./styles/base.css`, `./styles/console.css` | 색 토큰, 기본 규칙, 기기별 규칙 |
| `./messages/en.json`, `./messages/ko.json` | 부품이 쓰는 문구 |

`./testing`과 `./vite`가 쓰는 라이브러리는 선택 peer 의존성입니다. 그 진입점을 쓰는 애플리케이션이 설치합니다. `./vite`에는 `vite`, `./testing`에는 `vitest`, `@testing-library/react`, `@testing-library/user-event`가 필요합니다. 판 범위는 패키지의 `peerDependencies`에 있습니다.

### 애플리케이션의 시험

jsdom에는 화면 부품이 쓰는 브라우저 기능 일부가 없습니다. Vitest의 setup 파일에서 `prepareDom()`을 부르면 그 기능을 채우고 시험마다 뒷정리를 합니다.

```ts
// test/setup.ts
import { prepareDom } from "@jaeseongs95/commons-web/testing";

prepareDom();
```

```ts
// vitest.config.ts
export default defineConfig({ test: { environment: "jsdom", setupFiles: ["test/setup.ts"] } });
```

```css
@import "@jaeseongs95/commons-web/styles/theme.css";
@import "@jaeseongs95/commons-web/styles/base.css";
@import "@jaeseongs95/commons-web/styles/console.css";
```

`theme.css`는 Tailwind CSS를 가져오고 시스템 글꼴을 지정합니다. 자체 글꼴이 있는 애플리케이션은 그 뒤에서 `--font-sans`를 지정합니다.

## 빌드 플러그인

`./vite`는 애플리케이션의 값을 모두 인자로 받습니다.

```ts
import { messages, onDisk, PACKAGE_TEXTS, precompress, themeInit } from "@jaeseongs95/commons-web/vite";

export default defineConfig({
  plugins: [
    // virtual:messages/<언어>: 부품, 페이지, 서버의 Java 번들의 문구
    messages({ pageTexts: [PACKAGE_TEXTS, "src/messages"], bundles: ["../resources/messages/errors"], languages: { en: "", ko: "_ko" } }),
    // base 아래의 theme-init.js. storageKey는 테마 저장소의 키
    themeInit({ storageKey: "app.theme" }),
    // 빌드의 고른 파일 옆에 .br과 .gz
    precompress({ files: /^assets\/.+\.(?:js|css|svg)$/, smallestBytes: 1024 }),
  ],
  resolve: { alias: { "@": onDisk(fileURLToPath(new URL("./src", import.meta.url))) } },
});
```

페이지는 테마 스크립트를 스타일보다 먼저 별도 파일로 불러옵니다: `<script src="<base>theme-init.js"></script>`. 문구 키는 한 곳에만 두고, 모든 언어의 페이지 문구는 키가 같아야 하며, `.properties` 파일은 `java.util.Properties`와 같게 읽습니다.

## 빌드와 시험

`node/` 안에서 실행합니다.

```sh
npm install
npm run build      # dist/: 진입점과 그것이 가져오는 것
npm run typecheck  # 모든 소스와 시험
npm run lint       # 접근성, 브라우저 지원, 층의 방향
npm test           # 무작위 차례의 Vitest. COMMONS_TEST_SEED=<씨앗>이면 같은 차례를 다시 돕니다
npm run e2e        # 빌드·pack한 압축본을 애플리케이션(e2e/consumer)에 설치해 빌드합니다. 공개 npm 레지스트리가 필요합니다
```

lint는 층이 한 방향으로만 가져오게 합니다: `.` <- `ui` <- `inertia` <- `console`.
