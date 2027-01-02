# jaeseongs95-commons (Python)

[English](README.md) | **한국어** · [저장소 루트](../README.ko.md)

`jaeseongs95-commons`의 독립 Python 루트다. 패키지 `jaeseongs95-commons-repo`(import 이름 `commons_repo`)에 프로젝트 저장소용 도구를 담는다. 표준 라이브러리만 쓰며 쓰는 프로젝트를 모른다. 이름, 프로젝트 키, 규칙, 상한은 모두 인자다. 라이선스는 Apache-2.0이다.

## 필요한 것

- Python 3.11 이상
- 범위의 커밋을 검사할 때 Git
- [`shell/`](../shell/)의 스크립트와 composite action에는 Bash

## 설치

이 저장소의 릴리스 `python-vX.Y.Z`마다 wheel과 `SHA256SUMS`가 붙는다. wheel을 해시로 고정한다.

```text
# requirements 파일
https://github.com/jaeseongs95/jaeseongs95-commons/releases/download/python-vX.Y.Z/jaeseongs95_commons_repo-X.Y.Z-py3-none-any.whl --hash=sha256:<SHA256SUMS의 값>
```

```sh
python -m pip install --require-hashes -r requirements.txt
```

`commit-msg` 훅은 파이프라인 밖의 개발자 PC에서 돕니다. 훅을 위한 설치는 git 주소에 전체 커밋 해시를 적어 이 저장소의 커밋 하나에 고정하고, 그 줄을 자기 저장소의 개발 안내에 적습니다.

```sh
python -m pip install "jaeseongs95-commons-repo @ git+https://github.com/jaeseongs95/jaeseongs95-commons.git@<40자리 커밋 해시>#subdirectory=python"
```

Git이 필요하고, pip이 빌드 의존 `setuptools`를 패키지 색인에서 받습니다. 이 줄은 `--require-hashes` 파일에 넣지 않습니다. pip은 Git 주소의 해시를 확인할 수 없어 그런 파일을 거절합니다. 저장소의 워크플로가 commons의 action을 부를 때도 같은 커밋 해시를 쓰고 함께 바꿉니다.

## 명령

`python -m commons_repo.<이름>`으로 실행한다. `--help`가 모든 옵션을 보여 준다.

### `commit_hygiene`

커밋 메시지 하나(`--message-file`), 범위의 메시지(`--range`), 브랜치 이름(`--branch`)을 검사한다. 개발 PC의 경로, 정적 분석을 끄는 표식, 깨진 커밋 trailer, 저장소가 지정한 것을 알린다.

| 옵션 | 뜻 |
|---|---|
| `--ids FILE` | ID 패턴. 홀로 서 있을 때만 걸린다 |
| `--rules FILE` | 적은 그대로 찾는 패턴 |
| `--workstation-folder NAME`, `--documented-folder NAME`, `--trailer KEY` | 경로 규칙과 trailer 규칙에 더할 이름 |
| `--exceptions FILE` | 이미 공개한 커밋에서 받아들인 검출: `{"<16진수 40자>": [["분류", "토큰"]]}` |
| `--exclude-ancestors COMMIT` | 그 커밋의 조상을 범위에서 뺀다 |

규칙 파일은 한 줄에 `분류: 정규식` 하나다. `#`으로 시작하는 줄은 주석이다. 파일이 없거나, 규칙이 하나도 없거나, 잘못된 규칙이 있으면 실행이 실패한다. 인자 `@파일`은 파일의 줄들로 바뀌므로 파일 하나가 훅과 파이프라인의 정책이 된다.

패키지를 설치한 저장소의 `commit-msg` 훅:

```sh
#!/bin/sh
exec python3 -P -m commons_repo.commit_hygiene --message-file "$1" @.github/commit-hygiene.args
```

### `release_notes_links`

릴리스 페이지는 릴리스 노트의 상대 링크를 따라가지 못한다. 링크를 태그에 고정한다.

```sh
python -m commons_repo.release_notes_links docs/release-notes/1.2.0.md v1.2.0 --repo owner/name -o page.md
```

파일이 없는 링크가 있으면 실패한다. `--published-at TIME`을 주면 노트 제목의 날짜가 그 시각의 UTC 날짜여야 한다.

### `sonar_quality_criteria`

SonarQube 분석 하나를 판정한다. 중복이 `--max-duplication` 미만이고, 열린 이슈, 검토할 핫스팟, 분석 경고, 억제 설정이 없어야 한다. 주소와 토큰은 `SONAR_HOST_URL`과 `SONAR_TOKEN`(또는 `--token-file`)에서 받으며 출력하지 않는다.

