# jaeseongs95-commons (Java)

[English](README.md) | **한국어** · [저장소 루트](../README.ko.md)

`jaeseongs95-commons`의 독립 Java 25 / Gradle 9.9.4 / Spring Boot 4.1.4 루트입니다. Maven 좌표(`io.github.jaeseongs95.commons:commons-<영역>:<버전>`)와 Java 패키지 이름은 그대로 유지됩니다.

## 사전 요구사항

- JDK 25 (없으면 Gradle 툴체인이 내려받음)
- Docker 및 Compose 2.30+ (`databaseTest` 실행 시에만 필요)
- 시험 전용 `org.veridger:ledger-test-adapter` 해석용 GitHub Packages `read:packages` 자격증명(또는 `-PveridgerLocalRepository=<dir>` / `--init-script`); [docs/TESTING.ko.md](../docs/TESTING.ko.md) 참조

## 빠른 시작 (소비 프로젝트)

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
}
```

## 빌드 및 시험

Gradle 명령은 `java/` 폴더 안에서 실행합니다(IntelliJ IDEA 등 IDE에서는 `java/`를 Gradle 프로젝트 루트로 열거나 연결하세요).

```sh
cd java
./gradlew build
./gradlew testCodeCoverageReport
```

`databaseTest`를 실행하기 전에 저장소 루트에서 공용 시험 DB를 띄웁니다.

```sh
docker compose -f dev/test-db/compose.yaml up -d --wait
cd java && ./gradlew databaseTest
```

여섯 DBMS 서버별 명령은 [docs/TESTING.ko.md](../docs/TESTING.ko.md), Java 발행 절차(`.github/workflows/publish-java.yml`)는 [docs/RELEASING.ko.md](../docs/RELEASING.ko.md)를 보세요.

## 폴더 구성

- `settings.gradle.kts` — 모듈 목록(발행 모듈 11개 + `commons-e2e`)
- `build.gradle.kts` — 통합 JaCoCo 보고서(`testCodeCoverageReport`)
- `gradle.properties` — Java 전체 SemVer `version`과 `group`
- `gradle/libs.versions.toml` — Spring Boot BOM 밖의 의존성 버전
- `build-logic/` — 컨벤션 플러그인 `io.github.jaeseongs95.commons.library`
- `lombok.config` — 컴파일 전용 Lombok 설정
