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
    testImplementation("io.github.jaeseongs95.commons:commons-test-database:<버전>")
}
```

## Gradle 플러그인 (`commons-gradle`)

플러그인 id는 `io.github.jaeseongs95.commons.<name>`입니다. 같은 GitHub Packages 저장소를 `pluginManagement`에 선언하고 같은 자격증명으로 받습니다.

```kotlin
// 쓰는 프로젝트의 settings.gradle.kts
pluginManagement {
    repositories {
        maven {
            name = "jaeseongs95Commons"
            url = uri("https://maven.pkg.github.com/jaeseongs95/jaeseongs95-commons")
            credentials(PasswordCredentials::class)
        }
        gradlePluginPortal()
    }
}
```

```kotlin
// 모듈의 build.gradle.kts
plugins {
    `java-library`
    id("io.github.jaeseongs95.commons.java-conventions") version "<버전>"
}
```

`<prefix>`는 빌드의 Gradle 속성 `commons.propertyPrefix`이며 기본값은 `commons`입니다.

| 플러그인 | 하는 일 | 설정 |
|---|---|---|
| `java-conventions` | 툴체인, BOM, 컴파일 옵션, 시험 JVM 설정. `heap-ledger`, `requested-poms`, `test-isolation`, `coverage`, `compiler-checks`를 적용 | `<prefix>.java.*`, `<prefix>.test.timeZone`, `<prefix>.test.seed`, `<prefix>.test.concurrentClasses` |
| `test-conventions` | Java를 직접 설정하는 빌드를 위한 시험 설정만: JUnit 플랫폼, 무작위 차례, 시간대, 인코딩, 시험 요약 | `testSuites` 확장, `<prefix>.test.*` |
| `test-isolation` | `Test` 작업마다 자기 home과 임시 폴더, 파이프라인 토큰 제거, 결과 캐시 없음 | `testSuites` 확장, `<prefix>.test.withheldEnvironment` |
| `compiler-checks` | `check`에 `checkManagedVersions`와 `checkCompilerWarnings` | |
| `coverage` | 모듈의 JaCoCo 데이터, 다른 모듈의 보고서와 공유 | `<prefix>.coverage.modules`, `<prefix>.coverage.excludedModules` |
| `coverage-aggregate` | 모든 모듈의 커버리지를 합친 보고서 `jacocoAggregateReport`. 시험을 시작하지 않음 | `<prefix>.coverage.modules`, `<prefix>.coverage.excludedModules`, `coverageAggregate.executionData` |
| `test-time-summary` | `testTimeSummary`가 `build/reports/test-times/summary.txt`를 씀 | |
| `third-party-notices` | `check`에 `checkThirdPartyNotices` | `<prefix>.notices.license`, `.file`, `.ownGroups` |
| `trusted-artifacts` | `check`에 `verifyTrustedArtifactsOffClasspath`. `gradle/verification-metadata.xml` 필요 | |
| `runtime-classpath` | `check`에 `verifyRuntimeClasspath` | `<prefix>.runtimeClasspath.forbidden`, `.allowed`, `.forbiddenProjects` |
| `requested-poms` | `check`에 `verifyRequestedPoms` | |
| `heap-ledger`, `heap-ledger-guard` | 한 기계의 빌드에 메모리 상한 하나. 기본은 꺼짐 | `<prefix>.heap.ledger`, `<prefix>.build.heapLimitMiB` |
| `database-tests` | `test`와 `databaseTest` 작업. `databaseTests` 확장 참고 | `<prefix>.test.database.*`, `<prefix>.test.dbms.*` |
| `mutation-testing` | PIT. `pitest`를 요청하거나 `-Ppitest=true`를 줄 때만. `id("info.solidsoft.pitest") version "..." apply false`를 직접 추가 | `mutationTesting` 확장, `<prefix>.pitest.classes`, `<prefix>.pitest.excludedTags` |
| `script-assembly` | `assembleScripts`가 빌드의 모든 `AssembleScriptTask`를 돌려, 틀과 공용 조각으로 sh·cmd 설치 스크립트를 씀. `build`와 `check`에는 들지 않음 | `AssembleScriptTask` 속성 |

`testSuites.suite("integrationTest")`는 소스 집합 `src/integrationTest`와 `check`에 드는 작업을 가진 묶음을 더합니다. `testSuites.split("test", "slowTest", "slow") { }`는 `test` 묶음에서 `slow` 태그가 붙은 시험을 따로 작업으로 돌립니다. 블록의 `alone()`은 그 작업이 다른 작업과 함께 돌지 않게 합니다. `-P<prefix>.test.forks`는 작업의 시험 JVM 수를 정합니다.

## 빌드 및 시험

Gradle 명령은 `java/` 폴더 안에서 실행합니다(IntelliJ IDEA 등 IDE에서는 `java/`를 Gradle 프로젝트 루트로 열거나 연결하세요).

```sh
cd java
./gradlew build
./gradlew test jacocoAggregateReport
```

`databaseTest`를 실행하기 전에 저장소 루트에서 공용 시험 DB를 띄웁니다.

```sh
docker compose -f dev/test-db/compose.yaml up -d --wait
cd java && ./gradlew databaseTest
```

시험은 무작위 차례로 돕니다. 씨앗이 출력되며 `-Pcommons.test.seed=N`으로 같은 차례를 다시 돌립니다. 브라우저 시험은 `-Pcommons.test.browser`를 줄 때만 돕니다.

여섯 DBMS 서버별 명령은 [docs/TESTING.ko.md](../docs/TESTING.ko.md), Java 발행 절차(`.github/workflows/publish-java.yml`)는 [docs/RELEASING.ko.md](../docs/RELEASING.ko.md)를 보세요.

## 폴더 구성

- `settings.gradle.kts` — 모듈 목록(발행 모듈 26개 + `commons-e2e`)
- `build.gradle.kts` — 통합 JaCoCo 보고서(`jacocoAggregateReport`, 플러그인 `coverage-aggregate`)
- `gradle.properties` — Java 전체 SemVer `version`과 `group`
- `gradle/libs.versions.toml` — Spring Boot BOM 밖의 의존성 버전
- `build-logic/` — 컨벤션 플러그인 `io.github.jaeseongs95.commons.library`
- `lombok.config` — 컴파일 전용 Lombok 설정
