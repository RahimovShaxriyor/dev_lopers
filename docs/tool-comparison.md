# GitHub Actions vs Jenkins — evidence-based comparison

> Working template for ticket PF-916. Do not invent run durations or results. Fill in evidence after the same commit has completed successfully in both systems.

## 1. Our context

The repository is **dev_lopers**, a Java 21 / Spring Boot multi-module ticket-booking platform with a React frontend, PostgreSQL, Redis, Docker Compose, and Testcontainers. It is not the Flask/Python `payfast-web` starter used in the classroom PDF, so the pipeline exercises are adapted to the real repository.

## 2. Criteria and weights

Agree these weights with the team before scoring. The example weights total 100; change them if the team agrees.

| Criterion | Weight |
|---|---:|
| Setup and maintenance effort | 15 |
| Test isolation and reproducibility | 20 |
| Security and secrets handling | 20 |
| Deployment and environment approvals | 20 |
| Feedback speed and observability | 15 |
| Portability / on-premises operation | 10 |
| **Total** | **100** |

## 3. Scores (1 = weak, 5 = strong)

| Criterion | Weight | GitHub Actions (1–5) | Jenkins (1–5) | Evidence / reason |
|---|---:|---:|---:|---|
| Setup and maintenance | 15 | TBD | TBD | |
| Test isolation | 20 | TBD | TBD | |
| Security / secrets | 20 | TBD | TBD | |
| Deployment approvals | 20 | TBD | TBD | |
| Feedback / observability | 15 | TBD | TBD | |
| On-premises portability | 10 | TBD | TBD | |
| **Weighted result** | **100** | **TBD** | **TBD** | |

Weighted result formula: `sum(weight × score) / 100`.

## 4. Evidence to collect

| Evidence | GitHub Actions | Jenkins |
|---|---|---|
| Commit SHA tested | TBD | TBD |
| Run / build URL | TBD | TBD |
| Total duration | TBD | TBD |
| Backend test result | TBD | TBD |
| Frontend test result | TBD | TBD |
| Image scan result | TBD | TBD |
| Image digest (if pushed) | TBD | TBD |
| Secret credential mechanism | Per-job GITHUB_TOKEN / GitHub Environments | Jenkins Credentials ID `ghcr` |
| Runner / agent | Ephemeral hosted runner | Dedicated Docker-labelled agent |

## 5. Decision and justification

**Decision: TBD after both systems have built the same commit.**

A defensible decision should use the weighted scores and the operational context:
- GitHub Actions is attractive when the repository and release process are already hosted on GitHub and ephemeral hosted runners are sufficient.
- Jenkins is attractive when the organisation requires an on-premises controller, dedicated agents, custom integrations, or control over build infrastructure.
- The trade-off is operational ownership: Jenkins requires patching, backups, credential protection, controller/agent hardening, and capacity management.

## 6. When we would decide differently

We would reconsider if the team had a strict on-premises requirement, a regulated network boundary, unusual build hardware, or a need to integrate with internal systems unavailable to hosted runners.

## 7. Limitations / pending evidence

- Jenkins controller, SSH agent, host-key trust, and webhook relay must be provisioned on a VM before claiming a successful Jenkins run.
- GitLab CI requires this repository to exist in a GitLab project and a compatible runner. The `.gitlab-ci.yml` file alone does not create that project or execute a pipeline.
- Production deployment requires a protected environment, an approved runner, and environment-specific secrets. No production credentials are committed to this repository.
