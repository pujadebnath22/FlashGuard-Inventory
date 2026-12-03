# FlashGuard Inventory: final release audit

- **Audit date:** 2026-12-02 (re-verification pass). It replaces the audit of 2026-11-30, whose code changes are summarized in §4.2 because they are still uncommitted.
- **Scope:** the `flashguard-inventory-cleanroom` working directory. It is not a Git repository. Nothing was committed, pushed or published, and no Git repository or remote was created.
- **Evidence:** raw logs, scan reports and the scripts used are in `.release-evidence/2026-12-02/` (git-ignored, never published). File names in brackets refer to that folder. The previous pass's evidence is still in `.release-evidence/`.

This is an engineering audit, not legal advice.

## 1. Starting point

The brief for this pass described this state:
- 62 unit and 27 integration tests;
- 8 critical and 7 high Java findings;
- unauthenticated administration, public management endpoints, no body limit and global idempotency keys.

**That is not the current state.** A hardening pass on 2026-11-30 had already applied the dependency overrides, the body limit, the management port, per-customer idempotency and the overflow fix. This pass therefore **re-verified** every claim instead of re-implementing it.

The baseline was recorded before any edit [`baseline-manifest.sha256`]:
- 139 files, excluding `target/`;
- no `.git` directory anywhere;
- the earlier project's 69 files checksummed separately [`earlier-project-before.sha256`].

| Prior finding | Reproduced on 2026-12-02? |
|---|---|
| 62 + 27 tests | No: 70 + 38, all passing |
| 8 critical, 7 high Java findings | No: 2 critical, 0 high (both reviewed, §6) |
| Restock overflow → `500` | No: `409 STOCK_LIMIT_EXCEEDED`, stock unchanged |
| No request-size limit | No: 16 KB limit, `413` above it |
| Public management endpoints | No: management port 8081 only; sensitive endpoints absent |
| Global idempotency keys | No: unique per customer (V2 migration) |
| **No authentication or authorization** | **Yes, still true** (§7) |
| No license decision | **Yes, still true** (§9) |
| `PROVENANCE.md` incomplete | **Yes, partly.** It had three errors or omissions, now corrected (§8) |
| Windows wrapper and GitHub Actions unverified | Windows: partly verified (§3); Actions: cannot be verified before publication |

## 2. Environment and tools

| Item | Version |
|---|---|
| Host | Windows 11 Pro 10.0.26200, PowerShell 7.7.0, Docker Engine 29.9.3, Docker Compose 5.7.0 |
| Build and test JDK | Eclipse Temurin 21.0.9 in `maven:3.9.11-eclipse-temurin-21`; Apache Maven 3.9.11 through `./mvnw` |
| Host JDK (Windows wrapper check only) | Oracle JDK 26.0.2.1; JDK 21 is not installed on the host |
| Framework | Spring Boot 3.5.16, Spring Framework 6.2.19, Hibernate 6.6.53, Redisson 3.52.0 |
| Test services | MySQL 8.4 and Redis 7.4 (Testcontainers 1.21.4 and an isolated Compose project), synthetic data only |
| Scanner | Trivy 0.76.2. Vulnerability DB updated 2026-12-02 12:55 UTC; Java DB updated 2026-12-02 01:00 UTC; scan run 2026-12-02 15:04 UTC [`06`, `08`] |
| Other | actionlint 1.7.12, k6 2.4.0 (container), Python 3.14.3 (comparison script) |

Maven Central returned no HTTP 429 during this pass. The version check retried up to 3 times, but no retry was needed.

## 3. Commands executed and their exit codes

