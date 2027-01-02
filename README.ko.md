# jaeseongs95-commons

언어별 독립 루트로 구성한 범용 공통 프레임워크 모듈입니다. 모든 모듈은 Windows·Linux·macOS에서 같게 동작하고 쓰는 프로젝트를 알지 못합니다.

[English](README.md) | **한국어**

## 언어

| 폴더 | 생태계 | 상태 | 안내 |
|---|---|---|---|
| [`java/`](java/) | Java 25 / Spring Boot 4.1 (Gradle 9.9.4) | 운영 중 | [java/README.ko.md](java/README.ko.md) |
| [`node/`](node/) | TypeScript (React 19, Inertia 3), npm 패키지 `@jaeseongs95/commons-web` | 운영 중 | [node/README.ko.md](node/README.ko.md) |
| [`python/`](python/) | Python 3.11 이상, 패키지 `jaeseongs95-commons-repo` ([`shell/`](shell/)의 스크립트 포함) | 운영 중 | [python/README.ko.md](python/README.ko.md) |

각 언어 루트가 자기 빌드·시험·발행 설정을 직접 갖습니다. 저장소 루트에는 공통 규칙, 라이선스, 문서, 공용 시험 DB([`dev/test-db/`](dev/test-db/))만 둡니다.

## Java 모듈 (`java/`)

발행하는 모듈은 26개입니다. `java/` 아래로 옮긴 뒤에도 Maven 좌표(`io.github.jaeseongs95.commons:commons-<영역>:<버전>`)와 Java 패키지 이름은 바뀌지 않습니다.

| 아티팩트 | 하는 일 |
|---|---|
| `commons-base` | 로그에 새지 않는 비밀 값, 해시, 정규 JSON 글자, 시간 변환, 불변 값, 릴리스 버전, 보이는 글자, 웹 주소, JDBC URL 비밀번호, 안전한 실패 요약 |
| `commons-files` | 원자적 파일 게시, 소유자 전용 파일과 접근 정책, 경로 검사, 이식 가능한 경로와 glob, 대소문자·유니코드 정규화 탐침, 파일 잠금, 정렬 순회 |
| `commons-secure-files` | 소유자 전용·공유 파일과 폴더, 고정한 폴더, 접근 목록, 비공개 임시 폴더 |
| `commons-segment-store` | 암호화 파일의 덧붙이기 저장소 |
| `commons-crypto` | 저장 비밀 봉인(키 파일 기반 AES-GCM), 비밀 저장소, 조각 암호화, Ed25519와 compact JWS, SSH 서명과 서명 jar 검사 |
| `commons-process` | 기한·출력 상한이 있는 OS 도구 실행, 프로세스 트리, 프로세스 식별, 실행 파일 찾기 |
| `commons-json` | Jackson 3 매퍼: 공용, 엄격, 해시가 있는 정규 JSON, 불변 JSON |
| `commons-http` | 교환 하나의 기한, 상한이 있는 내려받기, 주소를 고정한 GET, 공개 주소 확인 |
| `commons-oauth` | 서블릿 컨테이너 밖의 PKCE 로그인, 토큰 캐시, 원격 키, 토큰 검증 |
| `commons-mcp` | Streamable HTTP 위의 MCP: 서버 전송, 도구 스키마, 인자 바인딩, 클라이언트 부품 |
| `commons-cli` | 명령줄 프로그램의 틀: 명령, 옵션, 메시지, 종료 코드 |
| `commons-resident` | 사용자 한 명을 위해 계속 도는 프로그램: 단일 실행, 로컬 연결, 설치한 사본, 로그인 때 시작 |
| `commons-install` | Windows와 Linux의 서비스 설치: 서비스 정의, 관리 파일, 백업, AOT 캐시, 상태 확인 |
| `commons-database` | Spring Data JDBC 위의 PostgreSQL·Oracle·MySQL·MariaDB·SQL Server·Db2·H2 SQL 방언 및 `SqlTarget` 추상화, 닫힌 ANSI SQL 컴파일러(`CommonSql`), 교차 DBMS 인덱스 DDL, 문장 조립, 검사한 연결, 고정한 드라이버, 트랜잭션, 동시 쓰기, 오류 번역, 암호화 열 |
| `commons-migration` | 연결된 DB 제품의 방언으로 번역하는 이력 기반 SQL 스크립트 마이그레이션 |
| `commons-spring` | 카탈로그 메시지, 검증 제약, 설정 파일 로더, 난수 생성 빈, 받아들이는 인코딩에 맞춘 리소스 |
| `commons-spring-database` | UTC 시간 변환기, insert 전용 저장소 조각, 보호 쓰기, 컬럼 타입 오버라이드 |
| `commons-server` | 서버 진입 부품: 시도 제한, 지연 예산, 저장 없는 challenge, 봉인한 티켓, JWT 해석, 보안 헤더, 본문 제한, loopback 바인딩, OAuth2 로그인 쿠키 |
| `commons-test` | JUnit 시험 보조: 자식 JVM과 프로세스, 메모리·결함 파일 시스템, 링크, Git 저장소, TLS·HTTP·OIDC 대역, 소프트웨어 패스키, 로그 수집 |
| `commons-test-database` | 시험마다 자기 데이터베이스, 잠금 대기, 겹치는 트랜잭션 |
| `commons-test-browser` | 헤드리스 Chrome, Chromium, Edge, Firefox |
| `commons-test-rules` | ArchUnit 규칙과 소스 규칙 |
| `commons-test-spring` | 서블릿과 Spring 애플리케이션의 시험 도구 |
| `commons-test-report` | JUnit XML과 커버리지 보고서 판독, 사례 하나의 결과 병합 |
| `commons-java-source` | 컴파일 없이 Java 소스 읽기: 선언과 시험 |
| `commons-gradle` | Gradle 플러그인: Java 규약, 시험 묶음, 컴파일 검사, 시험 격리, 모듈 하나와 전체의 커버리지, 시험 시간 요약, 서드파티 고지, 신뢰 규칙, 실행 클래스 경로, 기계 전체 힙 장부, 변이 시험, jar 서명, DB 시험 lane |

