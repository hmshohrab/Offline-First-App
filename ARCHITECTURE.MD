# Offline-first Cashbook Architecture

This project is a Store5-inspired offline-first architecture sample for a Kotlin Multiplatform expense/cashbook app.

## Implemented layers

| Layer | Path | Responsibility |
|---|---|---|
| Domain | `sharedUI/src/commonMain/kotlin/org/company/offline/domain` | Cashbook entities, change log/outbox rows, sync status, UID/time helpers |
| Store-like core | `sharedUI/src/commonMain/kotlin/org/company/offline/storelike` | StoreReadRequest, StoreReadResponse, Fetcher, SourceOfTruth, Validator, MemoryCache, OfflineStore |
| Local source | `sharedUI/src/commonMain/kotlin/org/company/offline/data/local` | Room KMP database, DAO, type converters, platform database builders, SourceOfTruth adapter |
| Remote source | `sharedUI/src/commonMain/kotlin/org/company/offline/data/remote` | Remote API contract, deterministic in-memory server, and real Ktor client with auth refresh/idempotency header |
| Repository | `sharedUI/src/commonMain/kotlin/org/company/offline/data/repository` | Read through Store-like layer; write local-first and enqueue outbox logs |
| Sync | `sharedUI/src/commonMain/kotlin/org/company/offline/sync` | Pushes pending changes in entity dependency order, applies server echoes, handles failures/conflicts/rebase, exposes platform background wrappers |
| UI | `sharedUI/src/commonMain/kotlin/org/company/offline/ui` | Compose demo screen observing local DB Flow |
| Tests | `sharedUI/src/commonTest/kotlin/org/company/offline` | Behavior checks for local-first, sync, tombstone, fresh read, conflict, idempotency |

## Read flow

```text
UI
 └─ EntryRepository.streamEntries(bookUid)
     └─ OfflineStore.stream(StoreReadRequest.cached(bookUid))
         ├─ emit Loading
         ├─ check MemoryCache unless skipMemory=true
         ├─ start observing SourceOfTruth = Room Flow via EntriesSourceOfTruth
         ├─ emit Data(origin=SOURCE_OF_TRUTH) whenever Room emits valid local rows
         ├─ if refresh/fresh/no valid local data:
         │    ├─ Fetcher.fetch(bookUid)
         │    ├─ de-duplicate concurrent fetches for the same key
         │    ├─ SourceOfTruth.write(remoteEntries)
         │    ├─ merge remote snapshot without deleting dirty local changes
         │    └─ emit Data(origin=FETCHER)
         └─ otherwise emit NoNewData
```

## Write flow

```text
UI button
 └─ EntryRepository.addExpense/addIncome/updateEntry/deleteEntry
     ├─ ensure default book/account/categories exist
     ├─ write Entry to Room immediately
     ├─ increment local version
     ├─ for delete: set deletedAt tombstone instead of hard delete
     ├─ append ChangeLog with:
     │    ├─ changeSetId
     │    ├─ idempotencyKey
     │    ├─ entityType/entityUid
     │    ├─ operation CREATE/UPDATE/DELETE
     │    ├─ payload JSON
     │    └─ baseVersion observed before mutation
     └─ UI updates from Room Flow before any network call

Sync button / worker
 └─ SyncEngine.syncPendingOnce()
     ├─ read PENDING + FAILED changes
     ├─ sort changes by dependency order:
     │    ├─ create/update: BOOK → ACCOUNT/CATEGORY → ENTRY
     │    └─ delete: ENTRY → CATEGORY → ACCOUNT → BOOK
     ├─ mark each row SYNCING and increment attempts
     ├─ remoteApi.pushChange(change)
     ├─ Applied:
     │    ├─ apply server payload/echo to Room
     │    └─ mark change SYNCED
     ├─ Rejected/error:
     │    └─ mark change FAILED with error message
     └─ Conflict:
          ├─ UpdatedAtConflictResolver checks local vs server updatedAt
          ├─ newer local row: rebase baseVersion and mark PENDING for retry
          ├─ newer server row: apply server payload and mark SYNCED
          └─ unknown merge: mark CONFLICT for review UI
```

## Cache vs Source of Truth

| Piece | Role | Lifetime | UI should trust? |
|---|---|---|---|
| `MemoryCache` | Fast in-process read optimization | TTL-based, cleared with process | Useful for speed, not durable |
| Room Source of Truth | Durable local state | Survives app restart | Yes. UI observes this first |
| Remote API | Server copy / sync target | Network-dependent | Used through fetcher/sync only |
| ChangeLog/outbox | Durable pending writes | Until synced/resolved | Yes. Drives retry/conflict UI |

## Offline behavior

- Reads continue from Room even when remote fetch fails.
- Writes update Room immediately and enqueue a `ChangeLog`.
- Sync failure marks rows `FAILED`, but local data remains visible.
- Failed rows are retryable by the next sync run.
- Deletes are tombstones, so they can be synced later.

## Production replacement points

- `KtorCashbookRemoteApi` is implemented; inject it through `ProductionAppContainer`.
- Keep the `CashbookRemoteApi` interface so repositories and sync do not depend on Ktor directly.
- Use `container.backgroundSync.register()` after login/init to activate platform wake-up wrappers.
- Implement the server contract in `docs/PRODUCTION_SYNC_SERVER_CONTRACT.md`.
- Add Room migration specs whenever you change entities.
