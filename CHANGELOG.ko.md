# 변경 이력

이 저장소의 주요 변경을 기록합니다. 형식은 [Keep a Changelog 1.1.0](https://keepachangelog.com/ko/1.1.0/)을, 버전은 [Semantic Versioning 2.0.0](https://semver.org/lang/ko/)을 따릅니다.

[English](CHANGELOG.md)

## [Unreleased]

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

[0.1.1]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.1
[0.1.0]: https://github.com/jaeseongs95/jaeseongs95-commons/releases/tag/v0.1.0
