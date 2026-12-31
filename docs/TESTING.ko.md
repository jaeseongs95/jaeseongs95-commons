# 시험

[English](TESTING.md) | **한국어** · [문서 목록](README.ko.md)

Docker Compose 명령은 저장소 최상위에서, Gradle 명령은 `java/` 폴더 안에서 실행한다. Windows에서는 `./gradlew` 대신 `.\gradlew.bat`을 쓴다. IDE(예: IntelliJ IDEA)에서 열 때는 `java/`를 Gradle 프로젝트 루트로 열거나 연결한다.

## 데이터베이스 서버가 필요 없는 시험

```sh
cd java
./gradlew build
```

`build`는 단위 시험을 돌린다. 데이터베이스가 필요한 단위 시험은 내장 H2를 쓴다. `database` 태그(`DatabaseTestsPlugin` / `databaseTests` 확장으로 구성)가 붙은 시험은 빠진다.

### 시험 의존성 자격증명

`cd java && ./gradlew build` 또는 시험 작업을 실행하면 시험 전용 의존성 `org.veridger:ledger-test-adapter`를 GitHub Packages에서 내려받는다(발행 산출물에는 포함되지 않는다). GitHub Packages는 공개 패키지에도 인증을 요구하므로 빌드 전에 다음 중 하나를 설정한다.

- **GitHub Packages (`read:packages` 권한 classic 토큰)**: 사용자 홈의 `~/.gradle/gradle.properties`에 `githubUser`/`githubToken`(또는 `GitHubPackagesUsername`/`GitHubPackagesPassword`)을 두거나, 환경변수 `GITHUB_ACTOR`/`GITHUB_TOKEN`을 설정한다. 토큰은 저장소에 넣지 않는다.
- **로컬 Maven 디렉터리**: `org.veridger:ledger-test-adapter`가 들어 있는 디렉터리를 `-PveridgerLocalRepository=<dir>`로 지정한다.
- **사용자 정의 Maven 저장소**: Gradle `--init-script`로 `org.veridger` 저장소를 등록한다.

위 설정이 없으면 불투명한 Maven Central 404 오류 대신 위 해결 방법을 안내하며 즉시 실패한다.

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

`database` 태그가 붙은 시험은 `databaseTest` 작업에서 여섯 데이터베이스 제품 가운데 하나에 대해 돈다. 시험 서버는 [`dev/test-db/compose.yaml`](../dev/test-db/compose.yaml)에 있으며 Compose 2.30 이상의 Docker가 필요하다. 서버는 `127.0.0.1`에만 열리고, `dev/test-db/*.pw`의 비밀번호는 공개 시험용 값이다.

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

### 시험 돌리기

속성 `commons.test.db.product`로 서버를 고른다. 주지 않으면 PostgreSQL에서 돈다. 빌드가 그 제품의 JDBC 드라이버를 내려받는다. 아래 명령은 `java/` 폴더 안에서 실행한다.

| 제품 | 명령 | 포트 |
|---|---|---|
| PostgreSQL 18 | `./gradlew databaseTest` | 55450 |
| Oracle Database 23ai Free | `./gradlew databaseTest -Pcommons.test.db.product=oracle` | 55451 |
| IBM Db2 (LUW) 12.1 Community | `./gradlew databaseTest -Pcommons.test.db.product=db2` | 55452 |
| SQL Server 2022 | `./gradlew databaseTest -Pcommons.test.db.product=sqlserver` | 55453 |
| MariaDB 11.8 LTS | `./gradlew databaseTest -Pcommons.test.db.product=mariadb` | 55454 |
| MySQL 8.4 LTS | `./gradlew databaseTest -Pcommons.test.db.product=mysql` | 55455 |

한 서버에는 `databaseTest`를 한 번에 하나만 돌린다. 시험이 그 데이터베이스 안의 것을 지우고 만든다.

다른 서버나 드라이버를 쓰려면 다른 설정만 준다: `-Pcommons.test.db.url=<JDBC URL>`, `-Pcommons.test.db.user=<계정>`, `-Pcommons.test.db.passwordFile=<첫 줄이 비밀번호인 파일>`, `-Pcommons.test.db.driverPath=<드라이버 jar 또는 폴더>`. 시험 데이터만 담는 계정과 데이터베이스를 쓴다.

서버가 응답하지 않으면 시험은 실패한다. 건너뛰지 않는다.

### 정리

```sh
docker compose -f dev/test-db/compose.yaml --profile dbms down -v
```

이 Compose 프로젝트의 컨테이너, 네트워크, 익명 볼륨을 지우며, 시험 데이터도 모두 사라진다.
