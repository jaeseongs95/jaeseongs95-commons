# 보안 정책

[English](SECURITY.md)

> **중요:** 보안 취약점은 **절대** 공개 GitHub Issue, Pull Request, Discussion으로 제보하지 마세요.

## 취약점 제보 방법

보안 취약점은 **GitHub Private Vulnerability Reporting(PVR)**을 통해 비공개로 제보해 주세요.

1. GitHub 저장소의 **Security** 탭을 엽니다.
2. **Advisories** → **Report a vulnerability**를 선택합니다(또는 [비공개 보안 권고 제보 양식](https://github.com/jaeseongs95/jaeseongs95-commons/security/advisories/new)으로 바로 이동).

신속한 확인과 대응을 위해 가능한 범위에서 아래 정보를 함께 적어 주세요.

- 영향을 받는 모듈과 버전
- 취약점 유형과 예상되는 보안 영향
- 동작을 재현하기 위한 최소 조건 또는 절차
- 알려진 임시 완화 방안(있는 경우)

## 지원 버전

보안 패치는 최신 릴리즈 라인에 제공합니다.

| 버전 | 지원 여부 | 비고 |
|---|---|---|
| `0.1.x` (`>= 0.1.2`) | 지원 | 보안 패치가 제공되는 활성 릴리즈 라인 |
| `< 0.1.2` (`0.1.0`, `0.1.1`) | 미지원 | `0.1.2` 이상 버전으로 업그레이드 권장 |

## 책임 있는 공개 절차 (Coordinated Vulnerability Disclosure)

- **접수 회신:** 새 제보는 **영업일 기준 5일 이내**에 접수 회신을 목표로 합니다.
- **검증 및 패치:** 확인된 취약점은 공개 배포 전까지 비공개로 분석하고 수정 버전을 준비합니다.
- **공개 안내:** 수정 버전 배포와 함께 GitHub Security Advisory(GHSA)를 발행하며, 릴리즈 노트에는 공격 청사진을 노출하지 않는 범위에서 강화된 보안 보장을 안내합니다. 제보자가 원할 경우 자문에 크레딧을 표기하며 익명 제보도 가능합니다.
