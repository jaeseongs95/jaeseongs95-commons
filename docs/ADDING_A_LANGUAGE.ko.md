# 새 언어 추가

[English](ADDING_A_LANGUAGE.md) | **한국어** · [문서 목록](README.ko.md)

이 가이드는 `java/`의 빌드·의존성·발행과 결합하지 않고 `jaeseongs95-commons`에 새 독립 언어 루트(예: TypeScript용 `node/`, Python용 `python/`)를 추가하는 절차를 설명합니다.

## 사전 조건

- 최상위 폴더 이름을 소문자 생태계 이름으로 정합니다(`node`, `python`, `go`, `rust` 등).
- [`AGENTS.md`](../AGENTS.md)의 공통 원칙(제품 비종속 API, OS 중립 동작, Apache-2.0 호환 의존성, 공개 텍스트 위생)을 확인합니다.
- 대상 패키지 레지스트리(GitHub Packages 또는 해당 언어의 공식 발행 저장소)를 확인합니다.

## 절차

1. **저장소 루트에 독립 언어 디렉터리를 만듭니다.**
   언어별 툴체인 고정 파일, 매니페스트, 락파일, 빌드 스크립트, 소스 패키지, 시험, E2E 소비자 시험을 모두 `<lang>/` 안에 둡니다. 언어 전용 매니페스트나 락파일을 저장소 루트에 두지 않습니다.

   ```text
   <lang>/
     README.md / README.ko.md
     <툴체인·락파일>
     <패키지·모듈>
   ```

2. **공통 계약을 따릅니다.**
   - 모듈은 단일 영역·단방향 의존을 지키고 소비 제품 이름이나 하드코딩된 정책 값을 넣지 않습니다.
   - OS 이름 분기 대신 언어 표준 API와 기능 탐지를 사용합니다.
   - SQL은 ANSI 이식성을 유지하고 루트 [`README.ko.md`](../README.ko.md)에 적힌 최소 지원 DBMS 버전을 맞춥니다.
   - 모든 소스 파일에 SPDX 라이선스 머리말(`SPDX-License-Identifier: Apache-2.0`, `Copyright (C) 2026 Jaeseong Song`)을 넣습니다.

3. **공용 시험 DB(`../dev/test-db/`)를 연결합니다.**
   DB 서비스를 중복으로 만들지 말고 [`dev/test-db/compose.yaml`](../dev/test-db/compose.yaml)을 재사용합니다. 비밀번호 파일은 `<lang>/` 기준 `../dev/test-db/<파일>.pw`로 해석하고, 컨테이너는 저장소 루트에서 `docker compose -f dev/test-db/compose.yaml`로 띄웁니다.

4. **독립 GitHub Actions 발행 워크플로를 추가합니다.**
   저장소의 최소 권한 워크플로 보안 규칙에 맞춰 `.github/workflows/publish-<lang>.yml`을 작성합니다.
   - 최상단 `permissions: {}`로 두고 `build` 잡에는 `contents: read`·`packages: read`, 별도 `publish` 잡에만 `packages: write`를 부여합니다.
   - 모든 외부 Action을 40자리 커밋 SHA로 고정하고 체크아웃에 `persist-credentials: false`를 지정합니다.
   - 신뢰할 수 없는 이벤트 값은 `env:` 변수로 전달합니다(`run:`에 `${{ ... }}` 직접 삽입 금지).
   - 빌드·시험 단계에 `working-directory: <lang>`을 지정합니다.
   - 발행 태그는 `<lang>-vX.Y.Z`(예: `node-v0.1.0`, `python-v0.1.0`) 형식으로 구분해 기존 `java/` 라인(`vX.Y.Z`, `publish-java.yml`)과 충돌하지 않게 합니다.
   - 태그가 `main` 커밋인지와 `<lang>/` 내부 버전 매니페스트와 일치하는지 검사합니다.
   - 빌드·시험·체크섬 스테이징 잡과 아티팩트 발행 잡을 분리합니다.

5. **언어 루트를 문서에 등록합니다.**
   - `<lang>/README.md` 및 `<lang>/README.ko.md`에 사전 요구사항, 빌드·시험 명령, 패키지 좌표, 빠른 시작을 적습니다.
   - 루트 [`README.md`](../README.md)와 [`README.ko.md`](../README.ko.md)의 언어 표에 새 언어 행을 추가합니다.
   - [`docs/README.md`](README.md)와 [`docs/README.ko.md`](README.ko.md)에 링크를 추가하고, [`docs/TESTING.md`](TESTING.md)·[`docs/TESTING.ko.md`](TESTING.ko.md)에 시험 명령을 기록합니다.
   - 저장소 공통 규칙이 추가되면 [`AGENTS.md`](../AGENTS.md)를 먼저 갱신합니다.

## 성공 확인

- 다른 언어 루트의 빌드 도구를 실행하지 않고 `<lang>/` 안에서 클린 빌드, 단위 시험, 정적 검사, 통합 시험이 모두 통과합니다.
- 스테이징 잡 결과물의 패키지 좌표와 SHA-256 매니페스트가 의도와 일치합니다.
- 다른 언어의 릴리즈 태그(`vX.Y.Z` 또는 다른 `<other>-vX.Y.Z`)가 `publish-<lang>.yml`을 오작동시키지 않습니다.
- 새로 작성·수정한 영·한 문서의 모든 상대 링크가 깨지지 않고 열립니다.