| # | Command | Exit | Result |
|---|---|---|---|
| 1 | Checksum manifests of this project and of the earlier project | — | 139 / 69 files |
| 2 | `./mvnw -B -ntp clean verify` on a copy of the unchanged tree, JDK 21 container [`01`] | **0** | 70 + 38 tests, 0 failures; coverage gate met |
| 3 | Line-overlap rerun with an independently written script, read-only [`02`, `02b`] | 0 | Reconciles with the reported 33 lines (§8) |
| 4 | Download of the public upstream at commit `b9cd8df`; line classification [`03`, `04`] | 0 | 13 of the 33 lines are in the upstream, 20 are not |
| 5 | Secret scan with patterns [`05`] | — | First pattern grep exited 2 (my argument order); rerun: 0 matches |
| 6 | Trivy DB download [`06`] | 0 | First attempt rejected my combined flags; separate downloads succeeded |
| 7 | `docker build` from a scratch copy [`07a`] | **1** | **Not a code failure.** 39 source files had been deleted from the scratch copy, outside my control (see the note below). |
| 8 | `docker build` from the project directory [`07`] | **0** | Image `sha256:eb3e7abc…`, user `10001:10001` |
| 9 | `trivy image` (vulnerabilities and secrets) [`08`] | 0 | §6 |
| 10 | CI gate, with and without `.trivyignore.yaml` [`09`, `09b`] | 0 / **1** | It passes with the 2 justified ignores and fails without them, as intended |
| 11 | Maven Central metadata for newer patch versions [`10`] | HTTP 200 | §6 |
| 12 | Runtime jar listing and image contents [`11`, `12`] | 0 | 94 jars, one version per artifact; no secrets or env files |
| 13 | Runtime checks on an isolated Compose stack [`13a`–`13c`, `13`] | 7 / 8 / **0** | Runs `13a`–`13c` failed because of **my script's bugs** (Windows paths, interleaved output, a wrong metric name) and the throwaway `.env` being deleted mid-run. **The final run: 78/78 checks passed, 0 failed.** (First reported as 79; corrected on 2026-12-03 after recounting the log, where one count had matched the word `MYSQL_PASSWORD` in a Compose warning.) |
| 14 | `docker compose config` without the required variables [`13d`] | **1** (expected) | Refuses, naming each missing variable |
| 15 | actionlint on `.github/workflows/ci.yml` [`14`] | 0 | 0 errors (the first attempt exited 2 because of my wrong flag) |
| 16 | `dependency:copy-dependencies` (all scopes) + `trivy rootfs` [`15`] | 0 / 0 | 141 jars; §6 |
| 17 | Windows: `mvnw.cmd -v` and `mvnw.cmd clean verify` on JDK 26 [`16`, `16b`] | 0 / **1** | 70 unit and web tests passed; then **"not enough space on the disk"** while packaging. Integration tests were not run from Windows. |
| 18 | Change check against the baseline [`17`] | — | Only the 4 documentation files listed in §4.1 changed; the earlier project has 0 mismatches |

**Environment note: disk space.** During this pass, drive C: ran out of space (0 MB free). That is the most likely reason files disappeared from the session's Temp scratch folder: Windows Storage Sense cleans Temp when the disk is low. It explains rows 7, 13 and 17. The project folder and the earlier project were verified intact by checksum after each incident. About 23 GB is held by Docker (images, volumes and build cache), part of it from these audits; see §12.

**No final `clean verify` after this pass's edits.** It was not needed: every edit is to Markdown files outside the Docker build context and not read by any test. Row 18 proves that no other file changed, so the row 2 result applies unchanged to the final tree.

## 4. Changes

### 4.1 Changed in this pass (2026-12-02): documentation only