## 빠른 시작

모듈은 GitHub Packages로 제공합니다. GitHub Packages는 공개 패키지에도 로그인을 요구합니다(`read:packages` 권한 토큰).

```kotlin
// 쓰는 프로젝트의 settings.gradle.kts
dependencyResolutionManagement {
    repositories {
        maven {
            name = "jaeseongs95Commons"
            url = uri("https://maven.pkg.github.com/jaeseongs95/jaeseongs95-commons")
            credentials(PasswordCredentials::class) // 속성 jaeseongs95CommonsUsername, jaeseongs95CommonsPassword
            content { includeGroup("io.github.jaeseongs95.commons") }
        }
        mavenCentral()
    }
}
```

```kotlin
// 쓰는 프로젝트의 build.gradle.kts
dependencies {
    implementation("io.github.jaeseongs95.commons:commons-database:<버전>")
    testImplementation("io.github.jaeseongs95.commons:commons-test:<버전>")
    testImplementation("io.github.jaeseongs95.commons:commons-test-database:<버전>")
}
```

버전은 정확히 고정합니다. `-SNAPSHOT`이나 범위 버전은 쓰지 않습니다. Java 모듈을 소스에서 빌드할 때는 `java/` 폴더 안에서 실행합니다(JDK 25가 없으면 Gradle이 내려받습니다).

```sh
cd java
./gradlew build
```

시험 실행 시 시험 전용 의존성 `org.veridger:ledger-test-adapter`를 GitHub Packages에서 받으므로 `read:packages` 권한 토큰(사용자 홈 `gradle.properties`의 `githubUser`/`githubToken` 또는 `GitHubPackagesUsername`/`GitHubPackagesPassword`, 혹은 `GITHUB_ACTOR`/`GITHUB_TOKEN` 환경변수)을 설정하거나 `-PveridgerLocalRepository=<dir>` 또는 `--init-script`로 저장소를 지정하세요. 자세한 내용은 [docs/TESTING.ko.md](docs/TESTING.ko.md)를 보세요.

