# Offline App — Store5-inspired Offline-first Cashbook

This Kotlin Multiplatform sample implements a practical offline-first cashbook data layer inspired by the Mobile Native Foundation Store architecture. The code does **not** copy Store internals; it applies the same architectural ideas in app-specific code.

## What is implemented

- Room KMP local database as the Source of Truth.
- Store-like read pipeline:
  - `StoreReadRequest.cached/fresh/skipMemory`
  - `StoreReadResponse.Loading/Data/Error/NoNewData`
  - `Fetcher`
  - `SourceOfTruth`
  - `Validator`
  - TTL `MemoryCache`
  - in-flight fetch de-duplication.
- Cashbook domain:
  - books
  - accounts
  - categories
  - entries
  - outbox/change logs.
- Local-first writes:
  - create income/expense
  - update entry
  - delete via tombstone.
- Sync engine:
  - retries `PENDING` and `FAILED` changes
  - marks `SYNCING`, `SYNCED`, `FAILED`, `CONFLICT`
  - applies server echo payloads back into Room
  - supports idempotency keys
  - supports optimistic concurrency through `baseVersion`
  - includes an `UpdatedAtConflictResolver`.
- Platform-neutral `SyncScheduler` plus Android WorkManager, iOS app-refresh bridge, and desktop lifecycle wrappers.
- Compose UI demo:
  - observe local DB first
  - add expense
  - add income
  - delete entry
  - fresh read
  - sync outbox
  - toggle network.
- Real `KtorCashbookRemoteApi` with bearer auth, refresh-token retry, and `Idempotency-Key` header support.
- Conflict review UI for unresolved `CONFLICT` rows.
- Common tests covering local-first writes, sync success/failure, tombstones, fresh reads, conflict rebase, idempotency, multi-entity ordering, and Ktor remote contract.

## Run

### Android

```bash
./gradlew :androidApp:assembleDebug
```

### Desktop

```bash
./gradlew :desktopApp:run
```

### Web

```bash
./gradlew :webApp:jsBrowserDevelopmentRun
```

## Important files

| Area | Path |
|---|---|
| Domain models | `sharedUI/src/commonMain/kotlin/org/company/offline/domain/CashbookModels.kt` |
| Store-like read layer | `sharedUI/src/commonMain/kotlin/org/company/offline/storelike/StoreLike.kt` |
| Room database | `sharedUI/src/commonMain/kotlin/org/company/offline/data/local` |
| Source of Truth adapter | `sharedUI/src/commonMain/kotlin/org/company/offline/data/local/SourceOfTruths.kt` |
| Remote API contract + in-memory server | `sharedUI/src/commonMain/kotlin/org/company/offline/data/remote/CashbookRemoteApi.kt` |
| Real Ktor remote API | `sharedUI/src/commonMain/kotlin/org/company/offline/data/remote/KtorCashbookRemoteApi.kt` |
| Entry repository | `sharedUI/src/commonMain/kotlin/org/company/offline/data/repository/EntryRepository.kt` |
| Sync engine | `sharedUI/src/commonMain/kotlin/org/company/offline/sync/SyncEngine.kt` |
| Periodic sync policy | `sharedUI/src/commonMain/kotlin/org/company/offline/sync/SyncScheduler.kt` |
| UI demo | `sharedUI/src/commonMain/kotlin/org/company/offline/ui/CashbookScreen.kt` |
| Tests | `sharedUI/src/commonTest/kotlin/org/company/offline/OfflineArchitectureTest.kt` |
| Architecture docs | `ARCHITECTURE.MD` |
| Checklist | `OFFLINE_FIRST_CHECKLIST.MD` |

## Production wiring notes

The production-side scaffolds are now included in code. What remains is environment-specific wiring:

1. Point `createProductionRemoteApi()` to your real base URL.
2. Back `AuthTokenStore` with encrypted platform storage.
3. Implement the backend contract in `docs/PRODUCTION_SYNC_SERVER_CONTRACT.md`.
4. Add the iOS background-task identifier from `docs/BACKGROUND_SYNC_SETUP.md` to the real app `Info.plist`.
5. When Room schema changes, increment `AppDatabaseSchema.VERSION` and add a real migration test.
