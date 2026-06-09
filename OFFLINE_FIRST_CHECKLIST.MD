# Offline-first Implementation Checklist

## Completed in this ZIP

- [x] UI observes local DB Flow, not network response directly.
- [x] Read path has Store-like request/response wrapper.
- [x] Fetcher abstracts remote API.
- [x] SourceOfTruth abstracts local persistence.
- [x] Memory cache is separate from local DB.
- [x] Concurrent fetches for the same key are de-duplicated.
- [x] Room KMP is used as local Source of Truth.
- [x] Room type converters are added for enum fields.
- [x] Default book/account/category seed data is created.
- [x] Local writes happen immediately.
- [x] Every local mutation appends an outbox/change log.
- [x] `baseVersion` stores the version observed before the mutation.
- [x] Change logs include idempotency keys.
- [x] Sync engine retries pending/failed changes.
- [x] Failed network sync does not remove local data.
- [x] Delete is represented as tombstone.
- [x] Remote snapshot merge preserves dirty local rows.
- [x] Server echo payload is applied back to local DB after successful sync.
- [x] Version conflict handling exists.
- [x] UpdatedAt-based conflict resolver exists.
- [x] Platform-neutral periodic sync policy exists.
- [x] Unit tests cover local-first write, sync, offline failure, tombstone, fresh read, conflict rebase, and idempotency.

## Production checklist items now implemented/scaffolded

- [x] Real Ktor endpoint implementation added: `KtorCashbookRemoteApi`.
- [x] Server-side idempotency contract documented and client sends `ChangeLog.idempotencyKey` as `Idempotency-Key`.
- [x] Authentication/session refresh added to the real remote API implementation.
- [x] Platform-specific background wake-up wrappers added:
  - [x] Android WorkManager bridge.
  - [x] iOS BGTaskScheduler/app-refresh Swift registrar + Kotlin bridge.
  - [x] Desktop lifecycle scheduler.
- [x] Room migration policy/test guard added; real v1→v2 migration test is required only when schema version changes.
- [x] Full multi-entity sync ordering added for books/accounts/categories/entries.
- [x] Conflict review UI added for rows that remain `CONFLICT`.
- [x] Ktor remote contract/integration-style tests added with MockEngine.

## Still requires your real environment

- [ ] Implement the backend endpoints described in `docs/PRODUCTION_SYNC_SERVER_CONTRACT.md`.
- [ ] Store auth tokens in encrypted platform storage instead of `InMemoryAuthTokenStore`.
- [ ] Add real server integration tests against your deployed/staging API.
- [ ] Add a concrete Room `MigrationTestHelper` instrumentation test when schema version becomes `2` or higher.
- [ ] Add iOS `BGTaskSchedulerPermittedIdentifiers` to the real app `Info.plist` and connect the Swift registrar from your app delegate.
