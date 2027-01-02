# 저장소 지침

이 저장소는 어떤 프로젝트든 가져다 쓸 수 있는 **범용 공통 프레임워크 모듈**을 모아 두는 공개 저장소다. 특정 제품을 위한 저장소가 아니다. 라이선스는 Apache-2.0이다. 코드는 저장소 주인(과 주인이 시킨 에이전트)만 쓰고 **외부 기여(Pull Request, 이슈에 붙인 패치)는 받지 않는다.** 결함 제보만 받으며, 고치는 코드는 직접 쓴다. 외부 PR은 내용을 보지 않고 닫는다(`CONTRIBUTING.md`/`CONTRIBUTING.ko.md`). 발행 절차는 `docs/RELEASING.md`(영문)와 `docs/RELEASING.ko.md`(한글)에 있다. 이 파일은 그 규칙의 정본이며, 문서와 어긋나면 이 파일을 먼저 고치고 문서를 맞춘다.

## 구조

이 저장소는 언어별로 **완전 독립된 최상위 폴더**를 둔 다언어 공통 프레임워크 저장소다. 각 언어 폴더는 자기 툴체인·빌드·시험·발행 설정을 직접 갖고, 저장소 루트에는 공통 지침·라이선스·문서·공용 시험 DB(`dev/test-db/`)만 둔다.

```text
.github/workflows/
  ci.yml                      # Java PR 검증(Ubuntu·Windows 빌드와 시험, 6종 DB 시험). 발행도 부른다
  ci-node.yml                 # node/ PR 검증(Ubuntu·Windows lint·타입 검사·시험·소비자 시험). 발행도 부른다
  ci-python.yml               # python/ PR 검증(Ubuntu·Windows, Python 3.11·3.14). 발행도 부른다
  publish-java.yml            # Java 발행 워크플로(태그 vX.Y.Z)
  publish-node.yml            # Node 발행 워크플로(태그 node-vX.Y.Z)
  publish-python.yml          # Python 발행 워크플로(태그 python-vX.Y.Z)
  build-then-publish.yml      # 재사용 워크플로: 읽기 전용 빌드 잡과 게시 잡의 분리
.github/actions/              # 소비자가 커밋 SHA로 부르는 composite action
shell/                        # action과 소비자가 쓰는 셸 스크립트
dev/test-db/                  # 모든 언어가 공유하는 6종 시험 DB Docker Compose
docs/                         # 공통 가이드·시험·발행·새 언어 추가 절차(영·한)
java/                         # Java 공통 프레임워크 독립 루트
  gradlew, gradlew.bat        # Gradle 9.9.4 래퍼
  settings.gradle.kts         # Java 모듈 목록(발행 모듈 17개, 모듈은 여기에만 추가)
  build.gradle.kts            # 통합 커버리지 보고서(testCodeCoverageReport)
  gradle.properties           # Java 전체 버전(SemVer)과 group
  gradle/libs.versions.toml   # Spring Boot BOM 밖의 버전만
  lombok.config               # Lombok 설정
  build-logic/                # 컨벤션 플러그인 io.github.jaeseongs95.commons.library
  commons-<영역>/             # 공통 모듈 하나(예: commons-database)
  commons-e2e/                # 발행하지 않는 E2E 시험: 발행 산출물만 받아 쓰는 빌드
  README.md / README.ko.md    # Java 루트 빠른 시작 안내
node/                         # npm 독립 루트: 패키지 @jaeseongs95/commons-web
  package.json                # 판(SemVer), 하위 경로(exports), 의존성
  src/                        # core(진입점 ".") <- ui <- inertia <- console, vite, testing
  styles/, messages/, assets/ # 색 토큰·규칙, 부품 문구, 첫 그리기 스크립트
  test/                       # Vitest 시험
  e2e/                        # pack한 압축본만 받아 쓰는 소비자 시험
python/                       # Python 독립 루트: 패키지 jaeseongs95-commons-repo(저장소 도구)
  pyproject.toml              # 판(SemVer), pytest 설정
  src/commons_repo/           # 커밋 검사, 릴리스 노트 링크, SonarQube 판정·배지, 무작위 차례 플러그인
  tests/                      # pytest 시험(shell/과 워크플로·action 포함)
```