## TypeScript 패키지 (`node/`)

`@jaeseongs95/commons-web`은 React와 Inertia 애플리케이션의 화면 부품을 담습니다. GitHub Packages로 발행하며, GitHub Packages는 공개 패키지에도 로그인을 요구합니다(사용자 `~/.npmrc`의 `read:packages` 토큰). 프로젝트의 `.npmrc`에 `@jaeseongs95:registry=https://npm.pkg.github.com`을 두고 `npm install --save-exact @jaeseongs95/commons-web`을 실행합니다. 진입점과 빌드·시험 명령은 [node/README.ko.md](node/README.ko.md)를 보세요.

## 지원 데이터베이스

| DBMS | 최소 지원 버전 | 시험 서버 (`dev/test-db/compose.yaml`) |
|---|---|---|
| PostgreSQL | 15+ | PostgreSQL 18 |
| Oracle | 12.2+ (Oracle 12.2 문법 계약; 23ai Free 및 12.2 문법 격리 시험으로 검증) | Oracle Database 23ai Free |
| MySQL | 8.0+ | MySQL 8.4 LTS |
| MariaDB | 10.11 LTS+ | MariaDB 11.8 LTS |
| SQL Server | 2019+ (UTF-8 콜레이션 권장; 비-UTF-8 컬럼에서도 `CommonSql`·`DdlSyntax` 문자 연산은 UTF-8 코드 포인트 단위로 정규화) | SQL Server 2022 |
| IBM Db2 (LUW) | 11.5+ | Db2 12.1 Community |
| H2 | 2.2+ | H2 2.x (Spring Boot BOM) |

`commons-database` 주요 계약:

- **`SqlTarget` 확장성**: `SqlTarget`(`dialect()`, `columnTypes()`, `ddl()`, `overrideKey()`)으로 향후 데이터베이스 대상을 컴파일러·이미터 핵심 코드 수정 없이 쿼리 컴파일러(`CommonSql`), 인덱스 DDL(`DdlSyntax`), `SchemaMetadata(Connection, String, DdlSyntax)` / `forCurrentSchema(Connection, DdlSyntax)`, `HistoryMigrator`(`MigrationOptions.withTarget` 및 `ConfiguredColumnTypes`), 적합성 시험에 연결할 수 있습니다. 내장 연결 자동 판별은 기존 `DatabaseProduct`를 계속 사용합니다.
- **닫힌 ANSI SQL 컴파일러**: `CommonSql.compile` / `ConnectedDialect.compile`(`CompiledQuery`)은 닫힌 ANSI SQL 부분집합(ANSI `DATE 'YYYY-MM-DD'` 리터럴 및 `SMALLINT`·`INTEGER`·`DECIMAL(p, s)`·`BIGINT`·`VARCHAR(n)`·`DATE`·`TIMESTAMP`로의 `CAST` 포함)만 수용하며 벤더 전용 함수·힌트·문법을 제외합니다. 비-ANSI 변환은 애플리케이션 계층(Java)에서 수행합니다.
- **교차 DBMS 인덱스 DDL**: `DdlSyntax`가 `IndexDefinition`, `IndexColumn`, `SortDirection`, `IndexRef`, `createIndex`, `dropIndex(IndexRef)`를 제공합니다. `UNIQUE` 인덱스는 `NOT NULL` 열에만 약속합니다.
- **문자 단위 계약**: `OCTET_LENGTH`는 비-LOB 문자 식(`CLOB`/`clobType` 제외 — `Utf8Size` 사용)에서 SQL Server의 비-UTF-8 콜레이션을 포함해 7개 엔진 모두 동일한 UTF-8 바이트 길이를 보장합니다. `SUBSTRING`/`POSITION`은 BMP 문자에서 7개 엔진 모두 일치합니다. 보충 문자(예: 이모지)는 `varcharType(...)`, `nvarcharType(...)`, 리터럴, `:named` 파라미터 모두에서 서버 엔진 6종이 유니코드 코드 포인트 단위로 일치하고 H2만 UTF-16 코드 단위로 동작하므로, H2도 대상으로 하는 보충 문자 자르기·위치 탐색은 Java의 `String.codePoints()`로 처리합니다.
- **트랜잭션 및 다중 데이터소스 구성**: `DatabaseTransactionConfiguration`은 `proxyTargetClass`를 강제하지 않고 기본 `DataSource` 위에 `transactionManager`, `databaseJdbcClient`, `databaseErrorTranslationAdvisor`(선택적 `AdvisedPackages`, 미등록 시 `AdvisedPackages.EMPTY`), `databaseTransactionBinding` 빈을 등록합니다. 검사 예외를 포함한 모든 예외에서 트랜잭션을 롤백합니다. 여러 데이터소스를 쓰는 애플리케이션은 `DatabaseTransactionSupport` 정적 팩토리로 각각 직접 구성할 수 있습니다.

