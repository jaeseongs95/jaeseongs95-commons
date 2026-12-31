# 변경 이력

이 저장소의 주요 변경을 기록합니다. 형식은 [Keep a Changelog 1.1.0](https://keepachangelog.com/ko/1.1.0/)을, 버전은 [Semantic Versioning 2.0.0](https://semver.org/lang/ko/)을 따릅니다.

[English](CHANGELOG.md) | **한국어**

## [Unreleased]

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
