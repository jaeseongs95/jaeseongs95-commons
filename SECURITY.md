# Security Policy

[한국어](SECURITY.ko.md)

> **Important:** Do **not** report security vulnerabilities through public GitHub Issues, Pull Requests, or Discussions.

## Reporting a Vulnerability

Please report security vulnerabilities privately using **GitHub Private Vulnerability Reporting (PVR)**:

1. Open the repository's **Security** tab on GitHub.
2. Select **Advisories** → **Report a vulnerability** (or open [the private advisory form](https://github.com/jaeseongs95/jaeseongs95-commons/security/advisories/new)).

To help triage and verify the issue quickly, include:

- The affected module(s) and version(s)
- The vulnerability category and expected security impact
- Minimal conditions or steps needed to reproduce the behavior
- Any suggested mitigation or workaround, if known

## Supported Versions

Security fixes are provided for the latest release line.

| Version | Supported | Notes |
|---|---|---|
| `0.1.x` (`>= 0.1.2`) | Yes | Active release line receiving security fixes |
| `< 0.1.2` (`0.1.0`, `0.1.1`) | No | Upgrade to `0.1.2` or later recommended |

## Coordinated Vulnerability Disclosure

- **Acknowledgement:** We aim to acknowledge new reports within **5 business days**.
- **Investigation and fix:** Validated vulnerabilities are investigated and patched privately before public release.
- **Disclosure:** Once a fixed version is published, we issue a GitHub Security Advisory (GHSA) and summarize the security hardening in the release notes without exposing exploit blueprints. Reporters may request public credit in the advisory or remain anonymous.