### 표준 컬럼 타입과 물리 상한

`ColumnTypes`는 13종의 이식 가능한 SQL 타입(및 `booleanLiteral`, `identityClause`)을 정의합니다. Oracle 12.2+에 네이티브 SQL `TIME` 타입이 없어 `TIME`은 의도적으로 제외했습니다. 프레임워크는 구조적 범위(`length >= 1`, `precision >= 1`, `0 <= scale <= precision`)만 검증하며 물리적 엔진 상한은 대상 DBMS나 사용자 오버라이드가 담당합니다.

| 메서드 | PostgreSQL 15+ | Oracle 12.2+ | MySQL 8.0+ | MariaDB 10.11+ | SQL Server 2019+ | IBM Db2 11.5+ | H2 2.2+ |
|---|---|---|---|---|---|---|---|
| `booleanType()` | `BOOLEAN` | `NUMBER(1)` | `BOOLEAN` | `BOOLEAN` | `BIT` | `BOOLEAN` | `BOOLEAN` |
| `smallintType()` | `SMALLINT` | `NUMBER(5)` | `SMALLINT` | `SMALLINT` | `SMALLINT` | `SMALLINT` | `SMALLINT` |
| `integerType()` | `INTEGER` | `NUMBER(10)` | `INTEGER` | `INTEGER` | `INT` | `INTEGER` | `INTEGER` |
| `bigintType()` | `BIGINT` | `NUMBER(19)` | `BIGINT` | `BIGINT` | `BIGINT` | `BIGINT` | `BIGINT` |
| `decimalType(p, s)` | `DECIMAL(p, s)` (p: 1..1,000; 무인자 `NUMERIC`: 정수 131,072자리) | `NUMBER(p, s)` (p: 1..38) | `DECIMAL(p, s)` (p: 1..65, s: 0..30) | `DECIMAL(p, s)` (p: 1..65, s: 0..38) | `DECIMAL(p, s)` (p: 1..38) | `DECIMAL(p, s)` (p: 1..31) | `DECIMAL(p, s)` (p: 최대 100,000) |
| `charType(n)` | `CHAR(n)` (10,485,760자) | `CHAR(n CHAR)` (2,000바이트) | `CHAR(n)` (255자) | `CHAR(n)` (255자) | `CHAR(n)` (8,000바이트) | `CHAR(n)` (255 OCTETS) | `CHAR(n)` (UTF-16) |
| `varcharType(n)` | `VARCHAR(n)` (10,485,760자) | `VARCHAR2(n CHAR)` (4,000바이트, EXTENDED 32,767) | `VARCHAR(n)` (행 65,535B, `utf8mb4` 약 16,383자) | `VARCHAR(n)` (행 65,535B, `utf8mb4` 약 16,383자) | `VARCHAR(n)` (8,000바이트) | `VARCHAR(n CODEUNITS32)` (8,168) | `VARCHAR(n)` (UTF-16) |
| `nvarcharType(n)` | `VARCHAR(n)` | `VARCHAR2(n CHAR)` | `VARCHAR(n)` (`utf8mb4`) | `VARCHAR(n)` (`utf8mb4`) | `NVARCHAR(n)` (4,000 UTF-16) | `VARCHAR(n CODEUNITS32)` (8,168) | `VARCHAR(n)` (UTF-16) |
| `clobType()` | `TEXT` (약 1 GB) | `CLOB` | `LONGTEXT` (약 4 GB) | `LONGTEXT` (약 4 GB) | `NVARCHAR(MAX)` (약 2 GB) | `CLOB(2147483647)` | `CHARACTER LARGE OBJECT(2147483647)` |
| `dateType()` | `DATE` | `DATE` (시각 포함) | `DATE` (1000..9999) | `DATE` (1000..9999) | `DATE` (0001..9999) | `DATE` | `DATE` |
| `timestampType()` | `TIMESTAMP` | `TIMESTAMP` | `DATETIME(3)` (1000..9999) | `DATETIME(3)` (1000..9999) | `DATETIME2(3)` | `TIMESTAMP` | `TIMESTAMP` |
| `varbinaryType(n)` | `BYTEA` (약 1 GB) | `RAW(n)` (2,000바이트, EXTENDED 32,767) | `VARBINARY(n)` (행 65,535B) | `VARBINARY(n)` (행 65,535B) | `VARBINARY(n)` (8,000바이트) | `VARBINARY(n)` (32,672바이트) | `VARBINARY(n)` |
| `blobType()` | `BYTEA` (약 1 GB) | `BLOB` | `LONGBLOB` (약 4 GB) | `LONGBLOB` (약 4 GB) | `VARBINARY(MAX)` (약 2 GB) | `BLOB(2147483647)` | `BINARY LARGE OBJECT(2147483647)` |

