# Classroom DevOps practicals — adaptation to dev_lopers

## Important project mismatch

The Week 7–9 PDFs are written for a separate Python/Flask sample repository named `payfast-web`. The supplied repository `RahimovShaxriyor/dev_lopers` is a Java 21 / Spring Boot multi-module ticket-booking system with a React frontend, Docker Compose, PostgreSQL, Redis and Testcontainers.

To avoid overwriting the real project with unrelated Flask files, the practicals are adapted to equivalent pipeline/security/Jenkins tasks for `dev_lopers`. The original Python-specific tickets (Flask payment validation, Werkzeug/pip-audit, `app.py`, `requirements.txt`, PayFast GHCR image, and /opt/payfast deployment paths) are not copied into this Java repository.

## Week 7 — CI fundamentals

| Classroom ticket | Adaptation in this repository |
|---|---|
| PF-701 first workflow | Existing `.github/workflows/ci.yml` runs backend, frontend and end-to-end jobs |
| PF-702 triggers | GitHub workflow push / pull_request; GitLab pipeline merge-request / branch workflow |
| PF-703 dependent jobs | Existing `needs: [build-and-test, frontend]` for end-to-end |
| PF-704 marketplace actions | Existing checkout, setup-java, setup-node and artifact upload actions |
| PF-705 safe expressions | Workflow uses least-privilege default permissions; avoid interpolating untrusted PR text into shell |
| INC-706 broken run | Record an actual failed run and recovery; do not manufacture a failure screenshot |
| SEC-707 supply-chain trust | Dependabot already updates Maven, npm, Docker and GitHub Actions dependencies |
| PF-711–718 test pipeline | Maven verify, frontend lint/typecheck/test/build, Compose validation, E2E, JUnit/JaCoCo artifacts |

## Week 8 — DevSecOps and release security

| Classroom ticket | Adaptation |
|---|---|
| SEC-801 secret detection | GitLab Gitleaks job + Trivy secret scanner; rotate any real exposed credential, never commit it |
| SEC-803 least privilege | GitHub workflow has `contents: read`; GitLab publishing credentials are limited to package-push job |
| PF-802 / PF-804 image publishing | GitLab Container Registry job can be enabled once project is hosted in GitLab |
| SEC-805 / SEC-806 runner hardening | Use a dedicated trusted runner only for protected-branch deploy jobs; never run fork PRs on privileged self-hosted runners |
| PF-807 environment approvals | Configure protected staging/production environments in the hosting platform before deployment |
| SEC-811 SQL injection | Review Java persistence code and use parameterized JPA/repository queries; do not add the unrelated Flask endpoint |
| SEC-812 vulnerable dependency | Trivy filesystem vulnerability scan over Maven/npm lockfiles; triage findings in the scan report |
| SEC-813 image scanning | Trivy scans repository files in GitLab CI; Jenkins pipeline scans the built API Gateway image before publishing |
| INC-817 bad release | Use immutable image digest and rollback notes after a real staging deployment |

## Week 9 — Jenkins

- `Jenkinsfile` runs Maven verification, frontend checks, Compose validation, builds the API Gateway image, scans it with Trivy, and pushes to GHCR only on `main`.
- Jenkins credential is expected under ID `ghcr` (username + short-lived classic token with only `write:packages`).
- Shell commands that use credentials are single-quoted Groovy strings; the shell expands environment variables so Groovy does not interpolate secrets.
- `docs/tool-comparison.md` is the PF-916 comparison template. Fill in actual run URLs, durations and scores after Jenkins and GitHub Actions have built the same commit.
- The Jenkins controller/SSH agent, verified SSH host key, smee webhook, VM runner, and production approvals still require infrastructure and account-side configuration. They are not claimed as completed by committing a Jenkinsfile.

## GitLab CI/CD

`.gitlab-ci.yml` is the GitLab pipeline definition for this Java/React project. It includes Maven validation/tests, frontend checks, Docker Compose configuration validation, Trivy scanning, and a main-branch image-build artifact.

To execute it, import or mirror this GitHub repository into a GitLab project and use a Docker executor runner. Testcontainers and Docker-in-Docker jobs require a runner configured for privileged Docker-in-Docker. The GitLab pipeline has not run until a GitLab project and runner are configured.

## Evidence checklist

- [ ] GitHub Actions green run URL and job graph screenshot
- [ ] GitLab pipeline URL and all job results
- [ ] Trivy report (filesystem and image scan)
- [ ] Gitleaks result
- [ ] Jenkins Nodes screenshot: built-in node 0 executors, agent online
- [ ] Jenkins main build URL and stage view
- [ ] GHCR pushed-image digest, if registry credentials are configured
- [ ] Branch protection / protected environments screenshots (requires repository admin)
- [ ] Incident notes based on actual run logs
- [ ] PF-916 comparison completed with same-commit measurements

## Access limitations

The connected GitHub account can push to this repository but does not have repository-admin permission. Therefore branch-protection rules, GitHub environment reviewers, webhook settings and repository-wide Actions settings must be configured by an administrator. No credentials, tokens, or production secrets are stored in this branch.
