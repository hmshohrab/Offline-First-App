# Implementation Notes

## Completed fixes in the previous deep version

- Completed `tombstoneEntry()` so delete now writes a local tombstone and appends an outbox row.
- Converted the local layer documentation and implementation to match the actual Room KMP database.
- Added Room type converters for enum fields.
- Added DAO queries needed for safe updates, deletes, snapshot merge, and retryable changes.
- Added seed data for the default cashbook, account, and categories.
- Fixed `baseVersion` so it uses the version observed before local mutation.
- Added `idempotencyKey` to `ChangeLog`.
- Reworked remote sync simulation into `InMemoryCashbookRemoteApi` with network online/offline behavior, optimistic concurrency, idempotency, delete tombstones, and server echo payloads.
- Improved `SyncEngine` to apply server payloads after successful sync.
- Added conflict resolution with updatedAt-based rebase/server-win behavior.
- Added `SyncScheduler` for shared periodic sync policy.
- Improved Store-like `OfflineStore` with in-flight fetch de-duplication.
- Updated UI with initialization, delete action, and rebased sync status.
- Added tests for tombstone, fresh read, conflict rebase, and idempotency.

## Completed in this production-readiness pass

- Added `KtorCashbookRemoteApi` for real backend endpoints.
- Added `AuthTokenStore`, `InMemoryAuthTokenStore`, refresh-token retry, and `RemoteApiException`.
- Added client-side idempotency header: `Idempotency-Key: ChangeLog.idempotencyKey`.
- Added `RemoteSnapshot` for full cashbook snapshot reads.
- Expanded the in-memory remote server to support books, accounts, categories, and entries.
- Added multi-entity sync ordering in `SyncEngine`:
  - create/update: `BOOK -> ACCOUNT/CATEGORY -> ENTRY`
  - delete: `ENTRY -> CATEGORY -> ACCOUNT -> BOOK`
- Added local create/update/delete helpers for books, accounts, and categories.
- Added `CashbookSnapshotSourceOfTruth` for full snapshot sync architecture.
- Added conflict review rows and UI actions for unresolved `CONFLICT` changes.
- Added platform background sync wrappers:
  - Android WorkManager bridge
  - iOS BGTaskScheduler Swift registrar + Kotlin bridge
  - Desktop lifecycle scheduler
  - Web one-shot bridge
- Added production docs:
  - `docs/PRODUCTION_SYNC_SERVER_CONTRACT.md`
  - `docs/BACKGROUND_SYNC_SETUP.md`
  - `docs/ROOM_MIGRATION_TESTING.md`
- Added production-readiness tests:
  - multi-entity sync ordering
  - observable conflict rows
  - Ktor bearer/idempotency headers
  - auth refresh retry
- Added Room schema version guard through `AppDatabaseSchema.VERSION`.

## Verification status

I attempted local Gradle execution in the sandbox, but the wrapper still tries to download Gradle from `services.gradle.org`, and outbound DNS/network is unavailable in this environment:

```text
java.net.UnknownHostException: services.gradle.org
```

Because of that, I could not run a full Gradle build here. Please run locally:

```bash
chmod +x gradlew
./gradlew clean :sharedUI:allTests
```

For Android:

```bash
./gradlew :androidApp:assembleDebug
```

## Important production note

`InMemoryCashbookRemoteApi` is intentionally kept for local development and deterministic tests. For production, inject `KtorCashbookRemoteApi` through `ProductionAppContainer` and implement the backend contract documented in `docs/PRODUCTION_SYNC_SERVER_CONTRACT.md`.