### YAML 컬럼 타입 오버라이드 (`commons-spring-database`)

`commons-spring-database`가 클래스패스에 있으면 `CommonsDatabaseTypesAutoConfiguration`이 `commons.database.types.*` 설정을 검증된 `ColumnTypeOverrides` 빈으로 바인딩합니다(제품별 항목이 `defaults`를 덮어쓰고, `defaults`가 기본 매핑을 덮어씁니다).

```yaml
commons:
  database:
    types:
      defaults:
        decimal: "NUMERIC({precision}, {scale})"
      products:
        postgresql:
          varchar: "CHARACTER VARYING({length})"
          clob: "TEXT"
```

템플릿은 엄격한 SQL 타입 문법 허용 목록(`ColumnTypeTemplates`)으로 기동 시 즉시 검증되며, 허용되지 않는 키워드·구두점·주석·자리표시자를 거부할 때 거부된 원문을 오류 메시지에 되풀이하지 않습니다.

## 문서

Java 안내([java/README.ko.md](java/README.ko.md)), TypeScript 패키지([node/README.ko.md](node/README.ko.md)), Python 도구([python/README.ko.md](python/README.ko.md)), 시험 방법([docs/TESTING.ko.md](docs/TESTING.ko.md)), 발행 절차([docs/RELEASING.ko.md](docs/RELEASING.ko.md)), 새 언어 추가([docs/ADDING_A_LANGUAGE.ko.md](docs/ADDING_A_LANGUAGE.ko.md))는 [docs/README.ko.md](docs/README.ko.md)를 보세요.

## 버전

각 언어 루트가 자기 모듈들의 단일 버전을 쓰며 [SemVer(Semantic Versioning)](https://semver.org/)를 따릅니다. [docs/RELEASING.ko.md](docs/RELEASING.ko.md)를 보세요.

## 보안

보안 취약점 비공개 제보 절차는 [SECURITY.ko.md](SECURITY.ko.md)를 보세요.

## 기여

외부 기여는 받지 않습니다. 결함 제보는 받습니다. [CONTRIBUTING.ko.md](CONTRIBUTING.ko.md)를 보세요.

## 라이선스

[Apache License 2.0](LICENSE)