| File | Change |
|---|---|
| `PROVENANCE.md` | Names the upstream project and its author. Discloses that the "FlashGuard Inventory" name and `com.flashguard` package root come from the earlier project. Corrects the wrapper statement: all **three** wrapper files are byte-identical, not two. Classifies each of the 33 shared lines against the upstream, and **corrects the claim that all the cluster lines were written by the assistant** (3 of them are in the upstream). Credits the Redis-pause test design to the upstream. Uses neutral wording for the maintainer. Extends the dates to 2026-12-02. |
| `README.md` | Acknowledges the upstream at the top and in "Provenance and licensing". Fixes the project tree: adds `common/web/` and V2, and renames the root from `flashguard-inventory-cleanroom/` to `flashguard-inventory/`, since the project is not a clean room. Updates "Verified results" to this pass. |
| `THIRD-PARTY-NOTICES.md` | Adds a "Shared lines" note pointing to `PROVENANCE.md`. Reconciles the 102 licensed artifacts with the 94 shipped jars. |
| `FINAL_RELEASE_AUDIT.md` | This report, rewritten. |

No Java, test, build, Docker, Compose, CI, migration or configuration file was changed in this pass.

### 4.2 Changed in the 2026-11-30 pass, still uncommitted, re-verified now

| Area | Files |
|---|---|
| Dependency overrides | `pom.xml`: Tomcat 10.1.62, Jackson 2.21.9, Netty 4.1.139.Final, Log4j 2.25.5 (all on Boot 3.5's own release lines) |
| Overflow | `Product.java`, new `StockLimitExceededException.java` |
| Body limit | New `common/web/{HttpSettings, RequestBodyLimitFilter, RequestBodyTooLargeException, WebLimitsConfiguration}.java`; `ApiExceptionHandler.java`; Jackson `fail-on-trailing-tokens` in `application.yml` |
| Management port | `application.yml`, `Dockerfile`, `docker-compose.yml`, `ops/prometheus/prometheus.yml`, `.env.example` |
| Idempotency | New `V2__scope_idempotency_key_to_customer.sql`; `PurchaseOrder`, `PurchaseOrderRepository`, `PurchaseTransaction`, `PurchaseService` |
| CI | Digest-pinned Trivy gate in `.github/workflows/ci.yml`; `.trivyignore.yaml` (2 entries, each with a reason and an expiry of 2027-03-31) |
| Tests | New `HardeningIT`, `RequestBodyLimitFilterTest`; extended `ProductTest`, `OrderControllerTest`, `PurchaseServiceTest`, `SettingsValidationTest`, `IntegrationTestSupport`, `PurchaseFlowIT`, `IdempotencyIT`, `SchemaMigrationIT`, `RedisOutageIT` |
| Docs | `README.md`, `docs/ARCHITECTURE.md`, `docs/OPERATIONS.md`, `load-tests/README.md` (k6 `MAX_ATTEMPTS`), PowerShell examples |

I reviewed these by reading the source in this pass:
- the overflow check is written so that it cannot itself overflow;
- the body-limit filter rejects a declared length before the body is read, and counts an undeclared (chunked) body while reading it, failing after at most one byte past the limit;
- idempotency lookups, the unique constraint and the race fallback all use `(customer_id, idempotency_key)`.

No defects were found. One minor note: V2 drops the old unique index and adds the new one in two `ALTER` statements, so a failure between them would leave no key constraint. It is harmless on a fresh database. V2 was deliberately not edited, because editing an applied migration breaks Flyway validation.

## 5. Tests, coverage and runtime evidence

**Maven `clean verify`, JDK 21.0.9** [`01`]:
- **Surefire:** 70 tests, 0 failures, 0 errors, 0 skipped.
- **Failsafe:** 38 tests, 0 failures, 0 errors, 0 skipped.
- **Merged coverage:** **94.5% line (467/494)**, **80.3% branch (110/137)**. The gate is 85% line and is unchanged.

**Integration tests with concurrency** (they assert the persisted MySQL state):

| Test | Input | Asserted |
|---|---|---|
| `ConcurrentPurchaseIT` | 64 buyers × 1 unit, 20 in stock | Exactly 20 × `201`; the rest `409`; stock 0; 20 orders; no lock left behind |
| `ConcurrentPurchaseIT` | 40 buyers × 1–3 units, 30 in stock | Units sold = 30 − final stock = sum of successful quantities |
| `OptimisticOnlyConcurrencyIT` | 48 buyers, 15 in stock, lock disabled | No oversell; successes = orders = 15 − final stock |
| `IdempotencyIT` | 12 concurrent requests, one key; 8 customers sharing one key; a failed request retried | One order; 8 orders; the retry runs again |
| `RedisOutageIT` | 12 buyers while Redis is paused, then recovery | Only `201`/`409`; no oversell; lock used again after recovery |

**Runtime checks on the final image**: an isolated Compose project `fgrecheck` on alternate localhost ports, with fresh volumes, a random throwaway password and synthetic data, torn down with `-v` afterwards. Result: **78/78 passed, 0 failed** [`13-runtime-checks.txt`].

| Area | Observed |
|---|---|
| Startup | Container `healthy`; runs as `uid=10001(flashguard)`; readiness `200`; Flyway history `1:1,2:1` |
| API port 8080 | `/actuator` and all 12 sub-paths tried (`health`, `info`, `prometheus`, `env`, `heapdump`, `beans`, `configprops`, `threaddump`, `loggers`, `mappings`, `metrics`, `shutdown`) → `404` |
| Management port 8081, no credentials | `health`, `health/liveness`, `health/readiness`, `info`, `prometheus` → `200`; `env`, `heapdump`, `beans`, `configprops`, `threaddump`, `loggers`, `mappings`, `metrics`, `shutdown` → `404`; no health details |
| Product rules | Create `201`; duplicate SKU `409`; restock `200`; deactivate `200`; buying an inactive product `409` |
| Purchase rules | `201`; insufficient stock `409` (stock unchanged); over the per-order limit `400`; quantity 0 `400`; malformed JSON `400`; trailing content `400`; unknown product `404` |
| Overflow | Stock seeded at 2,147,483,640 by SQL (the API caps `initialStock` and restock `quantity` at 1,000,000); restock +7 → `200` (exactly 2,147,483,647); +1 → `409 STOCK_LIMIT_EXCEEDED`; stock still 2,147,483,647 |
| Body limit | Declared bodies of 16,383 and 16,384 bytes → `201`; 16,385 → `413`; 200,000-byte chunked body → `413`; small chunked body → `201`; only the 3 accepted bodies changed stock |
| **Concurrency** | **60 parallel buyers × 1 unit, 25 in stock → 25 × `201`, 35 × `409`; SQL: stock 0, 25 orders, 25 units sold** |
| Idempotency | Replay → `200` + `Idempotent-Replayed: true`; same key, different quantity → `409`; another customer, same key → `201`; **10 concurrent identical requests → 1 × `201`, 9 × `200`, 1 order**; a failed keyed request retried → runs again (`409`), then succeeds with a satisfiable quantity |
| Redis paused | 10 buyers for 6 units → 6 × `201`, 4 × `409`, 0 × `5xx`; readiness `200` while paused; Redis health back to `UP` after unpausing; lock "acquired" counter 84 → 85 on the next purchase |
| k6 | `STOCK=100`, `BUYERS=400`, `MAX_ATTEMPTS=5`: **100 orders created**; 400/400 checks; 0 of 476 requests failed; the teardown invariant held |
| Logs | 0 `ERROR` lines; 0 lines containing the database password |

**Not tested:** more than one application instance. All concurrency evidence is from one app instance sharing one MySQL and one Redis.

## 6. Dependency and image vulnerability scans

| Scan | Before overrides (2026-11-29 baseline image) | Now (2026-12-02, fresh database) |
|---|---|---|
| Image, Java libraries | 25: **8 critical, 7 high, 10 medium** | **2 critical**, 0 high, 0 medium |
| Image, OS (Ubuntu 24.04) | 116 medium, 15 low | 55 medium, 15 low; no high or critical |
| All 141 Maven jars, including test scope | 30: 8 critical, 9 high, 13 medium | 7: 2 critical, 2 high, 3 medium |
| Secrets in image | 0 | 0 |

The OS count fell even though the same local base image was used, so the change is presumably in Trivy's database between the two scans. The base image itself was not re-pulled.

**Remaining findings:**

| Finding | Where | Practical implication |
|---|---|---|
| CVE-2026-47884 (critical) | `spring-webmvc` 6.2.19, shipped | Needs `XsltView` rendering with a `/**` view mapping. FlashGuard has only `@RestController` JSON endpoints and renders no views. **Not reachable in this code.** Fixed only in Spring Framework 7.0.9. |
| CVE-2026-47890 (critical) | `spring-webmvc` 6.2.19, shipped | Needs Server-Sent Events with view fragments; neither is used. **Not reachable.** Fixed only in 7.0.9. |
| CVE-2026-54399, -54428 (high), CVE-2026-64607 (medium) | `httpcore5`/`httpclient5` 5.0.x, shaded in `docker-java-transport-zerodep` 3.4.2 | **Test scope only** (the Testcontainers transport to the local Docker daemon). Confirmed absent from the image. |
| CVE-2024-25710, -26308 (medium) | `commons-compress` 1.24.0, via Testcontainers | **Test scope only.** Confirmed absent from the image. |
| 55 medium, 15 low | Ubuntu 24.04 packages | No high or critical. Rebuild with a freshly pulled `eclipse-temurin:21-jre-noble` before release. |

**The image is not vulnerability-free.**

**Version evaluation.** Maven Central was checked on 2026-12-02 [`10`]:

| Library | Version the brief proposed | Shipped now | Newest on the same line | Action |
|---|---|---|---|---|
| Tomcat | 10.1.59 | **10.1.62** | 10.1.62 | None; already newer than proposed |
| Jackson | 2.21.7 | **2.21.9** | 2.21.9 | None |
| Netty | 4.1.137 | **4.1.139** | 4.1.141 | Not changed: no finding on 4.1.139. Dependabot will propose it. |
| Log4j API | 2.25.5 | **2.25.5** | 2.25.6 | Not changed: no finding on 2.25.5 |
| Spring Framework | — | 6.2.19 | 6.2.19 (open-source line ended 2026-06-30) | Cannot be fixed on Boot 3.5 |

All overrides stay on the release lines that Spring Boot 3.5.16 manages. The runtime jar list shows exactly one version per artifact.

**Proposed separate migration:** Spring Boot 4.x / Framework 7 (Boot 4.2.0 is available). It is needed before the `.trivyignore.yaml` entries expire on 2027-03-31 and involves:
- the Jackson 3 package changes;
- Hibernate 7;
- revalidating Redisson;
- Testcontainers 2.x (renamed artifacts);
- then the full suite and the scans again.

It is too large for a hardening pass.

## 7. Security issues

| Item | Status |
|---|---|
| A. Restock overflow | Fixed (2026-11-30); re-verified by unit, integration and runtime tests |
| B. Request-size limit | Fixed; configurable (`FLASHGUARD_HTTP_MAX_REQUEST_BODY_SIZE`); below, at and above the limit verified, both declared and chunked. Gateway rate limiting is still required and documented. |
| C. Management endpoints | Separate port 8081, published to localhost only in Compose. Reachable **without credentials** on 8081: `health` (no details), `info`, `prometheus`. Not exposed: `env`, `heapdump`, `threaddump`, `beans`, `configprops`, `loggers`, `mappings`, `metrics`, `shutdown`. Network isolation is the only control on port 8081. |
| D. Idempotency | Per customer, through a Flyway migration, with tests for concurrent duplicates, shared keys, replay and retry after failure. Semantics are in the README: keys never expire, and failures are not recorded. |
| **E. Authentication and authorization** | **NOT IMPLEMENTED. This blocks public deployment.** Anyone who can reach port 8080 can administer products and buy as any `customerId`. Not done in this pass, because doing it properly depends on maintainer decisions: the identity provider, the token and claim design, an API change so that `customerId` comes from the token, and a local-development token flow that has no hardcoded credentials. Fake authentication was deliberately not added. The README carries a "not ready for public deployment" banner and a Security section. |
| F. CI scanning, docs | The Trivy gate is present and simulated (row 10). `load-tests/README.md` matches the k6 `MAX_ATTEMPTS` code. PowerShell examples are present. Stale README items fixed (§4.1). |

## 8. Attribution and provenance

**Name and secret sweep** (manual review of every match):
- The only person named in the project is the maintainer (README, `PROVENANCE.md`, `pom.xml`) and, after this pass, the upstream author in the acknowledgements.
- There are no email addresses, usernames, local paths or organization names.
- The only license headers are the Apache-2.0 headers in `mvnw` and `mvnw.cmd`, which are kept.
- **Secrets:** 0 key or token pattern matches; no credential assignments other than placeholders. One test contains a deliberately fake `password=hunter2` string, used to assert that it is never echoed to clients. There are no `.env`, `*.pem`, `*.key`, `*.p12`, `*.jks` or `*.log` files in the source tree. Trivy's secret scan of the image found 0.

**Provenance facts established in this pass:**

1. **Upstream.** The earlier project is a local, modified copy of the public [`Amit23ds/flash-sale-inventory-lock`](https://github.com/Amit23ds/flash-sale-inventory-lock) by Amit Kumar Yadav. GitHub reports **no license** for it. Its latest commit is `b9cd8df` from 2026-11-15, before this project began. The earlier copy's README credits that author with the core design.
2. **Name.** "FlashGuard Inventory" and `com.flashguard` were introduced in the earlier copy, not in the upstream. This repository reuses them.
3. **Wrapper.** `mvnw`, `mvnw.cmd` **and** `maven-wrapper.properties` are byte-identical to the earlier copy. The upstream has no wrapper.
4. **33 lines.** They were reproduced: an independent script finds 52, and the difference is fully explained by 21 single-element POM coordinate lines and 2 lines that script's filter skips. Against the upstream:
   - **13 lines are present in the upstream,** including two Compose `SPRING_DATASOURCE_*` mappings and the CI step name `Upload test and coverage reports`;
   - **20 lines are not,** and first appear in the earlier copy.

   The previous `PROVENANCE.md` said that all the Compose, README and CI cluster lines were written by the assistant. **That was wrong for 3 lines**, and is now corrected. The 20 remaining lines are attributed to the assistant's own earlier edits only by the assistant's account. That is consistent with the upstream comparison and with the earlier copy's own change list, but **not independently verified**, because the earlier copy has no version history.
5. **Redis outage test.** The pause, no-`5xx` and no-oversell design exists in the upstream's `FlashSaleRedisOutageIT`. Only the recovery assertions are new here.
6. **AI assistance.** The code, tests and documentation were written by an AI assistant (Claude) working from the maintainer's brief. `PROVENANCE.md` states this, together with the limits of any originality or ownership claim.

**Not verified:** who conceived the project. "Conceived and maintained by Puja Debnath" is kept as written, because it is the maintainer's own statement; this audit cannot confirm it.

## 9. Licensing (maintainer decision; not legal advice)

**No `LICENSE` file has been added.** Until one is, all rights are reserved.

**Recommendation: Apache-2.0,** if the maintainer concludes they have the right to license the material. It is technically compatible with:
- every runtime dependency;
- MySQL Connector/J's FOSS exception, which matters when distributing jars or images;
- unmodified LGPL Hibernate and EPL/LGPL Logback;
- the wrapper scripts' own license.

**Uncertainties to weigh before choosing:**
1. Copyright in AI-generated code may be limited or unsettled, and a license can only grant rights that exist.
2. The design follows an **unlicensed** upstream, and 13 lines match it exactly (mostly idioms). Ideas are generally not protected, but expression can be. The safest route is to **ask the upstream author for permission or a license**, or at least rewrite the non-idiomatic shared lines, before publishing.
3. Distributing built jars or images also means shipping the bundled libraries' NOTICE and license texts.

When decided, add `LICENSE` (and a `NOTICE` if wanted) and update the README's License line.

`THIRD-PARTY-NOTICES.md` matches the shipped artifacts and versions. That was checked against the image's 94 jars on 2026-12-02.

## 10. Checks not run, and why

| Check | Status |
|---|---|
| A GitHub Actions run | **Cannot be verified before the repository is published.** The workflow passed actionlint, and its Maven and Trivy steps were reproduced locally. |
| Integration tests from the Windows host | **Not run:** the disk filled up during packaging (§3, row 17). Unit tests passed on Windows (JDK 26). |
| JDK 21 on the Windows host | Not installed; JDK 26 was used for the wrapper check. |
| Final `clean verify` after this pass's edits | Not needed: documentation-only edits, proven by checksum (§3) |
| Multiple application instances | Not tested |
| Performance or capacity | Not measured; no throughput figures are claimed |
| Penetration testing or DAST | Not done |
| Re-pulled base image | Not done; the locally cached `eclipse-temurin:21-jre-noble` was used |
| Upstream branches other than `harden-flash-sale` | Not compared |
| Legal review | Outside the scope of an engineering audit |

## 11. Release verdicts

**1. Ready for GitHub source publication: not yet.** Technically, the tree is ready: tests pass, there are no secrets, the documentation matches the behavior, and provenance is disclosed. Blockers:
- **the license decision** (§9);
- **clarifying the upstream relationship:** the design follows an unlicensed public project, so ideally get the author's consent or a license, or at least accept the risk knowingly.

Also review `PROVENANCE.md` and the README acknowledgement, and don't name the GitHub repository "…cleanroom".

**2. Ready for public deployment: no.** Blockers:
- no authentication or authorization;
- no rate limiting;
- two unpatchable critical CVEs on an end-of-life framework line (not reachable today);
- the management port must stay on a private network;
- only one instance has been tested.

Local or trusted-network demos are fine.

**3. Ready to make the stated resume claims: only for accurately worded claims.**

Supported by evidence:
- a Spring Boot / MySQL / Redis (Redisson) flash-sale inventory backend;
- oversell prevention through transactions, JPA optimistic locking and database CHECK constraints, with a supplementary distributed lock and a degraded mode;
- per-customer idempotent purchases;
- Flyway migrations;
- 108 automated tests, including Testcontainers concurrency, rollback and Redis-outage tests, with 94.5% line coverage;
- Docker/Compose, Prometheus/Grafana, a k6 invariant test;
- CI with a vulnerability gate.

The role should be described accurately, for example "conceived, specified and directed an AI-assisted implementation, inspired by an existing open project".

Do **not** claim:
- "production-ready", "deployed" or "secure";
- authentication;
- throughput or latency figures;
- "built from scratch", "solely implemented", "original design" or "clean room".

## 12. Remaining manual decisions and blockers

1. **License:** choose one (§9), add `LICENSE`, and update the README. This blocks source publication.
2. **Upstream:** decide whether to ask Amit Kumar Yadav for permission or a license, and optionally rewrite the 20 + 13 shared lines.
3. **Provenance wording:** confirm that "Conceived and maintained by Puja Debnath" is accurate, and review `PROVENANCE.md`.
4. **Authentication:** choose an identity provider and implement it before any public deployment.
5. **Spring Boot 4 migration:** before 2027-03-31.
6. **Disk space on C::** it was full during this audit. Docker holds about 23 GB (7.8 GB of reclaimable images, 7.4 GB of volumes including the audit caches `fg-m2` and `fg-trivy-cache`, and 5.8 GB of build cache). Free space before running Windows integration tests or the next audit.
7. **After publishing:** confirm the first GitHub Actions run, and enable Dependabot alerts and private vulnerability reporting.