- Java Maven 좌표: `io.github.jaeseongs95.commons:commons-<영역>:<버전>` (`java/`로 옮긴 뒤에도 좌표·패키지 이름 불변)
- Java 패키지: `io.github.jaeseongs95.commons.<영역>[.<하위>]`
- 모든 Java 모듈은 `java/build-logic`의 `io.github.jaeseongs95.commons.library` 플러그인 하나만 적용하고, 자기 의존성만 적는다. 컴파일 규칙·발행 설정을 모듈 스크립트에 따로 쓰지 않는다.
- `go/` 등 다른 언어를 더할 때는 `docs/ADDING_A_LANGUAGE.ko.md`를 따른다.

## 무엇을 넣는가 (편입 기준)

다음을 **모두** 만족하는 코드만 넣는다.

1. **쓰는 쪽을 모른다.** 어떤 제품·프로젝트의 도메인, 설정 키, 상태 저장소, 메시지 문구, 오류 코드 체계도 import하거나 이름에 담지 않는다. 쓰는 쪽에 기대야 하는 부분은 인터페이스나 콜백, 생성자 인자로 받아서 쓰는 쪽이 채운다.
2. **범용이다.** 특정 프로젝트의 사정이 아니라 같은 문제를 가진 어떤 프로젝트에도 그대로 맞는 일반 기능이다. 지금 쓰는 곳이 하나여도 범용이면 넣을 수 있고, 여러 곳이 쓰더라도 그 프로젝트들의 정책에 묶여 있으면 넣지 않는다.
3. **한 가지 영역**에 속한다. 영역이 다르면 모듈을 나눈다. 모듈 사이 의존은 한 방향이어야 하고 순환을 만들지 않는다.
4. **OS에 묶이지 않는다.** 같은 코드가 Windows·Linux·macOS에서 같은 흐름으로 돈다. OS 이름으로 분기하지 않고, JDK 표준 API와 기능 탐지를 먼저 쓴다.

넣지 않는 것: 특정 프로젝트의 사정에 맞춘 코드, 쓰는 쪽의 정책 값(제한 시간, 한도, 문구)을 박아 둔 코드, 시험 전용 메서드, 제품·프로젝트 이름이 들어간 타입이나 문자열.

## 코드 규칙

- JDK 25, Gradle 9.9.4(래퍼), Spring Boot 4.1.4 BOM. 버전은 BOM이 정하는 것을 쓰고, BOM 밖의 것만 `java/gradle/libs.versions.toml`에 이유와 함께 적는다.
- 경고 없이 컴파일한다(`-Xlint:all -Werror`). `@SuppressWarnings`, `NOSONAR`, 검사 끄기로 경고를 숨기지 않는다. 경고의 원인을 고친다.
- 널 여부는 JSpecify(`@NullMarked` 패키지, `@Nullable`)로 적는다. SQL 문장을 받는 인자는 `@Untainted`로 표시한다.
- Lombok은 컴파일 때만 쓴다(`java/lombok.config`, 접근자는 record식 이름). 공개 API의 모양을 Lombok에 숨기지 않는다.
- 공개 API에는 Javadoc을 단다. 무엇을 약속하는지, 무엇을 받지 않는지(널, 범위), 어떤 예외를 던지는지 적는다.
- 모든 소스 파일 머리에 두 줄 머리말 `// SPDX-License-Identifier: Apache-2.0`, `// Copyright (C) 2026 Jaeseong Song`을 둔다(해가 바뀌면 그 해).
- 예외는 이 저장소의 예외 타입(모듈마다 `…Exception`)이나 JDK·Spring 표준 예외로 던진다. 쓰는 쪽의 오류 체계로 바꾸는 일은 쓰는 쪽이 한다.
- 데이터베이스 SQL은 ANSI SQL과 각 DBMS 방언 클래스로만 만든다. DB 전용 문법과 인덱스 힌트를 공통 코드에 쓰지 않는다. Oracle 문법은 12.2에 맞춘다.
- 공식 지원 최소 버전과 시험 서버는 아래와 같다. 이 표는 `README.md`/`README.ko.md`, `docs/TESTING.md`/`docs/TESTING.ko.md`와 항상 일치시킨다.