```sh
python -m commons_repo.sonar_quality_criteria --project my-project --revision "$(git rev-parse HEAD)" \
  --report-task build/sonar/report-task.txt --max-duplication 1
```

### `sonar_badges`

병합된 릴리스 분석의 배지를 GitHub API로 브랜치에 커밋한다. `mask-host`는 작업 로그에서 서버를 가리고, `release-task <commit> --project KEY --allowed-ref REF`는 분석을 찾고, `publish`는 배지를 커밋한다(`--project`, `--allowed-ref`, `--branch`, `--badge-dir`, 선택으로 `--readme-file`, `--headline`). 토큰과 실행 값은 환경 변수로 받으며 [action](../.github/actions/sonar-badges/action.yml)에 목록이 있다.

`--readme-file`은 배지를 보여 줄 README를 지정한다. 배지 줄은 제목 줄 뒤에 한 번 넣는다. 라벨 일곱 개는 배지의 대체 텍스트이며 순서는 quality gate, security, reliability, maintainability, coverage, duplicated lines, lines of code다.

```json
{"README.md": {"title": "# my-project", "labels": ["Quality Gate", "보안", "신뢰성", "유지관리성", "커버리지", "중복", "코드 줄"]}}
```

### pytest 플러그인 `random_order`

pytest의 시험을 무작위 차례로 돌리고 씨앗을 출력한다.

```toml
[tool.pytest.ini_options]
addopts = ["-p", "commons_repo.random_order", "--seed-variable", "MY_TEST_SEED"]
```

`MY_TEST_SEED=<씨앗>`이면 같은 차례를 다시 돈다. `-p`는 한 곳에서만 준다.

## action과 워크플로

부른 커밋의 checkout에서 바로 실행하므로 설치가 없다. 전체 커밋 SHA로 고정한다.

| 경로 | 하는 일 |
|---|---|
| [`.github/actions/commit-hygiene`](../.github/actions/commit-hygiene/action.yml) | 커밋 메시지와 브랜치 이름 |
| [`.github/actions/release-notes-links`](../.github/actions/release-notes-links/action.yml) | 릴리스 페이지 본문 |
| [`.github/actions/sonar-quality`](../.github/actions/sonar-quality/action.yml) | 분석의 품질 기준 |
| [`.github/actions/sonar-badges`](../.github/actions/sonar-badges/action.yml) | README 배지 |
| [`.github/actions/hide-address`](../.github/actions/hide-address/action.yml) | 로그에서 서버 주소 가리기 |
| [`.github/actions/fetch-pinned`](../.github/actions/fetch-pinned/action.yml) | 파일을 내려받아 지정한 SHA-256일 때만 받아들이기 |
| [`.github/actions/watch-hung-job`](../.github/actions/watch-hung-job/action.yml) | 작업 시간 제한 직전의 Java 스레드 덤프 |
| [`.github/workflows/build-then-publish.yml`](../.github/workflows/build-then-publish.yml) | 재사용 워크플로: 읽기 전용 잡이 빌드하고, 다른 잡이 확인한 파일을 게시 |

```yaml
steps:
  - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1
    with:
      fetch-depth: 0
      persist-credentials: false
  - uses: jaeseongs95/jaeseongs95-commons/.github/actions/commit-hygiene@<전체 커밋 SHA>
    with:
      range: origin/main..HEAD
      arguments-file: .github/commit-hygiene.args
```

부르는 쪽이 주는 입력과 시크릿은 각 파일의 머리 주석에 있다.

## 셸 스크립트

| 스크립트 | 쓰임 |
|---|---|
| `shell/fetch-pinned.sh <파일> <URL> <SHA-256>...` | HTTPS로 받아 지정한 해시일 때만 남긴다 |
| `shell/hide-address.sh` | `HIDE_ADDRESS`의 주소를 GitHub Actions 작업 로그에서 가린다 |
| `shell/thread-dumps.sh <분>` | 그 시간 뒤 모든 Java 프로그램의 스레드를 적는다 |

## 시험

`python/` 안에서 실행한다.

```sh
python -m pip install --require-hashes -r requirements-dev.txt
python -B -m pytest
```

시험은 무작위 차례로 돈다. `COMMONS_TEST_SEED=<씨앗>`이면 출력된 차례를 다시 돈다.

## 발행

[docs/RELEASING.ko.md](../docs/RELEASING.ko.md)를 본다.
