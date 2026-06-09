# Production Sync Server Contract

This project now contains a real Ktor client implementation: `KtorCashbookRemoteApi`.
Keep `InMemoryCashbookRemoteApi` only for previews and unit tests.

## Endpoints expected by the Ktor client

### GET `/v1/books/{bookUid}/snapshot`

Returns a full cashbook snapshot in dependency order:

```json
{
  "books": [],
  "accounts": [],
  "categories": [],
  "entries": []
}
```

The shape maps to `RemoteSnapshot`.

### POST `/v1/sync/changes`

Headers:

```http
Authorization: Bearer <access-token>
Idempotency-Key: <ChangeLog.idempotencyKey>
Content-Type: application/json
```

Body:

```json
{
  "change": { "...": "ChangeLog serialized payload" }
}
```

Response shape:

```json
{
  "result": "applied|conflict|rejected",
  "serverVersion": 1,
  "serverPayload": "serialized entity payload",
  "alreadyProcessed": false,
  "reason": null
}
```

## Required server behavior

1. Persist every `Idempotency-Key` with the resulting server response.
2. If the same key is received again, return the same logical result and set `alreadyProcessed=true`.
3. Use `ChangeLog.baseVersion` for optimistic concurrency.
4. Return `conflict` when the server row version is newer than the client's base version.
5. Store deletes as tombstones, not hard deletes.
6. Apply multi-entity dependency order: books, accounts/categories, entries. Deletes should reverse that order.

## Authentication

`KtorCashbookRemoteApi` automatically retries once after HTTP `401` by calling:

```http
POST /v1/auth/refresh
```

with:

```json
{ "refreshToken": "..." }
```

and expects `AuthTokens` as the response.