| DBMS | 최소 지원 버전 | 시험 서버 (`dev/test-db/compose.yaml`) |
|---|---|---|
| PostgreSQL | 15+ | PostgreSQL 18 |
| Oracle | 12.2+ (Oracle 12.2 문법 계약; 23ai Free 및 12.2 문법 격리 시험으로 검증) | Oracle Database 23ai Free |
| MySQL | 8.0+ | MySQL 8.4 LTS |
| MariaDB | 10.11 LTS+ | MariaDB 11.8 LTS |
| SQL Server | 2019+ (UTF-8 콜레이션 권장; 비-UTF-8 컬럼에서도 `CommonSql`·`DdlSyntax` 문자 연산은 UTF-8 코드 포인트 단위로 정규화) | SQL Server 2022 |
| IBM Db2 (LUW) | 11.5+ | Db2 12.1 Community |
| H2 | 2.2+ | H2 2.x (Spring Boot BOM) |

- `SqlTarget` 확장성 및 닫힌 ANSI SQL 범위:
  - `SqlTarget`(`dialect()`, `columnTypes()`, `ddl()`, `overrideKey()`)으로 향후 데이터베이스 대상을 컴파일러·이미터 핵심 코드 수정 없이 쿼리 컴파일러(`CommonSql`), 인덱스 DDL(`DdlSyntax`), `SchemaMetadata(Connection, String, DdlSyntax)`/`forCurrentSchema(Connection, DdlSyntax)`, `HistoryMigrator`(`MigrationOptions.withTarget` 및 `ConfiguredColumnTypes`), 적합성 시험에 연결할 수 있다(내장 연결 자동 판별은 기존 `DatabaseProduct`를 계속 사용한다).
  - 닫힌 ANSI SQL 컴파일러(`CommonSql.compile`/`ConnectedDialect.compile` → `CompiledQuery`)는 벤더 전용 함수·힌트·문법을 제외한다. 비-ANSI 변환은 애플리케이션 계층(Java)에서 수행한다.
  - `DdlSyntax`의 교차 DBMS 인덱스 DDL(`IndexDefinition`, `IndexColumn`, `SortDirection`, `IndexRef`, `createIndex`, `dropIndex(IndexRef)`)에서 `UNIQUE` 인덱스는 `NOT NULL` 열에만 약속한다.
  - 문자 단위 계약: `OCTET_LENGTH`는 비-LOB 문자 식(`CLOB`/`clobType` 제외 — `Utf8Size` 사용)에서 7개 엔진 모두 동일한 UTF-8 바이트 길이를 보장한다(SQL Server 비-UTF-8 콜레이션 포함). `SUBSTRING`/`POSITION`은 BMP 문자에서 7개 엔진 모두, 보충 문자(supplementary character)에서 서버 엔진 6종이 모두(`varcharType`, `nvarcharType`, 리터럴, `:named` 파라미터) 유니코드 코드 포인트 단위로 일치한다(H2만 UTF-16 `char` 단위이므로 H2도 대상으로 하는 보충 문자 자르기·위치 탐색은 Java에서 처리한다).

## 코드 규칙(`node/`)

