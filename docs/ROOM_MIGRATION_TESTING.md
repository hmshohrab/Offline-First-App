# Room Migration Testing Policy

Current schema version is exposed as:

```kotlin
AppDatabaseSchema.VERSION
```

Current exported schema:

```text
sharedUI/schemas/org.company.offline.data.local.AppDatabase/1.json
```

When schema changes:

1. Increment `AppDatabaseSchema.VERSION`.
2. Export the new Room schema JSON.
3. Add an Android instrumentation migration test with Room `MigrationTestHelper`.
4. Verify old user data survives: books, accounts, categories, entries, change_logs/outbox, tombstones, and conflict rows.
5. Never use destructive migration in production for this app.

A common policy guard exists in:

```text
sharedUI/src/commonTest/kotlin/org/company/offline/RoomMigrationPolicyTest.kt
```

Because there is no schema v2 yet, no real v1→v2 migration is required in this sample.
