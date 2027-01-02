# 발행 절차

[English](RELEASING.md) | **한국어** · [문서 목록](README.ko.md)

이 저장소의 각 언어 루트는 자기 모듈을 **한 버전으로 함께** 발행한다. Java는 `java/gradle.properties`와 `vX.Y.Z` 태그를, Node는 `node/package.json`과 `node-vX.Y.Z` 태그를 쓰며, 다른 언어 루트는 각자의 버전 매니페스트, 워크플로(`.github/workflows/publish-<lang>.yml`), 접두사 태그(`<lang>-vX.Y.Z`)를 쓴다. 버전은 [SemVer(Semantic Versioning 2.0.0)](https://semver.org/)를 따른다.

## 버전 정하기

| 바뀐 것 | 올리는 자리 (1.0.0 이후) | 올리는 자리 (0.y.z 동안) |
|---|---|---|
| 공개 API를 깨는 변경(지움, 이름·서명 변경, 동작 약속 변경) | MAJOR | y |
| 깨지 않는 기능 추가 | MINOR | y 또는 z |
| 결함 수정만 | PATCH | z |

공개 API는 각 모듈의 `public` 타입과 그 `public`·`protected` 멤버다. 이름에 `internal`이 들어간 패키지는 공개 API가 아니다.

## 발행 전 확인 (Java)

1. `main`이 깨끗하고 릴리스 PR에서 풀 리퀘스트 검증(`.github/workflows/ci.yml`)이 통과했다.
2. 지원하는 모든 DBMS에서 데이터베이스 시험이 통과했다(그 검증의 `database` 작업).
3. 의존성의 알려진 취약점(CVE)과 라이선스를 확인했다.
4. 공개 API가 바뀌었다면 깨지는 점과 옮기는 방법이 `CHANGELOG.md`와 `CHANGELOG.ko.md`에 있다.

## Java 발행

가지 전략은 GitFlow다(`AGENTS.md`의 "가지 전략").

1. `develop`에서 `release/<버전>` 가지를 딴다.
2. 그 가지에서 `java/gradle.properties`의 `version`에서 `-SNAPSHOT`을 떼고, `CHANGELOG.md`와 `CHANGELOG.ko.md`의 `Unreleased` 절을 그 버전의 절로 바꾸고 날짜를 적는다([Keep a Changelog 1.1.0](https://keepachangelog.com/ko/1.1.0/)). 커밋은 `chore(release): v<버전>`.
3. `release/<버전>`을 `main`에 PR로 합친다(merge 커밋).
4. `main`의 그 merge 커밋에 태그 `v<버전>`을 달고, 그 태그로 GitHub Release를 발행해 변경 기록을 옮긴다. prerelease로 표시하지 않는다(워크플로가 돌지 않는다). 발행하면 워크플로 `.github/workflows/publish-java.yml`이 태그·버전을 확인하고, `ci.yml`로 태그 커밋을 검증하고, `java/` 안에서 산출물을 만든 뒤(`publishAllPublicationsToStagingRepository`) 분리된 잡이 산출물을 검사해 **GitHub Packages**에 올린다. 결과는 저장소의 Packages 칸에 모듈마다 하나씩 보인다.
5. `release/<버전>`을 `develop`에도 합치고, `develop`의 `java/gradle.properties` `version`을 다음 버전의 `-SNAPSHOT`으로 올린다.

올리다가 중간에 멈추면 30일 안에 **실패한 작업만 다시 실행**한다. 같은 내용으로 이미 올라간 파일은 그대로 두고, 내용이 다른 파일이 있으면 멈춘다. POM과 module 파일은 마지막에 올리므로 그 전에는 그 버전이 완성되지 않은 상태다. **Re-run all jobs**는 쓰지 않는다. 산출물을 다시 만들어 바이트가 다르면 멈춘다.

올라간 파일은 바꾸지 않는다. 코드를 고쳐야 하면 다음 PATCH 버전으로 낸다. 자기 컴퓨터에서 시험 삼아 받아 보려면 `java/` 안에서 `./gradlew publishToMavenLocal`로 `~/.m2`에만 올린다.

새 언어 루트의 발행 워크플로 추가 절차는 [ADDING_A_LANGUAGE.ko.md](ADDING_A_LANGUAGE.ko.md)를 본다.

## Node 발행

판은 `node/package.json`의 `version`이다(`node/package-lock.json`의 값도 같아야 하며, `node/`에서 `npm version <버전> --no-git-tag-version`이 둘 다 쓴다). 가지 절차는 Java와 같고, `main`의 merge 커밋에 태그 `node-v<버전>`을 달아 그 태그로 GitHub Release를 발행한다. prerelease로 표시하지 않는다. 워크플로 `.github/workflows/publish-node.yml`이 태그와 판을 확인하고, `ci-node.yml`로 태그 커밋을 검증하고, 한 잡에서 패키지를 pack한 뒤, `packages: write`를 가진 유일한 잡인 분리된 잡이 그 압축본을 GitHub Packages에 올린다.

올리다가 멈추면 30일 안에 **실패한 작업만 다시 실행**한다. 같은 바이트로 이미 발행된 판은 그대로 두고, 바이트가 다르면 멈춘다. 발행한 판은 바꾸지 않는다.

발행본을 쓰려면 프로젝트의 `.npmrc`에 `@jaeseongs95:registry=https://npm.pkg.github.com`을, 사용자 `~/.npmrc`에 `read:packages` 토큰을 두고(GitHub Actions에서는 `GITHUB_TOKEN`), 정확한 판을 고정한다.

## Python 발행

판은 `python/pyproject.toml`의 `version`이다. 가지 절차는 Java와 같고, `main`의 merge 커밋에 태그 `python-v<버전>`을 달아 그 태그로 GitHub Release를 발행한다. prerelease로 표시하지 않는다. 워크플로 `.github/workflows/publish-python.yml`이 태그와 판을 확인하고, `ci-python.yml`로 태그 커밋을 검증하고, `build-then-publish.yml`을 부른다. 읽기 전용 잡이 wheel을 빌드하고, 분리된 잡이 wheel과 `SHA256SUMS`를 릴리스에 올린다. GitHub Packages에는 Python 패키지 레지스트리가 없다.

올리다가 멈추면 30일 안에 **실패한 작업만 다시 실행**한다. 같은 바이트의 asset은 그대로 두고, 바이트가 다르면 멈춘다.

발행본은 wheel의 URL을 해시와 함께 고정해 `--require-hashes`로 설치한다([python/README.ko.md](../python/README.ko.md)). composite action, 재사용 워크플로, `shell/`의 스크립트는 전체 커밋 SHA로 쓴다.

## 쓰는 쪽에서 받기

GitHub Packages는 공개 패키지에도 로그인을 요구한다. 계정 이름과 `read:packages` 권한 토큰을 쓰고, GitHub Actions에서는 `GITHUB_TOKEN`을 쓴다.

```kotlin
// settings.gradle.kts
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

쓰는 프로젝트는 버전 카탈로그에 **고정된 버전**을 적어 받는다. `-SNAPSHOT`이나 범위 버전(`+`, `[1.0,2.0)`)은 쓰지 않는다. 새 버전을 받을 때는 그 프로젝트의 전체 시험을 다시 돌린다.
