# jaeseongs95-commons

어떤 프로젝트든 가져다 쓸 수 있는 범용 공통 프레임워크 모듈입니다. 모든 모듈은 Spring Boot 4.1 위의 Java 25 라이브러리이고, Windows·Linux·macOS에서 같게 동작하며, 쓰는 프로젝트를 알지 못합니다.

[English](README.md)

## 모듈

| 아티팩트 | 하는 일 |
|---|---|
| `commons-base` | 로그에 새지 않는 비밀 값, 해시, 시간 변환, 불변 값, 안전한 실패 요약 |
| `commons-files` | 원자적 파일 게시, 소유자 전용 파일, 이식 가능한 경로, 대소문자·유니코드 정규화 탐침, 이식 가능한 glob, 파일 잠금, 정렬 순회 |
| `commons-crypto` | 저장 비밀 봉인(키 파일 기반 AES-GCM), 비밀 저장소, 조각 암호화 |
| `commons-process` | 기한·출력 상한이 있는 OS 도구 실행, 프로세스 트리, 프로세스 식별, 실행 파일 찾기 |
| `commons-json` | Jackson 3 매퍼: 공용, 엄격, 해시가 있는 정규 JSON, 불변 JSON |
| `commons-database` | Spring Data JDBC 위의 PostgreSQL·Oracle·MySQL·MariaDB·SQL Server·Db2·H2 방언, 문장 조립, 연결 설정, 트랜잭션, 오류 번역, 암호화 열 |
| `commons-migration` | 연결된 DB 제품의 방언으로 번역하는 이력 기반 SQL 스크립트 마이그레이션 |
| `commons-spring` | UTC 시간 변환기, insert 전용 저장소 조각, 보호 쓰기, 카탈로그 메시지, 검증 제약 |
| `commons-server` | 서버 진입 부품: 시도 제한, 저장 없는 challenge, Ed25519 키, JWT 해석, 보안 헤더, 본문 제한, 서명 jar 검사, loopback 바인딩 |
| `commons-test` | JUnit 시험 보조: 자식 JVM, 파일 시스템 기능, 링크, Git 저장소, TLS 대역, 실제 시험 DB |
| `commons-gradle` | Gradle 플러그인: Java 규약, 커버리지, 시험 모음, 기계 전체 힙 장부, 변이 시험, 컴파일 경고·BOM 버전 검사, jar 서명, DB 시험 lane |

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
}
```

버전은 정확히 고정합니다. `-SNAPSHOT`이나 범위 버전은 쓰지 않습니다. 이 저장소는 `./gradlew build`로 빌드합니다(JDK 25가 없으면 Gradle이 내려받습니다).

## 문서

시험 방법([docs/TESTING.ko.md](docs/TESTING.ko.md))과 발행 절차([docs/RELEASING.ko.md](docs/RELEASING.ko.md))는 [docs/README.ko.md](docs/README.ko.md)를 보세요.

## 버전

모든 모듈이 한 버전을 쓰며 [SemVer(Semantic Versioning)](https://semver.org/)를 따릅니다. [docs/RELEASING.ko.md](docs/RELEASING.ko.md)를 보세요.

## 보안

보안 취약점 비공개 제보 절차는 [SECURITY.ko.md](SECURITY.ko.md)를 보세요.

## 기여

외부 기여는 받지 않습니다. 결함 제보는 받습니다. [CONTRIBUTING.ko.md](CONTRIBUTING.ko.md)를 보세요.

## 라이선스

[Apache License 2.0](LICENSE)
