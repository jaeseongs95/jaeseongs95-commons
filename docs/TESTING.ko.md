# 시험

[English](TESTING.md) | **한국어** · [문서 목록](README.ko.md)

Docker Compose 명령은 저장소 최상위에서, Gradle 명령은 `java/` 폴더 안에서 실행한다. Windows에서는 `./gradlew` 대신 `.\gradlew.bat`을 쓴다. IDE(예: IntelliJ IDEA)에서 열 때는 `java/`를 Gradle 프로젝트 루트로 열거나 연결한다.

## 데이터베이스 서버가 필요 없는 시험

```sh
cd java
./gradlew build
```

`build`는 단위 시험을 돌린다. 데이터베이스가 필요한 단위 시험은 내장 H2를 쓴다. `database` 태그(`DatabaseTestsPlugin` / `databaseTests` 확장으로 구성)가 붙은 시험과 `browser` 태그가 붙은 시험은 빠진다.

### 브라우저 시험

`-Pcommons.test.browser`를 주면 `browser` 태그 시험도 돈다. 기계에 브라우저가 있어야 한다.

### 무작위 차례, 시간대, 인코딩

시험 클래스와 메서드는 무작위 차례로 돈다. 다른 시험에 기대는 시험이 어떤 실행에서는 실패하게 하기 위해서다. 실행마다 시작할 때와 실패한 뒤에 씨앗을 출력한다. `-Pcommons.test.seed=N`으로 같은 차례를 다시 돌린다.

시험 JVM은 UTC 시간대와 UTF-8을 쓴다. `GITHUB_TOKEN`, `GH_TOKEN`, Actions 실행 토큰은 받지 않는다.

### 시험 의존성 자격증명

`cd java && ./gradlew build` 또는 시험 작업을 실행하면 시험 전용 의존성 `org.veridger:ledger-test-adapter`를 GitHub Packages에서 내려받는다(발행 산출물에는 포함되지 않는다). GitHub Packages는 공개 패키지에도 인증을 요구하므로 빌드 전에 다음 중 하나를 설정한다.

- **GitHub Packages (`read:packages` 권한 classic 토큰)**: 사용자 홈의 `~/.gradle/gradle.properties`에 `githubUser`/`githubToken`(또는 `GitHubPackagesUsername`/`GitHubPackagesPassword`)을 두거나, 환경변수 `GITHUB_ACTOR`/`GITHUB_TOKEN`을 설정한다. 토큰은 저장소에 넣지 않는다.
- **로컬 Maven 디렉터리**: `org.veridger:ledger-test-adapter`가 들어 있는 디렉터리를 `-PveridgerLocalRepository=<dir>`로 지정한다.
- **사용자 정의 Maven 저장소**: Gradle `--init-script`로 `org.veridger` 저장소를 등록한다.

위 설정이 없으면 불투명한 Maven Central 404 오류 대신 위 해결 방법을 안내하며 즉시 실패한다.

## 커버리지

```sh
cd java
./gradlew test jacocoAggregateReport
```

`jacocoAggregateReport`(`coverage-aggregate` 플러그인)는 모든 모듈의 커버리지를 합쳐 `java/build/reports/jacoco/jacocoAggregateReport`에 XML과 HTML로 씁니다. 시험을 시작하지 않고 앞서 돈 시험 작업의 데이터를 읽으므로, 데이터베이스 시험까지 세려면 먼저 `databaseTest`를 돌립니다. `commons-e2e`는 뺍니다.

## 소비자 빌드

`./gradlew :commons-e2e:test`는 모든 모듈을 `java/commons-e2e/build/e2e-repository`에 발행하고 `commons-e2e/src/test/resources/consumer`의 프로그램을 그 산출물만으로 빌드합니다. 새로 발행하는 모듈에는 여기에 소비자가 있어야 합니다.

## 지원 데이터베이스 버전

