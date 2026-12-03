# Contributing to FlashGuard Inventory

Thanks for your interest in improving FlashGuard Inventory.

## Before you start

- For anything larger than a small fix, open an issue first, so the approach can be agreed before you invest time.
- Changes to the purchase path (`ordering`, `locking`, `catalog.Product`) must keep the guarantees described in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). Explain in your pull request how the change preserves them.

## Development setup

You need JDK 21 and Docker (for the Testcontainers integration tests). Maven is not required, because the wrapper downloads it.

```bash
./mvnw test      # unit and web-layer tests, no Docker needed
./mvnw verify    # also the integration tests against MySQL and Redis containers, plus the coverage gate
```

On Windows, use `mvnw.cmd`.

## Pull request checklist

- [ ] `./mvnw verify` passes locally.
- [ ] New behaviour has tests. Concurrency changes have an integration test that asserts **persisted** stock and orders, not just HTTP status codes.
- [ ] Schema changes are a new Flyway migration; existing migrations are never edited.
- [ ] New configuration is documented in `docs/OPERATIONS.md`, and in `.env.example` if Docker Compose needs it.
- [ ] No credentials, tokens or personal data in code, tests, logs or fixtures.
- [ ] Any code or asset copied from elsewhere is compatible with the project license and is listed in `THIRD-PARTY-NOTICES.md`.

## Code style

- Package by feature (`catalog`, `ordering`, `locking`); keep controllers thin, and keep business rules in the domain classes and services.
- Errors are `DomainException` subclasses with a stable `code`. Do not return exception messages from unexpected failures.
- Keep metric tags low-cardinality: never tag with product, order or customer ids.

## Reporting security issues

Please do not open a public issue for a security vulnerability. Report it privately through GitHub's "Report a vulnerability" button on the repository's Security tab (the maintainer must enable private vulnerability reporting).
