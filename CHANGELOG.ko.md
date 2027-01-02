# 변경 이력

이 저장소의 주요 변경을 기록합니다. 형식은 [Keep a Changelog 1.1.0](https://keepachangelog.com/ko/1.1.0/)을, 버전은 [Semantic Versioning 2.0.0](https://semver.org/lang/ko/)을 따릅니다.

[English](CHANGELOG.md) | **한국어**

## [Unreleased]

이번 릴리스는 공개 API를 바꿉니다. 0.5.2에서 올리기 전에 **바뀜**과 **지움**을 읽으세요.

### 추가

- Java 모듈 15개. 발행하는 모듈은 26개입니다.
  - `commons-secure-files`: 소유자 전용 파일과 폴더, 고정한 폴더, 접근 목록, 비공개 임시 폴더, `OwnFiles`, `FileLanding`, `PrivateRecordFolder`, `AclSnapshot`, `AclAccess.keepOutInherited`.
  - `commons-http`: 교환 하나의 기한과 무응답 제한, 상한이 있는 내려받기, 주소를 고정한 GET, 공개 주소 확인, `CallerNetwork`, `GitHubLatestRelease`(이 타입에만 Jackson이 필요). `PinnedHttpGet`에는 직접 선언한 `httpclient5`가 필요합니다.
  - `commons-spring-database`: 데이터베이스가 필요한 Spring·Spring Data 부분(전에는 `commons-spring`에 있었음), `AggregateUpdates`(`update`, 그리고 판 번호가 없어도 고칠 행이 없으면 실패하는 `updateExisting`), `ValueConverters`, `ValidatingBeforeConvert`, `UsedKeys`(`consume`, 기록하지 않고 묻는 `isUsed`)를 비롯해 애플리케이션이 이름을 주는 표에 대한 조건 문장(`store`), 멱등 호출과 배경 호출(`work`).
  - `commons-test-database`: 시험마다 자기 데이터베이스를 주는 데이터베이스 시험 지원, H2 임대, `HeldTransaction`, `HeldWork`, `DefaultTestDatabaseProfile`, `@EnabledOnDatabase`, `@DisabledOnDatabase`. `TestDatabases.copyOfKept`는 남겨 두었거나 복원한 데이터베이스의 복사본을 빌려주고, `LockWaits.startBehind`는 부른 쪽 트랜잭션 뒤에서 일을 시작하며, `TestDatabaseSettings.password()`와 `applicationPassword()`는 설정의 암호를 읽습니다.
  - `commons-test-browser`: 시험에서 쓰는 헤드리스 Chrome, Chromium, Edge, Firefox와 모든 화면과 창에 대한 쪽 검사(`audit`). `DevToolsBrowser`의 페이지에는 가상 패스키 인증기를 붙이고 뗄 수 있으며(`addVirtualAuthenticator`, `removeVirtualAuthenticator`) 자기 컨텍스트의 쿠키만 지울 수 있고(`clearCookies`), `Screen`은 일부러 내는 오류를 선언할 수 있고(`expecting`), `WalkRules.withoutNavigationScreen`은 모든 화면에서 내비게이션을 누릅니다.
  - `commons-test-rules`: ArchUnit 규칙과 소스 규칙. 스크립트, 문서, 워크플로, SQL 파일, Gradle wrapper도 봅니다. 검사할 것이 없는 규칙은 실패합니다. `DocumentRules.brokenLinks`는 폴더 링크에 붙은 앵커도 알리고, `ScriptSource.silentCatchesOfMarkup`은 실패를 숨기는 처리기와 함께 읽은 처리기 수를 답하며, `PrincipleRules`의 소스 규칙은 지적의 키를 파일 이름이 아니라 뿌리 아래의 파일 경로로 냅니다. `SqlRules.writesTo`와 `changesTo`는 소스나 파일을 읽어 `Write(verb, table)`로 답하며, `DELETE`의 표 목록, 뒤에 붙인 conflict 절, 이어 붙인 문자열, `SqlMerge.into`로 만든 모든 빌더, 이름을 준 upsert와 insert 메서드(`SqlRules.WriteCalls`)도 찾습니다. `SqlRules.appendOnlyTables`는 권한 부여문을 읽습니다. `MessageArguments.check`는 여러 코드 enum을 받아 센 곳의 수와 인수가 모자란 곳을 함께 답합니다. `ImageRules`는 같은 줄에 값이 없는 `image:`를 알립니다. `CodingScan`은 넓은 타입을 잡아도 되는 파일을 뿌리 아래의 경로로 지정합니다. `brokenLinks`는 Markdown이 아닌 파일에 붙은 앵커를 그 파일에 있는 줄을 가리킬 때만 받습니다. `ScriptRules.differingLines`는 두 스크립트가 이름 없이 갖는 줄들을 견주고, `PrincipleRules.textInSources`는 경로별 허용 목록으로 어떤 글을 거절하며, `ScriptSource.withoutMarkupComments`는 마크업에서 주석을 지우고, `SourceRules.operatingSystemDetection`은 셸, PowerShell, Groovy 빌드 스크립트도 읽고 셸이나 Gradle에 플랫폼을 묻는 곳을 찾습니다.
  - `commons-test-spring`: 서블릿과 Spring 애플리케이션의 시험 도구(MockMvc 브라우저, Inertia 쪽, 패스키 절차, 쿠키 세션 등). 쓰는 도구에 필요한 Spring 모듈은 직접 선언합니다.
  - `commons-test-report`: 시험 결과와 병합, JUnit XML, JaCoCo·Cobertura·lcov 커버리지, 크기를 제한한 gzip.
  - `commons-segment-store`: 암호화 파일의 덧붙이기 저장소 `SegmentStore`.
  - `commons-oauth`: PKCE 로그인, 비공개 토큰 캐시, 확인한 공개 주소에서 받는 원격 키, RS256·ES256·EdDSA 토큰 검증.
  - `commons-mcp`: Streamable HTTP 서버 전송, 도구 스키마, 인자 바인딩, 등록, 클라이언트에 필요한 부분. Spring Web MVC와 servlet API는 서버에만 필요합니다.
  - `commons-cli`: 명령줄 프로그램의 틀.
  - `commons-resident`: 사용자 한 명을 위해 계속 도는 프로그램: 단일 실행, 로컬 연결, 설치한 사본, 로그인 때 시작, MCP stdio 다리.
  - `commons-java-source`: Java 소스를 읽고 컴파일 없이 시험을 찾습니다.
  - `commons-install`: 관리 파일, 스냅숏, 설정 문서, systemd unit, WinSW 설정, Windows 예약 작업, AOT 캐시, 상태 확인.
  - `commons-secure-files`, `commons-segment-store`, `commons-oauth`, `commons-resident`, `commons-install`을 쓰는 프로그램은 `--enable-native-access=ALL-UNNAMED`로 실행합니다.
- `commons-base`: `CanonicalText`, `VisibleText`, `VisibleLines`, `NaturalOrder`, `WebAddress`, `LocalAddress`, `RedirectUris`, `XmlReaders`, `TimeBudget`, `DurationText`, `TextEdits`, `RepositorySlug`, `LineInput`, `Utf8Lines`, `SecretInput`, `SideBySide`, `NameValues`, `KeyValueLine`, `Patch`, `Token`, `FilterValues`, `WholeNumbers`, `CursorCodec`, `Page`, `PhraseCatalog`, `Deprecation`, `Keysets`, `FramedText`, `Fingerprints`, `Reorder`, `Batches`, `CalendarRange`, `RevisionedSnapshot`, `UniqueCodes`, `RandomText`, 검증 제약과 `PropertyPaths`, `Digests.stream`·`copy`·`textBytes`, `FrozenValues.shallowList`·`shallowMap`.
- `commons-json`: `CanonicalJson.of(JsonNode, CanonicalText.Options)`, `StrictJson.Strictness`, `FieldSelection`, `NullMeansAbsent`.
- `commons-files`: `AccessPolicy`, `PathProtection`, `Exposure`, `FileKind`, `PathGuards`, `FolderRemoval`, `FileModes`, `PosixAccess`, 시간 제한이 있는 `FileLocks.lock`, `AtomicFiles.write`, `Retry.whileDenied`, 쓰는 중인 파일의 복사, 보호를 지키는 복사, 폴더 이동, `ChecksumManifest`, `ReportSources`, `JarManifests`, `PathForms`, `PlainFile`, `Reconciler`.
- `commons-crypto`: `Ed25519`, `Ed25519Jws`, `SshSignatureVerifier`, `KeyFiles`, `LocalPrivateStorage.writeSecret`과 `repair`.
- `commons-process`: `ToolRunner`, `ShellWords`, `WindowsPrograms`, `WindowsCommandLine`, `ProcStat`, `ProcessAccount`, `Environment.removingPrefixes`, `ProcessIdentity.of`와 `running`, `ProgramLocator.onPath`·`allOnPath`·`currentJava`.
- `commons-database`: H2 메모리 데이터베이스, `InLists`, `TableLocks`, `IdentifierCollation`, keyset 쪽 나누기(`KeysetOrder`, `created_at DESC, id ASC`처럼 id의 방향을 시각과 따로 줄 수 있음), `LIKE` 패턴과 낱말 검색(`KeywordSearch.condition`, 값 없이 조건의 글만 주는 `sql`), `ReadProbes`, `ConnectionSettings`(스키마 설정은 MySQL, MariaDB, SQL Server에서 거절), `UrlCheck`, SHA-256으로 고정하는 드라이버, `SqlMerge.increment`와 `insertAllIfAbsent`, `AllowList`, `ConstantParameters`, `SqlClauses`, `BatchCounts`, `SqlDialect.anyRowsLimit`와 `statisticsRefresh`.
- `commons-migration`: `HistoryMigrator.prepare`, `readHistory`, `verify`, 받아들인 다이제스트, 타입이 있는 이력, 시도마다 실행하는 `AttemptBody`, `UpgradeFloor`, `ScriptCatalog`, `GrantScript`.
- `commons-spring`: 읽을 수 있는 기동 실패를 알려 주는 설정 파일 로더(애플리케이션이 등록), 비밀 옵션 이름, 지원 중단 설정 경고, 입력받는 계정, 격리한 환경, 그리고 `web`과 `web.inertia`의 브라우저 화면 서버 쪽. Spring Web MVC와 servlet API는 선택 의존 그대로입니다.
- `commons-server`: CSRF 규칙(`csrf`), OAuth 2와 OpenID Connect 부품(`oauth2`), 재인증(`reauth`), 패스키 relying party 설정(`webauthn`), `DelayBudget`, `DelayedSignInFilter`, `SuccessLimiter`, `LoopbackListener`, `SealedTickets` 등.
- `commons-test`: 메모리 파일 시스템과 결함을 넣는 파일 시스템, 모의 OIDC 제공자, 소프트웨어 패스키, HTTP 대역, `LogCapture`(시험에 Logback 필요), `MutableClock`, `Parallel`, `ChildProcesses`, `ChildJvm`의 입력과 분리한 오류 출력 등. `TlsStandIn`은 키 저장소의 암호도 받습니다.
- `commons-gradle`: 플러그인 `test-conventions`, `test-isolation`, `compiler-checks`, `coverage`, `coverage-aggregate`(모든 모듈의 `jacocoAggregateReport`), `test-time-summary`, `third-party-notices`, `trusted-artifacts`, `runtime-classpath`. 시험 묶음과 태그 분할(`testSuites.suite`와 `split`, `-P<prefix>.test.forks`). `database-tests`에 `maxParallelForks`, `maxParallelTasks`, `-P<prefix>.test.database.connections`. `mutation-testing`에 `mutationTesting` 확장. `script-assembly` 플러그인의 `AssembleScriptTask`는 틀과 공용 조각으로 sh·cmd 설치 스크립트를 조립합니다: 릴리스 서명과 digest 검사, HTTPS로만 릴리스 파일 내려받기(`release-fetch`), 끝나면 지우는 소유자 전용 임시 폴더(`private-stage`), 링크 없는 경로, `JAVA_OPTS` 낱말, 루프백 상태 확인.
- npm 패키지 `@jaeseongs95/commons-web`(`node/`). 태그 `node-vX.Y.Z`로 릴리스합니다. 진입점: `.`(화면 부품이 없는 함수), `./ui`(링크와 기기, 애플리케이션의 글을 `UiProvider`와 인자로 받는 화면 부품), `./inertia`(보관한 쪽, 폼, 확인 질문, 재확인, 쪽 불러오기. `startConsole`로 시작), `./console`과 `./console/phone`, `tablet`, `desktop`(목록, 필터, 표, 검색, 애플리케이션이 준 `Frame`으로 그리는 쪽의 틀. 검색은 전에 고른 기록을 애플리케이션이 정한 수까지만 보관), `./vite`(JSON 파일과 Java `.properties` 번들의 문구, 첫 그리기 전 테마 스크립트, 미리 압축한 빌드 파일, 디스크의 경로 대소문자), `./testing`(jsdom 채움 `prepareDom`, Inertia 쪽 하네스, IndexedDB 대역, 색과 view 검사, `walkRules`. vitest, `@testing-library/react`, `@testing-library/user-event`가 필요). `Paging`에 `firstHref`가 있고, `ListPager`는 앞 쪽이 없는 빈 쪽에서 첫 쪽으로 가는 단추를 보입니다. `Status`와 `Badge`는 상태 값을 받아 `data-state`로 씁니다.
- 저장소 도구인 Python 패키지 `jaeseongs95-commons-repo`(`python/`), 셸 스크립트(`shell/`), composite action, 재사용 워크플로 `build-then-publish.yml`: 커밋 위생, 릴리스 노트 링크, SonarQube 기준과 배지. 로컬 `commit-msg` 훅은 커밋 해시로 고정한 git 주소에서 패키지를 설치합니다([python/README.ko.md](python/README.ko.md)).
- 풀 리퀘스트를 Linux와 Windows에서 빌드하고, 데이터베이스 시험을 서버 제품 여섯 개와 H2에서 돌립니다.

### 바뀜

#### 동작

- 정규 JSON은 짝 없는 서로게이트, 2^53-1을 넘는 정수(반올림하려면 `CanonicalText.Numbers.ROUND`), 너무 깊게 겹친 나무를 거절합니다.
- 짝 없는 서로게이트가 든 글의 `Digests` 값이 달라집니다. 서로게이트 반쪽을 더는 `?`로 바꾸지 않습니다. 그런 글의 저장 값은 다시 계산하세요.
- `StrictJson`의 엄격 매퍼는 `java.time`, `Date`, `Calendar` 값을 JSON 문자열에서만 읽습니다. `Json.MAPPER`는 이름이 겹친 객체를 거절합니다.
- `SecretValue.of`와 `fromJson`은 짝 없는 서로게이트가 있는 글자를 거절합니다. 요청의 빈 글자는 지금도 빈 값으로 읽습니다.
- `FrozenValues.freeze*`는 얼린 뒤 같아지는 키나 원소, 256보다 깊게 겹친 값을 거절합니다.
- 파일 이름 검사가 더 많은 이름을 거절합니다(**고침** 참고). 메타데이터만 허용하는 접근 목록 항목은 노출로 보지 않습니다.
- 검사 예외를 포함한 모든 예외에서 트랜잭션을 롤백합니다.
- 새 풀은 auto-commit이 꺼져 있으므로 쓰기는 트랜잭션 안에서 합니다. 빈 글자를 `NULL`로 쓰는 것은 Oracle만입니다. 전처럼 하려면 `withAutoCommit(true)`와 `withEmptyTextAsNull(true)`를 씁니다.
- 새 풀은 제품과 판, 인코딩, UTC를 검사합니다. JVM에 `-Duser.timezone=UTC`가 필요합니다.
- 시간 초과나 알 수 없는 까닭으로 실패한 커밋은 결과를 알 수 없음으로 알립니다.
- 길이 타입에 인자 둘을 주거나 scale이 precision보다 큰 열 타입 재정의는 거절합니다.
- `PoolOptions`는 1~29999ms의 keepalive를 거절합니다. 0(끔) 또는 30000 이상을 줍니다.
- `DatabaseTransactionConfiguration`을 쓰면, 트랜잭션 없이 실행될 `@Transactional` 메서드가 있을 때 기동이 실패합니다. private·static 메서드와, 클래스 기반 프록시가 없는 빈의 public이 아닌 메서드입니다.
- `SqlStatement.limit`에는 `ORDER BY`와 정해진 모양의 매개변수가 필요합니다. 아니면 `IllegalArgumentException`입니다.
- 마이그레이션:
  - 실행기는 자기 트랜잭션을 만들며, 트랜잭션 안에서 부르면 거절합니다.
  - DDL이 바로 커밋되는 데이터베이스에서는 실행이 두 번째 연결로 `<표>_lock` 표를 잠급니다. 데이터 소스는 연결 둘을 동시에 주어야 하고, 마이그레이션 표 이름은 51자 이하입니다.
  - 스크립트 폴더와 하위 폴더의 모든 파일 이름은 `V<번호>__<이름>.sql`이어야 하고 번호를 함께 쓰며, 비었거나 없는 폴더는 실패합니다. 0.5.2는 다른 이름의 파일을 지나쳤습니다.
  - 파일이 없는데 실패 기록만 있는 판, 성공 뒤에 실패가 있는 판은 거절합니다. 0.5.2로 돌린 DDL 즉시 커밋 데이터베이스에만 `SUCCEEDED` 뒤의 `FAILED` 시도가 있을 수 있습니다. `SELECT version, attempt, outcome FROM <표> ORDER BY version, attempt`로 확인하고, 스크립트가 만드는 것이 스키마에 있는지 본 뒤 번호가 높은 시도의 `FAILED` 행을 지웁니다.
  - 새 이력 표의 기본 키 이름은 `pk_<표>`입니다. 기존 이력 표는 그대로 읽습니다.
- `minimumIdle` 0인 새 풀은 처음 연 연결을 idle timeout까지 가집니다.
- Gradle: 올바른 숫자가 아닌 `<접두사>.test.cpus`와 힙 장부 값은 속성 이름을 말하며 거절합니다.
- `CatalogMessageSource`는 번역할 수 있는 인자를 번역하고, 겹친 키, 글자가 아닌 값, 빈 파일을 거절합니다.
- `BodyGuardFilter`는 길이 없는 폼 `POST`에 `tomcat-embed-core`가 필요합니다.
- 거절 방식의 `LocalPrivateStorage`는 남이 쓸 수 있는 폴더의 비밀을 읽지 않습니다.
- `commons-test` 시험 지원: `LinkFixtures`의 링크 메서드는 건너뛰지 않고 실패합니다(건너뛰려면 `...OrSkip`). `GitFixtures`는 git이 없으면 실패하고 `GIT_*` 변수를 넘기지 않습니다. `ChildJvm`은 자식에게서 `CLASSPATH`, `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS`, `JDK_JAVA_OPTIONS`를 지우고, 양수의 timeout이 필요하며, 입력 없이 `run()`하면 자식의 입력이 바로 끝납니다. `TlsStandIn.close()`는 응답이 실패했으면 `AssertionError`를 던집니다. `TestSealer`(이제 `commons-test-database`)는 `null` 인수에 `IllegalArgumentException`이 아니라 `NullPointerException`을 던집니다.
- Gradle: 시험은 무작위 차례(씨앗 `-P<prefix>.test.seed`)로, UTC와 UTF-8에서 돌며, 파이프라인 토큰을 받지 않습니다. 시간대는 `<prefix>.test.timeZone`으로 바꾸고, `<prefix>.test.withheldEnvironment`는 시험이 받지 않을 이름을 더합니다.
- Gradle: `-P<prefix>.coverage`, `.test.failFast`, `.test.parts` 같은 켜고 끄는 속성은 `true`나 `false`여야 하고, 크기가 아닌 힙 속성은 구성에서 실패합니다.
- Gradle: `SignJarTask`는 부를 때마다 실행합니다. 상대 드라이버 경로는 루트 폴더 기준으로 읽습니다.
- Gradle: `database-tests`는 이제 JUnit 확장 자동 등록을 켜지 않습니다. 자동 등록에 기대는 확장이 있으면 `junit.jupiter.extensions.autodetection.enabled=true`를 직접 설정합니다.
- Gradle: `database-tests`와 `mutation-testing`은 이제 `java-conventions`를 적용하지 않습니다. 필요하면 직접 적용합니다.
- Gradle: `mutation-testing`은 실행이 `pitest`(작업 이름 전체)를 요청하거나 `-Ppitest=true`를 줄 때만 PIT를 적용하고, `commons-gradle`은 PIT를 가져오지 않습니다. `plugins` 블록에 `id("info.solidsoft.pitest") version "..." apply false`를 넣습니다.
- 발행은 같은 검사를 먼저 돌리고, 사전 릴리스에서는 돌지 않으며, 일부만 올라간 뒤에는 이어 갈 수 있습니다.

#### API 변경: 옮기는 법

**`commons-base`**

| 0.5.2 | 지금 |
|---|---|
| `Timestamps.format/toTimestamp/toTimestampOrNull`(static) | `new Timestamps(ChronoUnit.MILLIS).format(...)` 등. `parse`, `toInstant`, `toInstantOrNull`은 static 그대로 |

**`commons-json`**

| 0.5.2 | 지금 |
|---|---|
| `CanonicalJson.number(value)` | `CanonicalText.of(value)` |
| `CanonicalJson.hmacSha256(ObjectNode, byte[], ...)` | `hmacSha256(JsonNode, byte[], ...)`(소스 호환, 다시 컴파일) |
| `StrictJson.of(mapper)` | `StrictJson.of(mapper, StrictJson.Strictness.ALL)`. `ALL`은 모르는 속성과 겹친 이름도 거절 |

**`commons-files`**

| 0.5.2 | 지금 |
|---|---|
| `OwnerOnly`의 static 메서드, `Kind`, `Problem`, `RefusedException` | `new OwnerOnly(AccessPolicy.ownedBy(owner, OwnerCheck.ONE_OF_OWNERS), AdministratorEntries.KEEP_EXISTING)`의 `creation`, `inspect`, `enforce`, `repair`, `settleNew`; `FileKind.of`, `Exposure`, `ExposedPathException`, `PathGuards.LinkException` |

**`commons-crypto`**

| 0.5.2 | 지금 |
|---|---|
| `new LocalPrivateStorage(prefix[, strict])`, `LocalPrivateStorage.strict(prefix)` | `new LocalPrivateStorage(protection, ReadCheck.REFUSE 또는 NONE, maxBytes, PinnedDirectory::fileKey)`. `protection`의 예는 위의 `OwnerOnly`이고, `PinnedDirectory`는 `commons-secure-files`에 있음 |
| `PrivateStorage.createFile`, `createDraft`(`LocalPrivateStorage`와 `TestPrivateStorage` 포함) | `writeSecret(file, bytes, AtomicFiles.Existing.NOTHING)`. 빈 파일은 `commons-secure-files`의 `OwnFiles.createFile` |
| `PrivateStorage` 구현체 | `writeSecret(Path, byte[], AtomicFiles.Existing)`도 구현 |
| `SecretStorageFailure.PRIVATE_STORAGE_USER_UNKNOWN` | 삭제. 추가: `PRIVATE_STORAGE_NOT_OWNED`, `PRIVATE_STORAGE_EXPOSED`, `PRIVATE_STORAGE_TOO_LARGE`, `PRIVATE_STORAGE_WRONG_LENGTH` |
| `SegmentCipher.seal/open(byte[] key, String storageKey, ...)` | `new SecretKeySpec(key, "AES")`와 `SegmentCipher.aadPrefix(storageKey)`로 `seal/open(SecretKey, byte[] aadPrefix, ...)`. 저장된 바이트는 바뀌지 않음 |
| `SegmentFiles` | `commons-segment-store`의 `SegmentStore`, `commons-files`의 `FileModes.makeReadOnly`·`makeWritable`. `makeWritable`은 이제 소유자의 쓰기 비트만 더함. `SegmentException.reason`의 파일 단어는 이제 `SegmentStoreException.detail()` |

**`commons-process`**

| 0.5.2 | 지금 |
|---|---|
| `ToolProcess.Request`, `run(request, home, prefix, killGrace)` | `ToolProcess.Command.of(command, timeout, grace, endWait)`와 `run(command)` |
| `withInput` | `withStdin(Stdin.bytes(...))` |
| `limitedTo` | `withOutput`에 `Capture.bytes(max, Overflow.FAIL 또는 KEEP_HEAD)` |
| 값이 `null`인 환경 변수 | `Environment.without(name)` |
| `Stderr`, `Outcome`, `Finished`, `TimedOut`, `Overflowed`, `StreamOutput` | `Capture`와 `Result`(`exitCode`, `timedOut`, `overflowed`, `survivors`) |
| `startStdio(command, ...)`(자식에게 적은 변수만 줌) | `start(Command.of(...))`(환경 변수를 모두 물려받음). 전과 같게 하려면 `Environment.empty().setting(...)`을 지정. `Stdio.end()`는 살아남은 프로세스를 돌려줌 |
| `ProcessTree.sample()` | `look()` |
| `boolean`을 돌려주는 `ProcessTree.kill(grace[, cap])` | 살아남은 것을 돌려주는 `end(grace, wait[, cap])`. 빈 목록이 성공 |
| static `ProcessTree.end(...)`, `ProcessTree.Processes` | `ProcessTree.empty().spare(...)`, `add`, `end` |
| `new ProcessOutput.Kept(head, tail, total, logTruncated)` | `readFailure`도 넘김 |
| `LogFile.create(path, limit)` | 다시 컴파일하면 같은 호출. 이제 파일 속성을 받으며 기본은 소유자 전용 파일 |

**`commons-database`**

| 0.5.2 | 지금 |
|---|---|
| `SqlMerge.into(table)` | `into(SqlTarget, table)`. 이름은 `[A-Za-z_][A-Za-z0-9_]*`, 표는 `schema.` 가능, 겹친 열은 거절 |
| `upsert(JdbcClient, bind)` | Spring 트랜잭션 안에서 `upsert(JdbcTemplate, bind)` |
| `int insertIfAbsent(JdbcClient, bind)` | `boolean insertIfAbsent(JdbcTemplate, bind)` |
| `SqlMerge.existsSql()` | 삭제 |
| `new JdbcDrivers(name)` | `new JdbcDrivers(name, DriverCopies.temporaryFiles())`. 클래스는 `final` |
| `JdbcDrivers.find(jar, className)` | `load(DriverRequest)`; `describe(jars, className, url)` |
| `new DataSourceFactory(drivers, isolation, storage, settings)` | `new DataSourceFactory(isolation, settings)`와 `new ConfiguredDataSources(drivers, storage, factory)` |
| `factory.create(config[, options])`, `factory.direct(config)` | `configured.create(config, options)`, `configured.direct(config)` |
| 성분 6개의 `PoolOptions` | 성분 10개. `verifyEncoding`은 이제 집합 `checks`에 들어가고, 마지막은 `connectionInitSql`. `PoolOptions.defaults()`에서 시작 |
| `DataSourceFactory.verifyEncoding(Connection)` | `verifyEncoding(DataSource)`, `EncodingAnswer` 반환 |
| `verifyPageSize(Connection, bytes)` | `verifyPageSize(DataSource, bytes)` |
| `DatabaseClock.requireUtc(Connection, clock)` | `requireUtc(DataSource, clock[, tolerance])`, 기본 1분 |
| `Optional<String> SqlDialect.databaseTimeProbe()` | `String` |
| 직접 만든 `SqlDialect` 구현 | `sessionIdQuery()`와 `blockedSessionsQuery(long)`도 구현 |
| `DdlSyntax.Column(name, definition, type)` 패턴 | 네 번째 성분 `trailing` |
| `null`이 아니던 `DatabaseConnectionConfig.ownerPasswordRef()`, `driverPath()` | H2 메모리 데이터베이스에서는 둘 다 `null` 가능 |
| `DatabaseFailure` | 추가: `DB_DRIVER_DIGEST_MISMATCH`, `DB_VERSION_TOO_OLD`, `DATABASE_COLLATION_INSENSITIVE` |
| 아무 성분이나 묶던 `EncryptedRecords` | `String`, `UUID`, 정수, enum(이름), 성분 하나짜리 record만 묶고 성분마다 열 하나. 다른 타입이나 `toString`을 바꾼 enum에 묶어 봉인한 행은 0.5.2로 열어 다시 봉인 |

**`commons-migration`**

| 0.5.2 | 지금 |
|---|---|
| `new HistoryMigrator(clock, name[, overrides])` | `new HistoryMigrator(dataSource, clock, MigrationOptions.of(name, new Timestamps(ChronoUnit.MICROS)).withColumnTypes(overrides))` |
| `run(connection, target, scripts)` | `migrate(target, scripts)`, 적용한 스크립트를 반환 |
| `SqlTarget` 인자 | `options.withTarget(target)` |
| `ScriptExecutor`, `ScriptRun`, `TimestampBindings` | `migrate(target, scripts, (attempt, statements) -> ...)`. `statements.sql()`이 글이고 `statements.run(part)`가 일부를 실행함. 값을 바인딩하려면 문장 앞부분을 실행하고, `statements.unit(...)` 안에서 자기 문장을 실행한 뒤, 뒷부분을 실행 |
| `PendingGuard`, `TargetPendingGuard` | `migrate` 앞에서 `readHistory(target)`와 그 `pending(...)`으로 확인 |
| `ClaimCheck`, `AttemptView` | 다른 실행기가 적용한 것은 `migrate`가 돌아온 뒤에 확인. 본문은 그것에 대해 돌지 않음 |
| `SQLException`, `CommitOutcomeUnknown` | `MigrationException`, 코드 `COMMIT_OUTCOME_UNKNOWN` |
| `MigrationScript.load(location)` | `load(resolver, folder)` |
| `MigrationCode` | 새 상수 7개: `PENDING`, `RECORDED_FAILED`, `COMMIT_OUTCOME_UNKNOWN`, `DUPLICATE_VERSION`, `FILE_NAME`, `CONCURRENT_RUNNER`, `UPGRADE_PATH`. 빠짐없이 가르는 `switch`는 추가 필요 |

**`commons-spring` → `commons-spring-database`**

| 0.5.2 | 지금 |
|---|---|
| `commons.spring.AggregateInserts`, `EntityConverters`, `GuardedWrite`, `GuardedWriteProperties`, `UtcTimestampColumns`, `UtcTimestampConversions`, `CommonsDatabaseTypeProperties`, `CommonsDatabaseTypesAutoConfiguration` | `commons-spring-database` 모듈의 `commons.spring.database`에 같은 이름 |
| `AggregateInserts.insertNew(x)` | `insert(x)`(저장한 객체 반환) 또는 `insertAll(list)` |
| `new UtcTimestampColumns()`, `converters()`, `toColumn()` | 각각 `Timestamps`를 넘김 |
| `UtcTimestampColumns.useUtcAsTheJvmZone()` | `commons-database`의 `DatabaseClock.useUtcAsTheJvmZone()` |
| `EntityConverters.of(codec)` | `of(codec, timestamps)` |
| `UtcTimestampConversions` | `Timestamps` 빈이 필요 |
| `GuardedWriteAdmission`(`@Import`) | `@EnableGuardedWrites` |
| `GuardedWriteAdmission.ORDER` | `GuardedWrite.ORDER` |
| `new GuardedWriteProperties(permits[, name])` | `(permits, maxWait[, name])`. `maxWait`는 필수 |
| 빈 이름 `secureRandom`, `idGenerator`(`commons-spring`의 `RandomConfiguration`) | `commonsSecureRandom`, `commonsIdGenerator` |

**`commons-server`**

| 0.5.2 | 지금 |
|---|---|
| `AccessTokens.decoder(keys, algorithm, issuer, ...)` | `decoder(keys, algorithm, types, issuer, ...)`. RFC 9068은 `new JwtTypeValidator("at+jwt", "application/at+jwt")` |
| `new AttemptLimiter(clock, ...)` | `new AttemptLimiter(System::nanoTime, ...)` |
| `new BodyGuardFilter(max, unguarded, [types,] refusals)` | `BodyGuardFilter.of(new BodyGuardFilter.Settings(max, contentTypes, unguarded, maxFormParameters), refusals)` 또는 `Settings.json(max)` |
| `Refusals.refuse(request, response, status, reason)` | 마지막 매개변수 `@Nullable String detail` 추가 |
| `Reason.CONTENT_TYPE_NOT_JSON` | `CONTENT_TYPE_UNREADABLE`, `CONTENT_TYPE_NOT_ACCEPTED`, `CHARSET_UNSUPPORTED`. `FORM_INVALID`도 추가 |
| `BodyGuardFilter.doFilterInternal` 재정의 | 클래스는 상속할 수 있지만 이 메서드는 `final`. `limit(request)`를 재정의 |
| 1초 미만의 `new Challenges(clock, lifetime)` | `IllegalArgumentException` |
| `Challenges.read(text, purpose)` | `consume(text, purpose, firstUse)`. `firstUse`는 그 challenge가 아직 쓰이지 않았는지 답함 |

**`commons-test`**

| 0.5.2 | 지금 |
|---|---|
| `ForeignAccess.grant(path)` | `grantReadWrite(path)`(같은 동작) 또는 `grantRead(path)` |
| `new ChildJvm.Result(exitCode, output)`이나 그 패턴 | `error`와 `inputNotTaken` 추가 |
| `FileNames.assumeMakeable` | `MakeableNames.assumeMakeable` |

**`commons-gradle`**

| 0.5.2 | 지금 |
|---|---|
| 속성 `test.classOrder` | 삭제. 차례는 무작위. 같은 실행을 다시 하려면 `-P<prefix>.test.seed` |
| `databaseTests.separateTest(task, tag)` | `testSuites.split("databaseTest", task, tag) { }`. 나눈 작업은 `databaseTest`의 lane을 받음. lane 1을 지키려면 `databaseTests.lanes`에 적음 |
| `databaseTests.runsOnTheDatabase(Test)` | `runsOnTheDatabase("묶음", ...)` |
| `SignedJars.requireSameContent` | `verifySameContent` |
| `JavaConventionsPlugin.executionFiles` | `CoveragePlugin.executionFiles` |
| `ModuleOutputs.COVERAGE_TASKS` | `ModuleOutputs.TEST_TASKS` |
| `HeapLedgerPlugin`이 PIT를 스스로 셈 | `mutation-testing`이 셈. PIT만 적용하는 빌드는 `HeapLedgerPlugin.claim`을 불러야 함 |

#### 의존성

다른 모듈이 가져와서 쓰던 것은 직접 선언하세요.

| 모듈 | 0.5.2 이후 바뀐 것 |
|---|---|
| `commons-base` | Jackson annotations는 이제 컴파일에만 |
| `commons-crypto` | `commons-files`가 이제 `api` |
| `commons-database` | `commons-secure-files` 추가 |
| `commons-migration` | `commons-base`가 이제 `api` |
| `commons-server` | Spring Security Web, Spring Security OAuth2 JOSE, Actuator 자동 구성을 더 가져오지 않음. `commons-http` 추가. `spring-security-web`, `AccessTokens`용 `spring-security-oauth2-jose`, `server.oauth2`용 `spring-security-oauth2-client`와 `jackson-databind`를 선언 |
| `commons-spring` | `commons-database`, Boot 자동 구성, Spring Data JDBC, Spring AOP, AspectJ, Spring Web MVC를 더 가져오지 않음. `commons-base`가 이제 `api`. `commons-spring-database`나 쓰는 Spring 모듈을 선언 |
| `commons-test` | `commons-database`, `commons-migration`, HikariCP를 더 가져오지 않음. `commons-test-database`를 사용. `commons-process`, `commons-secure-files` 추가 |
| `commons-gradle` | `commons-base`, `commons-files` 추가. PIT를 더 가져오지 않음 |

### 지움

| 0.5.2 | 대체 |
|---|---|
| `commons.server.StableVersion`(`BigInteger`, `of(Matcher)`) | `commons.base.StableVersion`(`int`, 자리마다 최대 아홉 자리) |
| `commons.process.Utf8Boundary` | `commons.base.Utf8Boundary` |
| `commons.database.JdbcUrlPassword` | `commons.base.JdbcUrlPassword` |
| `StoredValues.randomHex`, `randomBase64Url` | `commons.base.RandomText.hex`, `base64Url` |
| `commons.json.ImmutableValues`의 `list`, `map` | `FrozenValues.shallowList`, `shallowMap` |
| `ImmutableValues`의 `json`, `jsonMap` | `ImmutableJson.freeze`, `freezeMap` |
| `commons.server.Ed25519Verifiers.verifies(key, message, signature)` | `Ed25519.publicKey(key)` 뒤 `Ed25519.verifies(publicKey, message, signatureBytes)` |
| `commons.server.ReleaseJarSignature`, `JarSignatureException` | `commons.crypto`의 같은 이름 |
| `passed()`가 있는 `commons.server.BodyDeadline` | `commons.http.Deadline.after(time).guard(body)`. 늦은 읽기는 `HttpTimeoutException`, 0인 시간은 거절 |
| `commons.server.HeaderTimeoutHttpClient` | `commons.http.HeaderTimeoutHttpClient` |
| `HeaderTimeoutHttpClient.restClient` | `commons.server.HeaderTimeoutRestClients.restClient` |
| `commons-test`의 `commons.test.database.*` | `commons-test-database`, 아래 참고 |

**데이터베이스 시험(`commons-test-database`).** static `TestDatabase`와 자동 등록되던 `TestDatabaseExtension`이 없어졌습니다. `@DatabaseTest` 클래스의 시험 메서드나 `@BeforeEach`/`@AfterEach` 메서드는 `DatabaseLease` 매개변수를 받고, 마이그레이션한 데이터베이스를 얻습니다.

| 0.5.2 | 지금 |
|---|---|
| `TestDatabase.config()`, `config(n)`, `product()`, `dataSources()`, `dataSources(isolation)`, `TestDatabaseExtension.dataSources(...)` | `lease.config()`, `config(n)`, `product()`, `dataSources()`, `dataSources(isolation)` |
| `TestDatabase.pool()`, `TestDatabaseExtension.pool()` | `lease.owner()` 또는 `lease.application()`, `lease.newPool(size, initSql)` |
| `TestDatabase.connect()` | `TestSql.connect(lease.owner())` |
| `TestDatabase.update(connection, sql, values...)` | `TestSql.client(dataSource).sql(sql).params(values...).update()` |
| `TestDatabase.prepare()`, `reset()`, `clearData()`, `dropManagedSchemas()`, `dropTables(...)` | 필요 없음: 임대마다 자기 데이터베이스. 표가 없는 것은 `TestDatabases.newEmptyDatabase()` |
| `TestDatabase.createNamedDatabase(...)` | `TestDatabases`가 데이터베이스를 만듦 |
| `TestDatabase.renewConnections(pool)` | `Pools.renewConnections(pool)` |
| `TestDatabase.tables(connection)`, `managedSchemas()` | `commons-migration`의 `SchemaMetadata` |
| `TestDatabase.firstRow()`, `lockedSelect(...)` | 삭제: 시험이 도는 제품에 맞는 문장을 씀 |
| `TestDatabase.POOL_SIZE`, `TestDatabaseExtension.POOL_SIZE`, `ACCOUNT_CONNECTION_LIMIT`, `RESERVED_CONNECTIONS` | 삭제. 계정의 연결 예산은 `-P<prefix>.test.database.connections` |
| `@DatabaseTest.Fresh` | 삭제: 모든 시험이 자기 데이터베이스를 가짐 |
| `LockWaits`의 static 메서드 | `LockWaits.observing(dataSource)` 또는 `lease.lockWaits()`의 `awaitSoleWaiterBlockedBy(holder, limit)`, `awaitBlockedBy(holder, waiters, limit)`. `pause()`는 삭제 |
| `ScarcePool.leaving(free)` | `lease.leaving(free)` |
| `Overlap.of(manager, dataSource, ...)`, `queuedFor(...)` | `LockWaits`와 시간 제한도 넘김. 실패한 첫 호출은 자기 예외를 던지고, `queuedFor`는 행을 쓰는 잠금 문장을 거절 |
| `TestDatabaseProfile.keptTables`, `afterClear` | 삭제. 시험마다 마이그레이션한 데이터베이스를 받음 |
| `TestDatabaseProfile.dataSources(drivers, isolation, storage)`, `migrate(DataSourceFactory, config)` | `dataSources(isolation)`, `migrate(ConfiguredDataSources, config)` |

### 고침

- 파일 이름 검사가 `CLOCK$`, 스트림 이름이 붙은 장치 이름, C1 제어 문자, 방향 제어 문자를 거절합니다.
- 대소문자와 정규화를 폴더마다 확인합니다.
- `commons-files`는 로거를 쓸 때 만들고, 지우지 못한 초안을 알립니다.
- `LocalFileSealer`의 새 키 파일을 장치에 강제 기록하고, 첫 봉인 경합에서 진 쪽은 이긴 키를 씁니다.
- `HeaderTimeoutHttpClient`는 Java 26에서도 머리만 잽니다.
- JDBC URL 검사가 포트 뒤의 부호화된 `@`를 통과시키고, 앞 공백 뒤의 Oracle 비밀번호 형식을 찾으며, 올바른 Db2 URL을 더는 거절하지 않습니다.
- MariaDB 스냅샷 충돌과 Oracle 시계 검사.
- 마이그레이션 실행기가 PostgreSQL의 달러 인용 문자열을 문장 하나로 둡니다. 함께 시작한 두 실행기가 성공한 스크립트에 실패 행을 남기지 않습니다.
- MariaDB와 MySQL의 `SET NOT NULL`이 열의 타입, 정밀도, `ON UPDATE`, 주석, 문자 집합, 정렬 규칙을 지킵니다.
- 제품에 맞춰 만드는 SQL: SQL Server의 `ORDER BY` 없는 제한 서브쿼리, 괄호 뒤의 `ORDER BY`, PostgreSQL CHECK 제약 조회, MySQL 식 기본값의 이스케이프.
- `TlsStandIn`이 코드 페이지 밖의 폴더에서도 동작합니다.

### 보안

- `commons-crypto`와 `commons-gradle`의 서명 jar 검사가 서명 항목이 빠진 jar를 거절합니다.
- 비공개 저장소와 파일 접근 검사가 더 엄격합니다. 누가 파일을 쓸 수 있는지 호출자가 밝히고, 비밀 크기를 제한합니다.
- 정확한 바이트 형태가 없는 비밀, 저장 키, 정규 JSON 입력을 거절하고, 공용 JSON 매핑은 겹친 이름을 거절합니다.
- 모든 예외에서 트랜잭션을 롤백합니다.
- 데이터베이스 연결이 사용 전에 더 많이 검사하고, JDBC 드라이버를 다이제스트로 고정할 수 있습니다.
- JDBC URL의 비밀번호를 더 많은 형태에서 찾아 가립니다.
- Gradle 시험이 파이프라인 토큰을 받지 않습니다.

## [0.5.2] - 2026-12-31

### 고침

- `build-logic`: `VeridgerTestRepositoryPluginTest` TestKit 실행을 호스트의 `GITHUB_ACTOR`·`GITHUB_TOKEN`·`GRADLE_USER_HOME`·`ORG_GRADLE_PROJECT_*` 환경 변수로부터 격리하고, `PREFER_PROJECT` 모드에서 명시적 환경 변수 자격증명 동작을 검증하는 단언을 추가했습니다. (`v0.5.1`은 해당 테스트가 CI 환경 변수를 상속받아 GitHub Packages 업로드 전 단계에서 중단되었으므로 `v0.5.2`가 이를 대체합니다.)

## [0.5.1] - 2026-12-31

### 고침

- `commons-files`: `PortableGlob.below(String)`의 그룹 카르테시안 곱 전개를 선형 시간·공간 전방향 DAG NFA 검증과 단일 패스 빈 대안 스캐너로 교체해, 지수 메모리 증가 없이 점 전용 문자 클래스 세그먼트와 빈 그룹 대안을 일관되게 거부합니다.
- `commons-files`: `PortableGlob`의 부분 대소문자 별칭 목록을 전체 유니코드 단순 대소문자 폴딩 관계를 담는 지연 Union-Find 동치류 테이블로 교체해, 모든 동치류에서 문자 클래스 범위 단조성을 보장합니다.
- `commons-files`: `AtomicFiles.replaceWithProperties`에서 `RuntimeException` 또는 `Error` 발생 시에도 임시 초안 삭제 실패를 suppressed 예외로 보존하고, `OwnerOnlyCheckTest`가 교차 드라이브 실행 시 생성한 임시 `build` 디렉터리를 정리하도록 수정했습니다.
- `commons-process`: `EnvironmentNames.ignoresCase`에서 `null` 키를 일관되게 제외합니다.
- `commons-base`: `FrozenValues`의 중복 null 검사를 정리했습니다.
- `commons-database`: `ClosedSqlParser`의 비인용 금지 식별자를 PostgreSQL 18·Oracle 23ai·MySQL 8.4·MariaDB 11.8·SQL Server 2022·H2 2.4.240 공식 엄격 예약어 합집합으로 확장하면서 실무 비예약어 컬럼·테이블명은 유지했고, `first`/`last` 암묵적 테이블 별칭을 `AS`와 대칭화했으며, `ConfiguredColumnTypes`에서 `delegate` null 검사를 오버라이드 검증보다 먼저 수행하고 매개변수 템플릿 파싱 결과를 캐시합니다.
- `commons-migration`: `SchemaMetadata` 식별자 정규화 메서드를 단일화하고 식별자 검증을 유지하면서 정적 분석 taint 흐름을 정비했습니다.
- `commons-server`: Jakarta Servlet 6.1 규칙에 따라 `BodyGuardFilter.BufferedBodyRequest.setCharacterEncoding`이 `getReader()` 호출 후 no-op이 되도록 보완하고, 모든 JAR 서명 테스트 메서드에 메서드별 `@TempDir` 격리를 적용했습니다.
- `commons-spring`: `GuardedWriteAdmissionTest`에 기본 `"transactionManager"` 폴백 및 `@Primary` 선택 행동 검증 테스트를 보강하고, 테스트 보조 클래스의 중복 스테레오타입 어노테이션 제거 및 음수 YAML 길이 바인딩의 루트 `IllegalArgumentException` 단언을 추가했습니다.
- `build-logic` / CI / E2E: `VeridgerSettingsPlugin`·`VeridgerTestRepositoryPlugin`을 교차 프로젝트 extra 속성에서 Gradle 9 Isolated Projects 호환 `BuildService`로 전환하고 `FAIL_ON_PROJECT_REPOS`·`PREFER_SETTINGS`·`PREFER_PROJECT` 모드를 모두 준수하도록 수정했습니다. 이름 검사 전 `null` 저장소 URL을 먼저 검사하고, 루트 `check`에 연결된 `build-logic` 단위·TestKit 테스트를 신설했으며, `commons-e2e`에 `GuardedWriteProperties`/`GuardedWriteAdmission` 검증 시나리오를 추가했습니다. 또한 `.github/workflows/publish-java.yml` 태그 조건을 `v0`–`v9` 접두사로 정밀화하고 `.gitignore` 중복 줄을 제거했습니다.

## [0.5.0] - 2026-12-31

### 추가

- Java 언어 루트 빠른 시작 안내 `java/README.md`와 `java/README.ko.md`를 추가했습니다.
- 공용 `dev/test-db/`와 언어별 `<lang>-vX.Y.Z` 릴리즈 워크플로를 사용해 `java/` 옆에 독립 언어 루트(`node/`, `python/` 등)를 추가하는 가이드 `docs/ADDING_A_LANGUAGE.md`·`docs/ADDING_A_LANGUAGE.ko.md`를 추가했습니다.

### 바뀜

- 저장소를 언어별 독립 루트 구조로 재구성했습니다. Gradle 래퍼, 빌드 설정, `build-logic/`, `commons-e2e/`, 11개 Java 모듈 전체를 `java/` 아래로 이동했으며 공통 문서, 라이선스, 저장소 지침, `dev/test-db/`는 루트에 유지했습니다. **Maven 좌표(`io.github.jaeseongs95.commons:commons-<영역>:<버전>`)와 Java 패키지 이름은 바뀌지 않습니다.**
- 릴리즈 워크플로를 `.github/workflows/publish-java.yml`로 분리해 `java/` 안에서 빌드하고 `vX.Y.Z` 태그에만 실행되도록 제한하여(언어 접두사 `*-vX.Y.Z` 태그 제외) 향후 타 언어 릴리즈가 Java 발행을 유발하지 않도록 했습니다.
- `CommonsLibraryPlugin`이 `java/` 기준 `../dev/test-db`에서 공용 시험 DB 비밀번호 파일을 찾도록 수정하고, 시험 저장소 해석 로직을 `build-logic`(`VeridgerSettingsPlugin`·`VeridgerTestRepositoryPlugin`)으로 단일화해 설정 수준 `dependencyResolutionManagement` 저장소와 null 안전 URL 검사를 지원하며, `.gitignore`·`.gitattributes`(`*.pw`·`*.sh` LF) 및 `AGENTS.md`, `README*`, `CONTRIBUTING*`, `SECURITY*`, `docs/*`(IDE `java/` 루트 안내 포함)를 갱신했습니다.
- `PortableGlob`(코드 포인트 Thompson NFA, 보충 문자 매칭, 빈 문자 클래스 거부, 대칭 유니코드 단순 대소문자 폴딩, NUL 클래스 경계, `below(...)` 엄격 검증), `PathText`(문자열 끝 `\z` 앵커 및 `overlaps` 검증), `OwnerOnly`(프로브 정리 예외 보존 및 정규화 상위 경로 조회), `AtomicFiles`/`LocalFileSealer`(단일 대상 경로 검증기), `FrozenValues`(값당 1회 변환 계약), `EnvironmentNames`(null 키 안전성), `ClosedSqlParser`(예약어 합집합 확장), `ConfiguredColumnTypes`(고정 타입 사전 렌더링 캐싱), `SchemaMetadata`(빈 비트 리터럴 거부), `BodyGuardFilter`(Servlet 6.1 스트림/리더 상호 배타 및 checked 인코딩 예외), `GuardedWriteAdmission`(부모 계층 트랜잭션 매니저 집계 및 빈 타입 확인), `GuardedWriteProperties`(Spring Boot 4용 `@ConstructorBinding` 명시)를 보강했습니다.
- Java 테스트 모음 전반의 멱등성과 동시 실행 격리를 강화했습니다(메서드별 고유 H2 DB·풀, TestKit·Spring 테스트 컨텍스트 격리, `@ResourceLock(Resources.TIME_ZONE)`, `finally` 내 `Thread.interrupted()` 정리 보장, 메서드별 `@TempDir` 분리, 자식 프로세스 검증 범위 한정, `assertTimeoutPreemptively` 여유 타임아웃 전환).

## [0.4.0] - 2026-12-31

### 추가

- `commons-database`: `ColumnTypes`를 13종 표준 이식 SQL 타입(`smallintType`, `integerType`, `bigintType`, `decimalType(precision, scale)`, `booleanType`, `charType(length)`, `varcharType(length)`, `nvarcharType(length)`, `clobType`, `dateType`, `timestampType`, `varbinaryType(length)`, `blobType` 및 `booleanLiteral`, `identityClause`)으로 확장하고 7개 엔진 물리 상한 Javadoc을 추가했습니다(Oracle 12.2+에 네이티브 SQL `TIME`이 없어 `TIME`은 제외).
- `commons-database`: `ColumnTypeTemplates`(오류 원문 비노출 허용 목록 문법 검증), `ColumnTypeOverrides`, `ConfiguredColumnTypes`, `ConfiguredSqlTarget`, `SqlTarget.overrideKey()`를 추가했습니다.
- `commons-database`: `CommonSql`에 ANSI `DATE 'YYYY-MM-DD'` 리터럴(`SqlDialect.validateIsoDate`, `dateLiteral`) 및 `SMALLINT`·`INTEGER`·`DECIMAL(p, s)`·`DATE`로의 `CAST`(`castSmallintType`, `castIntegerType`, `castDecimalType`, `emitCastToDate`) 지원을 추가했습니다.
- `commons-database`: 단일·다중 `DataSource`를 구성하는 `DatabaseTransactionSupport` 정적 팩토리와 `DataSourceFactory.PoolOptions`를 추가했습니다.
- `commons-database`: `JsonRecords.withEnum`·`withLong`·`withBoolean`, `SqlStatement(SqlTarget)`, `ConnectedDialect(DataSource, ColumnTypeOverrides)`를 추가했습니다.
- `commons-migration`: `MigrationScript.of(long, String, String)`과 `HistoryMigrator`의 `SqlTarget` 오버로드를 추가하고, `ScriptTranslator`를 `SqlTarget` 또는 `(ColumnTypes, DdlSyntax)`를 받는 공개 API로 승격했습니다.
- `commons-spring`: `CommonsDatabaseTypeProperties` 및 `CommonsDatabaseTypesAutoConfiguration`(`commons.database.types.*` YAML 컬럼 타입 오버라이드)을 추가했습니다.
- `commons-base`, `commons-json`, `commons-files`, `commons-crypto`, `commons-process`, `commons-server`, `commons-gradle`: `commons-base`의 `BoundedText`·`TextDigests`, `SecretValue.isEmpty()`, `PrettyJson` 커스텀 `JsonMapper` 오버로드, `CanonicalJson.digestHex`/`hmacSha256`, `OwnerOnly` 명시 `UserPrincipal` 오버로드, `LocalPrivateStorage.strict`, `ProcessWatch` `startTolerance` 오버로드, `Challenges(Clock, Duration, SecureRandom)`, `AccessTokens` clock-skew/authorities 오버로드, `BodyGuardFilter` `MediaType` 오버로드, `CatalogMessageSource` BCP 47·`defaultLocale` 지원, `JavaConventionsPlugin`의 Java 버전·버전 카탈로그 이름 설정 옵션을 추가했습니다.

### 바뀜

- `commons-database`: `DatabaseTransactionConfiguration`이 범용 빈 이름(`transactionManager`, `databaseJdbcClient`, `databaseErrorTranslationAdvisor`, `databaseTransactionBinding`)을 쓰고 `@Qualifier("store")`를 제거했으며, 선택적 `AdvisedPackages`(미등록 시 `AdvisedPackages.EMPTY`)를 받고 `proxyTargetClass = true` 강제를 해제했습니다.
- `commons-database`: `EmptyTextAsNullDataSource`가 대용량 `Clob` 쓰기를 서로게이트 안전 청크로 스트리밍하고 임시 CLOB을 해제합니다. `DataSourceFactory`는 더 이상 전역 `System.setProperty`를 변경하지 않습니다.
- `commons-migration`: `ScriptTranslator`가 SQL 코드 구간의 알 수 없는 `${...}` 자리표시자를 안전 실패(fail closed)로 거부하고, 대소문자 무시 자리표시자·DDL 절 매칭, 단일 패스 대문자 ANSI 타입 치환, `ON DELETE CASCADE` 보존을 수행합니다. `SchemaMetadata`는 `DdlSyntax.sessionBackslashEscapesQuery()`에서 정수 `1`/`0`을 읽습니다.
- `commons-spring`: `UtcTimestampConversions`에 명시적 자동 구성 순서(`before = DataJdbcRepositoriesAutoConfiguration`, `afterName = {DataSourceAutoConfiguration, JdbcTemplateAutoConfiguration, DataSourceTransactionManagerAutoConfiguration}`)를 선언하고 `JdbcDialect`·`ContentColumnCodec`을 `ObjectProvider`로 선택 주입받습니다. `RandomConfiguration`은 임포트 순서에 무관한 백오프를 위해 Spring `@Fallback`을 사용합니다.
- `commons-crypto`: `LocalFileSealer`가 `SecretStorageException`을 `SecretSealException(SECRET_KEY_UNAVAILABLE, cause)`로 감싸고 루트 `keyFile` 경로를 거부합니다.
- `commons-files`: `FileNames.isStrictName`이 `< > " | ? *`를 차단합니다. `OwnerOnly`는 동일 `FileStore` 상위 디렉터리 탐침 폴백을 사용하고 `deleteIfExists` 후 `toRealPath()` 기준으로 수정 시각을 대칭 복원합니다. `PortablePath`는 서로게이트 절단을 내부 처리하고 `Reason.SEPARATOR_IN_NAME`을 추가했습니다.
- `commons-process` 및 `commons-gradle`: `ToolProcess`가 `ProcessScratch` 오류를 `RunFailure(false, ...)`로 감싸며, `SignJarTask`가 기능 탐지로 `jarsigner`/`jarsigner.exe`를 찾습니다.

### 깨지는 변경 및 이행 안내

`0.y.z` 기간에는 깨지는 정리를 부 버전(`y`) 증가와 함께 1:1 이행 안내로 제공합니다.

- `commons-database`: `ColumnTypes.textType(int)`, `personTextType(int)`, `longTextType()` 제거 → `varcharType(int)`, `nvarcharType(int)`, `clobType()` 사용.
- `commons-database`: `EncryptedRecords` 2인자 생성자 `(ObjectProvider<SecretSealer>, ContentColumnCodec)` 및 `content()` 제거 → 1인자 `EncryptedRecords(ObjectProvider<SecretSealer>)` 생성자를 사용하고 `ContentColumnCodec`을 직접 관리하세요.
- `commons-database`: `JsonRecords.withState`/`withRevision` 제거 → `withEnum`, `withLong`, `withBoolean` 사용.
- `commons-database`: `DatabaseFailure.MIGRATION_*` 상수 및 `DdlSyntax.keepsCascade()` 제거(`ON DELETE CASCADE`는 항상 보존).
- `commons-database` / `commons-spring`: `ConnectedDialect`, `EncryptedRecords`, `GuardedWriteAdmission`, `UtcTimestampColumns`에서 `@Component` 제거 → 소비자 애플리케이션에서 `@Bean`으로 명시 등록.
- `commons-database`: 트랜잭션 구성 빈 이름 변경(`storeJdbcClient`/`storeJdbc` → `databaseJdbcClient`, `@Qualifier("store")` 제거, 선택적 `AdvisedPackages`). 인터페이스 구현 `@Service`의 비공개 메서드에 프록시 조언이 필요하면 클래스 기반 프록시를 명시적으로 활성화해야 합니다.
- `commons-files` / `commons-crypto` → `commons-base`: `BoundedText`(`commons-files`에서 이동) 및 `TextDigests`(`commons-crypto`에서 이동, `citationDigest` 제거)를 `io.github.jaeseongs95.commons.base`로 이동했습니다. `ResolvedWritePaths`는 삭제되었습니다.
- `commons-migration`: `commons-crypto` 직접 의존성을 제거하고, `HistoryMigrator(Clock, String, Set<String>)` 생성자를 제거했습니다 → `HistoryMigrator(Clock, String)` 또는 `HistoryMigrator(Clock, String, ColumnTypeOverrides)`를 사용하고 `run(...)`에 `SqlTarget`을 전달하세요. `SchemaMetadata`의 비인용 SQL 식별자 매칭에서 `$`를 제외했습니다.
- `commons-server`: `InstallationKeys` → `Ed25519Verifiers`로 이름을 변경했습니다.
- `commons-gradle` / `commons-test`: `BusinessDbPlugin` / `BusinessDbTests` → `DatabaseTestsPlugin` / `DatabaseTestsExtension`(플러그인 ID `io.github.jaeseongs95.commons.database-tests` 유지), `BusinessDbTests.SharedBusinessDb` → `DatabaseTestsExtension.SharedDatabase`, `@Tag("business-db")` → `@Tag("database")`, `TestDatabase.businessSchemas()` / `dropBusinessSchemas()` → `TestDatabase.managedSchemas()` / `dropManagedSchemas()`로 변경했습니다. `TlsStandIn(Path, String, Function<Received, Reply>)` → `TlsStandIn(Path, Function<Received, Reply>)` 및 `TlsStandIn.Received(String, String, String, String)` → `TlsStandIn.Received(String, Map<String, List<String>>, String)`(`received.header("Authorization")` 등 사용)으로 변경되었습니다.
- `commons-files`, `commons-crypto`, `commons-process`, `commons-spring`: `ProcessWatch.EndReason`(`hasEnded()` 사용), `OwnerOnly`의 `PRIVATE_FILE_REFUSED`, 공개 클래스·예외의 Lombok `@Getter`/`@With`를 제거하고, `GuardedWriteProperties`(`transactionManagerBeanName`) 확장 및 대상 공개 클래스의 `final` 선언을 적용했습니다.

## [0.3.0] - 2026-12-31

### 보안 강화

- `commons-database`: JDBC URL 비밀 탐지, 드라이버별 옵션 검증, 약한 암호군 점검 및 로컬 인증서 경로 검사를 강화했습니다.
- `commons-database`: 닫힌 ANSI SQL 컴파일러의 입력 검증, 자원 상한, 교차 엔진 이식성 가드 및 타임스탬프 범위 검사를 강화했습니다.
- `commons-migration`: `SchemaMetadata`의 SQL 자료형, 열 기본값 리터럴, 세션 이스케이프 모드 및 인덱스 메타데이터 검증을 강화했습니다.
- `commons-gradle`: `SignJarTask`의 타임스탬프 기관(TSA) URL 검증과 격리 시험 디렉터리의 예약 장치명 검증을 강화했습니다.
- `0.2.1` 이하 버전 사용자는 `0.3.0` 이상 버전으로 업그레이드할 것을 권장합니다.

### 제거

- `commons-test`: 공개 API에서 저장소 내부 전용 시험 마커 어노테이션(`VeridgerCase`, `VeridgerKind`)을 제거했습니다(제품 비종속 아티팩트 유지를 위해 시험 전용 `org.veridger:ledger-test-adapter` 의존성으로 분리).

### 추가

- `commons-database`: `SqlTarget` 및 `SqlFragmentSink` 인터페이스를 추가했습니다(`DatabaseProduct`와 `ConnectedDialect`가 `SqlTarget`을 구현합니다).
- `commons-database`: `DdlSyntax`에 교차 DBMS 인덱스 DDL 및 문자열 함수 훅(`SortDirection`, `IndexColumn`, `IndexDefinition`, `IndexRef`, `createIndex`, `dropIndex(IndexRef)`, `escapesBackslashInStringLiterals`, `emitPosition`, `emitSubstring`, `emitOctetLength`)을 추가했습니다.
- `commons-database`: `SqlDialect`에 방언 방출 훅(`castBigintType`, `castVarcharType`, `castTimestampType`, `timestampLiteral`, `emitPagination`, `fromTableLockHint`, `trailingRowLockClause`, `supportsOrderByNullsOrdering`, `dummyFromTable`)을 추가했습니다.
- `commons-database`: `CREATE/DROP INDEX`, `SELECT`, `INSERT`, `UPDATE`, `DELETE`, ANSI 식·함수를 지원하고 벤더 전용 문법, 주석, 힌트, 다중 구문, 위치 매개변수(`?`), 백슬래시 문자열 리터럴을 거부하는 닫힌 ANSI SQL 컴파일러(`CommonSql`, `bind(Map)` 기반 엄격한 `:named` 매개변수 바인딩을 제공하는 `CompiledQuery`, `ConnectedDialect.compile`)를 추가했습니다.
- `commons-migration`: `SchemaMetadata(Connection, String, DdlSyntax)`, `public static SchemaMetadata.forCurrentSchema(Connection[, DdlSyntax])`, `SchemaMetadata.hasIndex(String, String)`을 추가했습니다.

### 바뀜

- `commons-database`: `Db2Ddl.position`과 `Db2Ddl.substring`이 `CODEUNITS32` 문자열 단위 절을 방출하고, `SqlServerDdl.emitOctetLength`·`emitSubstring`·`emitPosition`이 `VARCHAR`·`NVARCHAR`·바인드 파라미터·비-UTF-8 콜레이션을 모두 UTF-8 코드 포인트 단위로 정규화하며, `SqlServerDialect.castVarcharType`이 멀티바이트 절단 방지를 위해 `NVARCHAR(n)`을 방출하도록 변경했습니다.
- `commons-database`: `SqlDialect.validateIsoTimestamp`가 `0001`~`9999`년을 허용하고 `0000`년을 거부하도록 변경했습니다(MySQL/MariaDB `DATETIME` 최소 `1000`년 경계는 Javadoc에 명시).
- `commons-migration`: `SchemaMetadata`가 테이블 재구성 시 인덱스 DDL 생성을 `DdlSyntax.createIndex`에 위임하고 지원되지 않는 카탈로그 인덱스 정의에 대해 안전 실패(fail closed)하도록 변경했습니다. `ScriptTranslator`는 단순 `CREATE [UNIQUE] INDEX` 구문을 `DdlSyntax.createIndex`로 번역하며, `HistoryMigrator`는 스크립트 번역의 `IllegalArgumentException` 실패를 `MigrationException(MigrationCode.FAILED)`로 감싸고 `DdlSyntax`를 `SchemaMetadata`에 전달합니다.
- 문서: 지원하는 7개 데이터베이스 제품의 최소 지원 버전을 공개하고 영·한 문서의 문자 단위 계약을 일치시켰습니다.

## [0.2.1] - 2026-12-30

### 보안 강화

- `commons-database`: 지원하는 모든 DB 제품에서 JDBC URL 옵션 값 검증(인증서·키스토어·지갑 옵션의 로컬 경로 및 `file:` URL 제한, TLS 1.2/1.3 프로토콜 및 안전 암호 스위트 강제, 엄격한 인증서 호스트명 검증, 제어문자·퍼센트 인코딩 경로 검사)을 강화하고 `JdbcUrlPassword`의 직접 인증 시크릿 탐지 범위를 넓혔습니다.
- `commons-migration`: 메타데이터 열 기본값 검사를 방언 인식 허용 목록 검증기와 안전한 단일 인용 정규화로 전환하고, SQL 자료형 이름 검증을 강화했습니다.
- `commons-gradle`: JAR 서명 및 검증 시 자식 `jarsigner` JVM 로캘을 고정하고 충돌하는 JVM·로캘 환경변수를 정리했으며, 격리 테스트 폴더 경로의 예약 장치명 차단을 추가하고 릴리즈 워크플로의 스테이징 산출물 파일명 패턴을 유효한 Maven 산출물 조합으로 엄밀화했습니다.
- `0.2.0` 이하 버전 사용자는 `0.2.1` 이상 버전으로 업그레이드할 것을 권장합니다.

### 고침

- `commons-database`: `DatabaseConnectionConfig`에서 드라이버 미지원 옵션과 중복 데이터베이스 이름 별칭을 정리했으며, `EmptyTextAsNullDataSource`가 `CallableStatement`의 이름 기반 매개변수(`String parameterName`)도 위치 기반과 대칭으로 처리하도록 수정했습니다.
- `commons-migration`: `SchemaMetadata` SQL 자료형 검증이 다중 괄호 구간/타임스탬프 자료형, PostgreSQL 밑줄·배열 자료형, MySQL/MariaDB `ENUM`/`SET` 정의를 정상 수용하도록 보완했습니다.
- `commons-gradle`: `SignJarTask`의 `outputDirectory`가 입력 미서명 JAR와 같은 파일을 가리킬 때 원본 입력 JAR가 삭제·덮어쓰기되지 않도록 차단했고, JAR 서명·검증 파일 경로에서 분해형 유니코드 결합 문자(macOS NFD 경로 등)를 허용하도록 수정했습니다.
- `commons-spring` 및 `commons-server`: `CatalogMessageSource`의 초기 동시 로딩 중복을 `computeIfAbsent`로 제거했고, `AttemptLimiter`가 극단 `Instant`/`Duration` 입력에서도 내부 상태를 변경하기 전에 윈도우 만료 시각을 먼저 계산하도록 예외 안전성을 보강했습니다.

## [0.2.0] - 2026-12-30

### 보안 강화

- `commons-database`: 지원하는 모든 DB 제품에 대해 JDBC URL 검증, 제품별 연결 옵션 허용 목록, 자격 증명 마스킹 및 전송 보안 정책 강제를 강화했습니다.
- `commons-files`: 디렉터리 순회 시 심볼릭 링크·재분석 지점을 포함한 비일반 디렉터리 항목으로 진입하지 않도록 경계를 강화했습니다.
- `commons-crypto`: 비밀 봉인의 추가 인증 데이터(AAD) 경계 검증, AES-256 키·IV 길이 검증, 키 읽기 처리 및 링크 비추적 파일 권한 변경을 강화했습니다.
- `commons-process`: 비공개 임시 폴더·파일 권한 검증, 프로세스 시작 시각 비교 및 대소문자를 구분하지 않는 플랫폼의 환경 변수 처리를 강화했습니다.
- `commons-spring`: 메시지 카탈로그 로캘 처리에 엄격한 언어 코드 검증, 유계 캐싱 및 정규화 전 자릿수·스케일 상한 검사를 적용했습니다.
- `commons-server`: 서명 JAR의 아카이브 엔트리 검증, 단조 시계 기반 시도 제한기 퇴거 및 본문 버퍼링 전 HTTP 요청 프레이밍·Content-Type 검증을 강화했습니다.
- `commons-gradle`: 격리 테스트 폴더의 상위~리프 전 구간 경로 검증, JAR 서명 인자 검증, 서명 JAR 검증, 컴파일 경고·관리 버전 검사를 강화했으며, 릴리즈 워크플로에서 빌드와 패키지 발행 권한 경계를 분리하고 스테이징 산출물 허용 목록 검증을 적용했습니다.
- `commons-test`: Windows 정션 픽스처 생성과 PostgreSQL 시험 테이블 정리의 식별자 처리를 강화했습니다.
- `0.1.x` 사용자는 `0.2.0` 이상 버전으로 업그레이드할 것을 권장합니다.

### 제거

- `commons-gradle`: Sonar 배선 기능(`io.github.jaeseongs95.commons.sonar-wiring`, `SonarWiringPlugin`, `BuildLogicCoverageCheck`, `CheckBuildLogicCoverageTask`, `ModuleOutputs.TEST_CLASSES`, `ModuleOutputs.classes(...)`)과 LGPL-3.0 Sonar 의존성을 제거했습니다.
- `commons-test`: `PowerShellSession`과 관련 JUnit 런처 세션 리스너를 제거했습니다.
- `commons-crypto`: `LocalPrivateStorage`에서 특정 제품 전용 설치 수명주기 API(`LifecycleCheck`, `LifecycleObjects`, `lifecycleObjects(...)`, 실행 기록 도우미)를 제거했습니다.
- `commons-server`: 특정 제품 전용 프린시펄·범위 타입(`ViewScope`, `AuthenticatedPrincipal`, `ActivePrincipals`)을 제거했습니다.

### 바뀜

- `commons-database`:
  - `@NullMarked` 아래 `ContentColumnCodec`, `EncryptedRecords.open`/`columns`, `StoredValues.bind`, `TransactionMemo.get`, `DatabaseException.reasonOf`, `Utf8Size.Validator`, `SqlMerge`(`set`, `insertOnly`, `upsert`, `insertIfAbsent`, `updateParams`, `insertParams`)의 JSpecify `@Nullable` 계약을 정렬했고, `ColumnTypes`, `DdlSyntax`, `ConnectedDialect` 전반에 `@Untainted`를 적용했습니다.
  - 바인딩 기반 메타데이터 조회를 위해 매개변수화된 `DdlSyntax.columnDefaultsQuery()` 및 `DdlSyntax.identityNextValueQuery()` 오버로드를 추가했습니다.
  - `SqlMerge`와 `SqlStatement.orGroup`이 빈 식별자, 빈 키/값 목록, 음수 개수를 거부하며, `SqlDialect.rowLimitOffset`이 위치 매개변수(`?`)를 거부하고, `StoredValues.bind`가 `Enum`을 `Enum.name()`으로 바인딩합니다.
- `commons-json`:
  - `CanonicalJson.integrityToken(JsonNode, ...)`을 범용 `CanonicalJson.hmacSha256(ObjectNode, ..., String... excludedFields)`로 대체했습니다(이행: `ObjectNode`를 전달하고 제외할 필드명을 명시적으로 넘기세요).
  - `StrictJson`이 `DateTime` 타입의 암묵적 형변환도 거부하도록 강화했습니다.
- `commons-files`:
  - `BoundedText.fitting`/`ending`이 음수 `max`를 거부하고 `max == 0`에 `""`를 반환하며, `ResolvedWritePaths`가 내부 후보 키 집합을 깊은 복사하고, `PhysicalPathResolver.resolveCanonicalKey` 매개변수에 `@Nullable Path`를 표시했습니다.
  - `slf4j-api` 런타임 의존성을 제거했습니다(`FileLocks`는 `System.Logger` 사용).
- `commons-crypto`:
  - `SecretSealException.code()`(`String`)를 열거형 `SecretSealFailure`(`SECRET_KEY_UNAVAILABLE`, `SECRET_UNREADABLE`)를 반환하는 `SecretSealException.failure()`로 변경했습니다.
  - `SecretName`, `LocalFileSealer` `aadPrefix`, 추가 인증 데이터 항목이 `null`과 NUL 문자를 거부하며, `SegmentCipher`가 32바이트 AES-256 키를 강제하고 프레임 오버헤드보다 작은 `plainLength` 입력을 거부합니다.
- `commons-process`:
  - 정책 상한을 소비자가 주입하도록 인자화했습니다: `ProcessTree.KILL_GRACE`, `StreamOutput.HEAD_BYTES`/`TAIL_BYTES`, `ToolProcess` 고정 제한 시간을 제거하고 `ProcessTree.kill(Duration, ...)`, `ToolProcess.run(..., Duration killGrace)`, `ToolProcess.startStdio(..., Duration killGrace)`, `ProcessOutput.of(..., int headBytes, int tailBytes, ...)`에서 명시적 인자를 받도록 변경했습니다.
  - `ProcessWatch`가 `AutoCloseable`을 구현하고 원시 문자열 사유 상수를 `ProcessWatch.EndReason`·`ProcessWatch.BindFailed.Reason` 열거형으로 대체했습니다.
  - `ToolProcess.Finished.output`을 비-null 방어 복사로 변경하고, `ProcessOutput.Kept`가 비-null 배열과 총량 일관성을 검증하며, `EnvironmentNames.ignoresCase`가 `null` 반환 조회 함수를 허용합니다.
  - `commons-base` 의존성을 `api`에서 `implementation`으로 낮추고 로깅을 `System.Logger`로 통일해 `slf4j-api` 의존성을 제거했습니다.
- `commons-spring`:
  - `UtcTimestampColumns.instant`가 `@Nullable Instant`를 반환하고, `NoUrlPassword.Check.isValid`와 `AbsolutePath.Check.isValid` 매개변수에 `@Nullable`을 표시했습니다.
  - `UtcTimestampConversions`에 `@AutoConfiguration(before = DataJdbcRepositoriesAutoConfiguration.class)`를 선언했습니다.
- `commons-server`:
  - `AttemptLimiter` 생성자가 `maxKeys` 상한을 명시적으로 받고 양수 `allowed`·`window`를 검증합니다.
  - `AccessTokens.decoder`가 `SignatureAlgorithm`(및 선택적 분리 `issuer`/`audience`)을 받도록 변경했고, `AccessTokens.authentication`을 범용 해석기·팩터리 콜백으로 일반화했습니다.
  - `HeaderTimeoutHttpClient`가 JDK 25 `HttpClient` 생명주기 메서드(`close`, `shutdown`, `shutdownNow`, `awaitTermination`, `isTerminated`, `newWebSocketBuilder`)를 위임하고 양수 제한 시간을 검증합니다.
- `commons-migration`: `MigrationScript`가 양수 버전·비-null 컴포넌트와 바이트 방어 복사를 강제하고, `MigrationTarget`이 SQL 식별자 구문을 검증합니다.
- `commons-gradle`: `ModuleOutputs`가 안정 `Configuration` 타입을 반환하고, 플러그인과 빌드 스크립트 전반에서 `@Incubating` Gradle API 사용을 제거했으며, `JavaConventionsPlugin`이 이기종 멀티모듈 빌드를 위해 `<prefix>.coverage.modules`·`<prefix>.coverage.excludedModules`를 지원합니다.
- `commons-test`: `Overlap`, `TlsStandIn.Received`, `ChildJvm.Builder`, `ReversedContent`의 `@Nullable` 계약을 정렬하고 `TestSealer`를 `SecretSealFailure`에 맞췄습니다.

### 고침

- `commons-database`: `EmptyTextAsNullDataSource`의 임시 `Clob` 정리, 빈 `Reader` `NULL` 대칭 처리 및 `NClob`/3인자 `setObject` 처리를 수정하고, `JdbcUrlPassword` 권한부 경계와 Oracle 패턴 탐지를 고쳤으며, `EncryptedRecords`의 비공개 미암호화 레코드 접근, 방언별 멱등 `setNotNull`·빈 열 목록·인용 식별자 처리, `DatabaseClock` 트랜잭션 롤백 및 `DatabaseException` 역직렬화를 수정했습니다.
- `commons-migration`: `ScriptTranslator`의 SQL 리터럴·주석·ANSI `TIMESTAMP`(`WITH LOCAL TIME ZONE` 및 괄호 정밀도 포함) 리터럴 경계 처리를 수정하고, `SchemaMetadata`의 `NVARCHAR`/`NVARCHAR(MAX)`/`VARBINARY(n)` 매핑·메타데이터 검증과 `HistoryMigrator`의 지연 단일 패스 파라미터 바인딩 메타데이터 조회, 롤백 및 억제 예외 처리를 고쳤습니다.
- `commons-files`: `OwnerOnly.kindOf`의 깨진 링크 처리, `PathText.overlaps`의 루트 경로 판정, `PortableGlob` 범위 끝 문자 검증·이스케이프, `AtomicFiles` 원자적 교체와 루트 경로 방어, `CaseSensitivity.sameVolume`의 안전 실패 동작을 수정했습니다.
- `commons-process`: 현재 프로세스가 포함된 `ProcessTree.kill` 바쁜 대기 및 루트 보존 시 `ProcessTree.end` 동작을 수정하고, `ToolProcess`의 `deleteOnExit` 없는 임시 파일 정리와 멱등 `Stdio.close()`, `LogFile` 음수 제한, `StopDeadline` 스냅샷 경합, `ProcessOutput` 리더 해제를 고쳤습니다.
- `commons-spring` 및 `commons-server`: `CatalogMessageSource`의 비유한 수·`BigDecimal` 정규화·null 숫자 인자 처리를 수정하고, `BodyDeadline`이 공용 `ForkJoinPool`을 점유하지 않고 시간 초과를 조정하도록 고쳤습니다.
- `commons-gradle` 및 `commons-test`: `HeapLedgerPlugin` 소유자 명명과 Pitest 미니언 힙 계산, `HeapLedger`·`HeapReservationService`·`HeapBudget` 정리·오버플로·검증, `BusinessDbTests` 분할 태스크 레인 해석, `SessionQueries`의 MySQL 표 잠금 필터, `Overlap`·`AccessDenials`·`TestDatabase`·`ScarcePool`·`TlsStandIn` 정리 및 예외 처리, Gradle 테스트의 Windows 임시 폴더 정리를 수정했습니다.
- 빌드 및 문서 정비: 중복 `@NonNull`과 미사용 `jgit` 카탈로그 항목을 제거하고 `dev/test-db/compose.yaml` 헬스체크 형식을 정리했으며, `SECURITY.md`/`SECURITY.ko.md`와 `docs/README.md`/`docs/README.ko.md`를 추가하고 `LICENSE` LF 줄바꿈·Javadoc doclint 경고·빌드 스크립트 SPDX 머리말을 정비했습니다.

## [0.1.2] - 2026-12-29

### 보안 강화

- `commons-process`: 프로세스 요청 진단 출력과 검증 오류 메시지에서 환경 변수 값을 가려 로그나 예외 문구에 노출되지 않도록 보안 경계를 강화했습니다.
- `commons-server`: 서명된 JAR 검증 과정에서 단일 검증 검사를 통해 릴리즈 메타데이터를 읽도록 무결성 보장을 강화했습니다.
- `commons-server`: HTTP 요청 본문 크기 제한 검사가 전송 헤더 조합과 무관하게 일관되게 적용되도록 입력 경계를 강화했습니다.
- `0.1.0` 또는 `0.1.1` 사용자는 `0.1.2` 이상 버전으로 업그레이드할 것을 권장합니다.

### 고침

- `commons-server`: `BodyGuardFilter` 생성자가 `maxBodyBytes` 허용 범위(`0`~`Integer.MAX_VALUE - 9`)를 검사하고 범위 밖 값에 `IllegalArgumentException`을 던집니다.
- `commons-base`: `SecretValue.destroy()`, `reveal()`, `revealBytes()`, `equals(...)`의 동시 접근을 동기화해, 동시 읽기 시 항상 온전한 값을 돌려주거나 `IllegalStateException`을 던집니다.
- `commons-files`: `OwnerOnly.kindOf(...)`, `OwnerOnly.ownerOfNewFiles(...)`, `KernelPaths.physical(...)`가 상위 경로를 탐색하기 전에 상대 경로를 현재 작업 폴더 기준 절대 경로로 변환합니다.
- `commons-test`: `TestDatabase.createNamedDatabase(...)`가 MariaDB·MySQL 서버에 접속해 스키마를 만들 때 JDBC URL의 쿼리 매개변수(TLS 옵션 등)를 보존합니다.
- `commons-gradle`: `BuildLogicCoverageCheck`가 제외 패턴과 마찬가지로 Sonar 포함 패턴도 모듈 기준 폴더와 프로젝트 기준 폴더 모두에서 평가하며, `@NullMarked` 아래 `@Nullable` 어노테이션을 정리했습니다.
- `commons-process`: `ToolProcess.Request`와 `ToolProcess.startStdio(...)`의 환경 변수 맵을 `@NullMarked` 아래 `Map<String, @Nullable String>`으로 선언해 `null` 값이 변수를 제거하는 계약과 일치시켰습니다.

## [0.1.1] - 2026-12-29

### 고침

- Gradle 래퍼 스크립트를 실행 가능한 파일로 커밋해, 발행 워크플로가 Linux에서 빌드할 수 있다. 0.1.0 발행은 아무것도 올리기 전에 멈췄다. GitHub Packages에 처음 올라가는 버전은 0.1.1이고, 코드는 0.1.0과 같다.

## [0.1.0] - 2026-12-29

### 추가

- 하나의 버전으로 함께 발행하는 모듈 11개: `commons-base`, `commons-files`, `commons-crypto`, `commons-process`, `commons-json`, `commons-database`, `commons-migration`, `commons-spring`, `commons-server`, `commons-test`, `commons-gradle`. 모두 Spring Boot 4.1 위의 Java 25 라이브러리이고 Windows·Linux·macOS에서 같게 동작합니다.
- `commons-database`: PostgreSQL·Oracle·MySQL·MariaDB·SQL Server·Db2·H2의 SQL 방언(열 자료형, DDL, 행 제한, 행 잠금, upsert)과 연결 설정, 트랜잭션, 오류 번역, 암호화 열. Oracle에서는 긴 텍스트를 한 번에 바인딩해 글자가 갈라지지 않습니다.
- `commons-migration`: 연결된 DB 제품에 맞게 스크립트를 번역하는 이력 기반 마이그레이션. 실행자 둘이 함께 시작해도 스크립트는 한 번만 적용되고, DDL이 바로 커밋되는 제품에서는 중단된 스크립트를 이어서 실행합니다.
- `commons-test`: 자식 JVM, 파일 시스템 기능, 링크, Git 저장소, TLS 대역, 실제 시험 DB를 위한 시험 보조. 여섯 제품 모두에서 잠금 대기를 관찰할 수 있습니다.
- `commons-gradle`: 규약 플러그인. 커버리지(TestKit 빌드에서 실행된 플러그인 코드 포함), 시험 모음, 시험 DB 서버 여섯 종용 `databaseTest` 작업, 기계 전체 힙 장부, 변이 시험, 컴파일 경고·BOM 버전 검사, jar 서명을 제공합니다.
- `dev/test-db`: 시험 DB 서버 여섯 종의 이미지를 고정하고 loopback 주소에만 여는 Docker Compose 파일.
- 저장소 규칙: GitFlow 가지 전략, 서명 커밋, Apache-2.0 라이선스, `docs/RELEASING.ko.md`의 발행 절차.

[Unreleased]: https://github.com/jaeseongs95/jaeseongs95-commons/compare/v0.5.2...HEAD
[0.5.2]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.5.2
[0.5.1]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.5.1
[0.5.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.5.0
[0.4.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.4.0
[0.3.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.3.0
[0.2.1]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.2.1
[0.2.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.2.0
[0.1.2]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.2
[0.1.1]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.1
[0.1.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.0