| DBMS | 최소 지원 버전 | 시험 서버 (`dev/test-db/compose.yaml`) |
|---|---|---|
| PostgreSQL | 15+ | PostgreSQL 18 |
| Oracle | 12.2+ (Oracle 12.2 문법 계약; 23ai Free 및 12.2 문법 격리 시험으로 검증) | Oracle Database 23ai Free |
| MySQL | 8.0+ | MySQL 8.4 LTS |
| MariaDB | 10.11 LTS+ | MariaDB 11.8 LTS |
| SQL Server | 2019+ (UTF-8 콜레이션 권장; 비-UTF-8 컬럼에서도 `CommonSql`·`DdlSyntax` 문자 연산은 UTF-8 코드 포인트 단위로 정규화) | SQL Server 2022 |
| IBM Db2 (LUW) | 11.5+ | Db2 12.1 Community |
| H2 | 2.2+ | H2 2.x (Spring Boot BOM) |

## 데이터베이스 시험

`database` 태그가 붙은 시험은 `databaseTest` 작업에서 일곱 데이터베이스 제품(데이터베이스 서버 여섯 개와 메모리 H2) 가운데 하나에 대해 돈다. 시험 서버는 [`dev/test-db/compose.yaml`](../dev/test-db/compose.yaml)에 있으며 Compose 2.30 이상의 Docker가 필요하다. 서버는 `127.0.0.1`에만 열리고, `dev/test-db/*.pw`의 비밀번호는 공개 시험용 값이다.

### 시험 서버 띄우기

PostgreSQL은 기본으로 뜬다.

```sh
docker compose -f dev/test-db/compose.yaml up -d --wait
```

다른 제품은 `dbms` 프로필에 있다. 필요한 것만 이름으로 띄우거나 여섯 개를 모두 띄운다.

```sh
docker compose -f dev/test-db/compose.yaml up -d --wait mysql
docker compose -f dev/test-db/compose.yaml --profile dbms up -d --wait
```

처음에는 이미지를 내려받는다. Oracle과 Db2는 정상(healthy) 상태가 되기까지 몇 분 걸린다. Db2 컨테이너는 특권(privileged) 컨테이너다.