- Node.js 24 이상, React 19, Inertia 3. ESM과 `.d.ts`로 컴파일해 낸다. 상대 import는 `.js` 확장자로 쓴다.
- 쓰는 라이브러리는 peerDependencies다. 개발 의존성은 정확한 판으로 고정한다.
- 층은 `.` <- `ui` <- `inertia` <- `console` 한 방향이다. `node/.oxlintrc.json`이 거꾸로 가는 import와 빌드 목표 브라우저에 없는 API를 거절한다.
- 쓰는 쪽의 값(저장 키, 머리말, 경로, 상한)은 필수 인자다. 머리말 두 줄과 공개 API 설명(TSDoc)은 Java와 같다.
- 확인은 `node/`에서 `npm run lint`, `npm run typecheck`, `npm test`, `npm run e2e`다(`docs/TESTING.ko.md`).

## API 호환과 버전(SemVer)

- 버전은 [SemVer(Semantic Versioning 2.0.0)](https://semver.org/)를 따르며 **각 언어 루트가 자기 버전 하나**를 쓴다(Java는 `java/gradle.properties`, Node는 `node/package.json`; 모듈마다 따로 매기지 않는다).
- 1.0.0 전(0.y.z)에도 공개 API를 깨는 변경은 y를 올리고, 변경 기록에 옮기는 방법을 적는다.
- 공개 API는 이 저장소를 쓰는 모든 프로젝트가 같은 것을 쓴다. 특정 프로젝트를 위한 갈래 API, 프로젝트 이름이 붙은 분기나 설정을 만들지 않는다.
- 공개 API를 바꾸거나 지우기 전에 주인이 아는 사용처(주인의 프로젝트들)를 확인하고, 변경 설명(PR 본문)과 `CHANGELOG.md`에 깨지는 점과 옮기는 방법을 적는다. 모르는 사용자는 버전 숫자만 보고 올릴지 판단하므로, 깨지는 변경에는 반드시 MAJOR(0.y.z 동안은 y)를 올린다.
- 1.0.0 이후 지울 API는 먼저 `@Deprecated(since = "<버전>", forRemoval = true)`와 대체 방법을 단 버전을 한 번 낸 뒤 다음 MAJOR 버전에서 지운다. 0.y.z 동안의 깨지는 정리(제거·이름 변경)는 유예 없이 `y`를 올리고 `CHANGELOG.md`/`CHANGELOG.ko.md`에 1:1 이행 안내를 남긴다.

## 변경 절차

외부 사람의 코드는 어떤 경로로도 들여오지 않는다. 외부 PR·이슈의 코드를 복사하거나 참고해 옮겨 쓰지 않는다. 결함 제보를 받으면 재현과 원인 확인부터 직접 한다.

1. 변경할 일을 이슈로 연다(무엇을, 왜, 공개 API 영향).
2. 아래 GitFlow대로 가지를 따서 고친다. 커밋 메시지는 Conventional Commits 1.0.0(`feat(database): …`)을 따른다. 한 커밋에는 한 가지 변경만 담고, 커밋은 서명한다(저장소 규칙이 서명 없는 커밋을 거부한다).
3. 시험을 함께 쓴다. 고친 동작을 실패로 보여 주는 시험을 먼저 쓰고 고친다. 기대값은 요구에서 정하며, 통과시키려고 기대값을 바꾸지 않는다. 시험을 빼거나 줄이거나 skip하지 않는다. 시험은 무작위 차례로 돌며, 출력된 씨앗을 `-Pcommons.test.seed=N`으로 주면 같은 차례를 다시 돌린다. DB 시험은 시험마다 `DatabaseLease` 하나를 받는다.
4. `java/` 안에서 `./gradlew build`가 통과해야 한다. 시험 실행 시 시험 전용 `org.veridger:ledger-test-adapter` 의존성을 해석하므로 GitHub Packages `read:packages` 자격증명(`githubUser`/`githubToken` 또는 `GitHubPackagesUsername`/`GitHubPackagesPassword`, 혹은 `GITHUB_ACTOR`/`GITHUB_TOKEN`), `-PveridgerLocalRepository=<dir>`, 또는 `--init-script`가 필요하다(`docs/TESTING.ko.md`). DB에 닿는 시험은 각 DBMS의 시험 DB에서 돌린다(`cd java && ./gradlew databaseTest`, 띄우는 방법과 DBMS별 명령은 `docs/TESTING.ko.md`). `node/`를 고치면 `node/`에서 `npm run lint`, `npm run typecheck`, `npm test`, `npm run e2e`가 통과해야 한다.
5. PR 본문에 Why / What / Trade-offs / Verification과 공개 API 영향을 적고, 주인이 검토한 뒤 merge 커밋으로 합친다.

## 가지 전략: GitFlow

이 저장소는 [GitFlow](https://nvie.com/posts/a-successful-git-branching-model/)를 따른다. 저장소의 GitHub 규칙(ruleset)이 가지 이름과 보호를 강제한다.

| 가지 | 무엇 | 어디서 따고 | 어디로 합치나 |
|---|---|---|---|
| `main` | 발행된 버전만. 커밋마다 태그 `vX.Y.Z` | — | — (PR로만 받는다) |
| `develop` | 다음 버전을 모으는 통합 가지 | `main`(처음 한 번) | — |
| `feature/<이름>` | 기능·리팩터링·문서 | `develop` | `develop` |
| `fix/<이름>` | 아직 발행 안 된 결함 수정 | `develop` | `develop` |
| `release/X.Y.Z` | 발행 준비(버전 확정, CHANGELOG, 마지막 수정) | `develop` | `main`과 `develop` |
| `hotfix/X.Y.Z` | 발행된 버전의 급한 결함 수정 | `main` | `main`과 `develop` |

- 이 이름 밖의 가지는 만들 수 없다. `main`·`develop`는 지울 수 없고 강제 푸시할 수 없다.
- `main`에는 `release/*`·`hotfix/*`의 PR만 합친다. `feature/*`·`fix/*`를 `main`에 바로 합치지 않는다.
- 발행: `release/X.Y.Z`에서 `java/gradle.properties`의 `version`을 `X.Y.Z`로, `CHANGELOG.md`와 `CHANGELOG.ko.md`의 `Unreleased`를 그 버전으로 바꾼다 → `main`에 PR로 합친다 → `main`의 merge 커밋에 태그 `vX.Y.Z`를 달고 GitHub Release를 발행한다(워크플로가 GitHub Packages에 올린다) → 같은 가지를 `develop`에 합치고 `develop`의 `java/gradle.properties` `version`을 다음 `-SNAPSHOT`으로 올린다. Node는 `node/package.json`의 `version`과 태그 `node-vX.Y.Z`를, 그 밖의 언어는 `<lang>-vX.Y.Z` 태그와 `.github/workflows/publish-<lang>.yml`을 사용한다.
- hotfix도 같은 방식으로 PATCH 버전을 올려 낸다.

## 의존성과 보안

- 새 의존성은 꼭 필요할 때만 더한다. 더하기 전에 라이선스가 Apache-2.0과 함께 배포할 수 있는지(Apache-2.0, MIT, BSD 등), 알려진 취약점(CVE)과 악성 패키지 여부를 확인한다.
- 취약점이 있는 버전은 고친 버전으로 바꾸고, 바꾼 이유를 `because(...)`나 주석에 CVE 번호로 남긴다.
- 의존성은 공식 저장소(`mavenCentral()` 및 테스트 전용 공개 GitHub Packages 저장소)에서 직접 받는다. 사내 미러·프록시 저장소 정책은 두지 않는다.

## 공개 텍스트 위생 (공개 저장소)

커밋 메시지, 가지 이름, 이슈·PR 본문, README·docs, 코드 주석에 다음을 쓰지 않는다.

- 비밀(토큰, 비밀번호, 키), 사내·비공개 서버 주소, 개발 PC의 로컬 경로
- 쓰는 프로젝트들의 내부 장부 ID(작업·이슈·ADR 번호), 내부 감사 ID
- 아직 고치지 않은 취약점의 공격 경로나 우회 방법

## 발행

모듈은 **GitHub Packages**(이 저장소의 Maven 레지스트리 `https://maven.pkg.github.com/jaeseongs95/jaeseongs95-commons`)로 제공한다. 다른 곳(Maven Central, 사내 저장소, 프록시 미러)에 따로 올리거나 프록시하지 않으며, 쓰는 쪽은 GitHub Packages에서 직접 받는다.

- Java 발행은 GitHub Release(`vX.Y.Z`)를 발행하면 워크플로 `.github/workflows/publish-java.yml`이 네 잡으로 나누어 처리한다: `check` 잡(`contents: read`)에서 태그 `vX.Y.Z` 형식, 태그가 `main`의 커밋인지, `java/gradle.properties`의 `version`과 태그가 같은지 확인 → `test` 잡이 `ci.yml`을 불러 태그 커밋을 검증 → `stage` 잡(`contents: read`, `packages: read`)에서 산출물과 SHA-256 매니페스트만 만들어 업로드 → `publish` 잡(`packages: write`)에서 체크섬과 허용 좌표를 검증한 뒤 올린다. prerelease는 발행하지 않는다. 자격은 `publish` 잡의 `GITHUB_TOKEN`(`packages: write`)이다.
- 올리다가 멈추면 실패한 작업만 다시 실행한다(30일 안). 같은 내용으로 이미 올라간 파일은 건너뛰고, 내용이 다르면 멈춘다. POM·module은 마지막에 올린다.
- Node 발행은 GitHub Release(`node-vX.Y.Z`)를 발행하면 워크플로 `.github/workflows/publish-node.yml`이 처리한다: 태그 형식·`main`의 커밋·`node/package.json`의 판 확인 → `ci-node.yml`로 검증 → 압축본과 SHA-256을 만드는 잡(`contents: read`, `packages: read`) → 확인한 압축본만 올리는 잡(`packages: write`). 멈추면 실패한 작업만 다시 실행한다.
- 손으로 발행하지 않는다. 꼭 필요하면 `write:packages` 토큰을 자기 컴퓨터의 Gradle 사용자 홈 `gradle.properties`에 `GitHubPackagesUsername`·`GitHubPackagesPassword`로 두고 `java/`에서 `./gradlew publish`한다. 토큰은 저장소에 넣지 않는다.
- 한 번 올린 버전은 다시 올리지 않는다(GitHub Packages는 같은 버전을 덮어쓰지 않는다. 끊긴 발행을 이어 올리는 것은 빠진 파일만이다). 고칠 것이 있으면 다음 버전을 낸다.
- 쓰는 쪽은 공개 패키지라도 로그인이 필요하다(GitHub Packages의 제약). `read:packages` 권한 토큰을 쓰고, GitHub Actions에서는 `GITHUB_TOKEN`을 쓴다. 받는 설정은 README에 있다.
- 절차 전체는 `docs/RELEASING.ko.md`를 따른다. 워크플로는 액션을 40자리 커밋 SHA로 고정하고 권한을 최소로 둔다(`permissions: {}` 기본, 작업에만 `contents: read`, `packages: read`, `packages: write`).

## 에이전트에게

- 이 파일을 먼저 읽는다. 사용자(저장소 주인)의 지시가 이 파일보다 앞선다.
- 원인을 모르는 실패를 재시도·대기 연장·skip으로 덮지 않는다. 코드를 읽어 원인을 파일:줄로 확정한 뒤 고친다.
- `main` 직접 푸시, 태그, 발행은 저장소 주인이 시킨 경우에만 한다.