계정과 권한은 빈 데이터 폴더에서 한 번만 만든다. `dev/test-db`의 스크립트가 바뀐 뒤에는 [정리](#정리)의 명령으로 이전 서버를 지우고 다시 띄운다.

### 시험 돌리기

속성 `commons.test.dbms`로 제품을 고른다. 주지 않으면 PostgreSQL에서 돈다. H2는 시험 JVM 안에서 돌며 서버가 필요 없다. 빌드가 그 제품의 JDBC 드라이버를 내려받는다. 기본값은 `java/gradle.properties`에 있다. 아래 명령은 `java/` 폴더 안에서 실행한다.

| 제품 | 명령 | 포트 |
|---|---|---|
| PostgreSQL 18 | `./gradlew databaseTest` | 55450 |
| Oracle Database 23ai Free | `./gradlew databaseTest -Pcommons.test.dbms=oracle` | 55451 |
| IBM Db2 (LUW) 12.1 Community | `./gradlew databaseTest -Pcommons.test.dbms=db2` | 55452 |
| SQL Server 2022 | `./gradlew databaseTest -Pcommons.test.dbms=sqlserver` | 55453 |
| MariaDB 11.8 LTS | `./gradlew databaseTest -Pcommons.test.dbms=mariadb` | 55454 |
| MySQL 8.4 LTS | `./gradlew databaseTest -Pcommons.test.dbms=mysql` | 55455 |
| H2 2.x | `./gradlew databaseTest -Pcommons.test.dbms=h2` | 없음 |

어떤 제품에서 확인할 것이 없는 시험은 이유를 적은 `@EnabledOnDatabase`나 `@DisabledOnDatabase`를 달며, 그 제품에서는 비활성으로 보고된다. H2에서는 다른 트랜잭션이 넣고 커밋하지 않은 키를 두고 쓰는 쪽이 기다리는 것을 보는 시험이 여기에 든다. H2는 그런 문장을 그 트랜잭션을 기다리지 않고 다시 시도하므로 `LockWaits`와 `Overlap`에 대기가 보이지 않는다.

다른 데이터베이스를 쓰려면:

- 기본 PostgreSQL 대신: `-Pcommons.test.database.url=<JDBC URL>`, `.user=<계정>`, `.passwordFile=<첫 줄이 비밀번호인 파일>` 셋을 모두 준다. 드라이버를 바꾸려면 `-Pcommons.test.database.driverPath=<드라이버 jar 또는 폴더>`.
- 어떤 제품의 서버 대신: `-Pcommons.test.dbms=<제품>`에 `-Pcommons.test.dbms.url`, `.user`, `.passwordFile`, `.driverPath`를 준다.

시험 데이터만 담는 계정과 데이터베이스를 쓴다. 시험이 그 안의 것을 지우고 만든다. 서버가 응답하지 않으면 시험은 실패한다. 건너뛰지 않는다.

### 데이터베이스 임대

시험마다 `DatabaseLease`(`commons-test-database`)를 받는다. 그 시험만 읽고 쓰는 데이터베이스 하나다.

- PostgreSQL에서 데이터베이스를 만들 수 있는 계정(`CREATEDB`)이면 임대는 마이그레이션한 템플릿의 복제이며, 시험이 나란히 돈다.
- MariaDB, MySQL, SQL Server에서 `leasesNewDatabases()`가 `true`인 프로필은, 계정이 데이터베이스를 만들 수 있으면 임대마다 새 데이터베이스를 받는다.
- H2(`jdbc:h2:mem:`)에서는 임대마다 새 메모리 데이터베이스이며, 임대를 닫으면 사라진다. 시험 설정에 암호 파일과 드라이버 경로가 없어도 된다.
- 그 밖에는 설정한 데이터베이스를 한 번에 한 시험에 빌려준다(JVM 사이에서도). 시험마다 비우고 다시 마이그레이션한다.
- `application()`은 설정이 권한이 적은 계정을 지정한 때(`.applicationUser`, `.applicationPasswordFile`)의 그 계정 풀이다. PostgreSQL 시험 서버에 그런 계정이 있다.
- 임대의 풀은 auto-commit이 꺼져 있어 커밋 없는 쓰기는 사라진다.
- `-Pcommons.test.database.connections=<수>`로 시험 JVM의 모든 임대가 잡는 연결 수를 제한한다.

### 정리

```sh
docker compose -f dev/test-db/compose.yaml --profile dbms down -v
```

이 Compose 프로젝트의 컨테이너, 네트워크, 익명 볼륨을 지우며, 시험 데이터도 모두 사라진다.

## TypeScript 패키지 (`node/`)

Node.js 24 이상과, 사용자 `~/.npmrc`의 `read:packages` 토큰(`//npm.pkg.github.com/:_authToken=<token>`)이 필요하다. `node/` 안에서 실행한다.

```sh
npm ci
npm run lint
npm run typecheck
npm test
npm run e2e
```

`npm test`는 파일과 시험을 무작위 차례로 돌리는 Vitest다. 씨앗을 출력하며 `COMMONS_TEST_SEED=<씨앗>`이면 같은 차례를 다시 돈다. `npm run e2e`는 패키지를 빌드하고 pack해 `node/e2e/consumer`의 애플리케이션에 압축본을 설치한 뒤 그 애플리케이션을 빌드한다. 다른 라이브러리는 공개 npm 레지스트리에서 설치한다.

## Python 패키지 (`python/`)

Python 3.11 이상과 Git, Bash가 필요하다. `python/` 안에서 실행한다.

```sh
python -m pip install --require-hashes -r requirements-dev.txt
python -B -m pytest
```

시험은 무작위 차례로 돈다. 씨앗을 출력하며 `COMMONS_TEST_SEED=<씨앗>`이면 같은 차례를 다시 돈다. `shell/`의 스크립트와 이 루트의 워크플로·action도 시험하고, 시험 하나는 wheel을 빌드해 해시로 설치한다.

## 풀 리퀘스트 검증

워크플로 `.github/workflows/ci.yml`은 `develop`과 `main`으로 가는 풀 리퀘스트와 수동 요청에서 돈다. Ubuntu와 Windows에서 브라우저 시험까지 빌드·시험하고, 일곱 데이터베이스 제품마다 `databaseTest`를 돌린다. 시험 보고서는 artifact로 남긴다.

워크플로 `.github/workflows/ci-node.yml`도 같은 때에 돈다. Ubuntu와 Windows에서 `node/`를 lint·타입 검사·시험하고 `npm run e2e`를 돌린다.

워크플로 `.github/workflows/ci-python.yml`도 같은 때에 돈다. Ubuntu와 Windows에서 Python 3.11과 3.14로 `python/`을 시험한다.
