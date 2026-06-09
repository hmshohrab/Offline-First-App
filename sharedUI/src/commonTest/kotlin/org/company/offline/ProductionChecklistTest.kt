package org.company.offline

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.company.offline.data.remote.InMemoryAuthTokenStore
import org.company.offline.data.remote.KtorCashbookRemoteApi
import org.company.offline.data.remote.PushChangeResponse
import org.company.offline.di.AppContainer
import org.company.offline.domain.Account
import org.company.offline.domain.AuthTokens
import org.company.offline.domain.Book
import org.company.offline.domain.Category
import org.company.offline.domain.Entry
import org.company.offline.domain.EntryType
import org.company.offline.domain.RemoteSnapshot
import org.company.offline.domain.newUid
import org.company.offline.sync.KeepConflictResolver
import org.company.offline.sync.SyncEngine

class ProductionChecklistTest {
    private val format = Json { ignoreUnknownKeys = true }

    @Test
    fun syncPushesMultipleEntityTypesUsingSafeOrder() = runTest {
        val container = AppContainer(databaseName = "test-${newUid("multi")}.db")
        val book = Book(uid = "book-production", name = "Production Book")
        val account = Account(uid = "account-bank", bookUid = book.uid, name = "Bank")
        val category = Category(uid = "category-sales", bookUid = book.uid, name = "Sales", type = EntryType.INCOME)
        val entry = Entry(
            uid = "entry-sales-1",
            bookUid = book.uid,
            accountUid = account.uid,
            categoryUid = category.uid,
            amount = 1200,
            type = EntryType.INCOME,
            note = "multi entity sync",
        )

        container.database.createBook(book)
        container.database.createAccount(account)
        container.database.createCategory(category)
        container.database.createEntry(entry)

        val result = container.syncEngine.syncPendingOnce()
        val server = container.remoteApi.serverSnapshot(book.uid)

        assertEquals(4, result.applied)
        assertEquals(listOf(book.uid), server.books.map { it.uid })
        assertEquals(listOf(account.uid), server.accounts.map { it.uid })
        assertEquals(listOf(category.uid), server.categories.map { it.uid })
        assertEquals(listOf(entry.uid), server.entries.map { it.uid })
    }

    @Test
    fun conflictRowsAreObservableForManualReview() = runTest {
        val container = AppContainer(databaseName = "test-${newUid("conflict")}.db")
        container.initialize()
        val server = Entry(
            uid = "entry-conflict",
            bookUid = "book-main",
            accountUid = "account-cash",
            categoryUid = "category-food",
            amount = 50,
            type = EntryType.EXPENSE,
            note = "server newer",
            version = 9,
            updatedAt = Long.MAX_VALUE - 1,
        )
        container.remoteApi.seedServerEntry(server)
        container.database.createEntry(server.copy(amount = 60, note = "local older", version = 0, updatedAt = 1))

        val syncEngine = SyncEngine(container.database, container.remoteApi, KeepConflictResolver())
        val result = syncEngine.syncPendingOnce()
        val dashboard = container.dashboard.observeDashboard("book-main").first()

        assertEquals(1, result.conflicts)
        assertEquals(1, dashboard.conflicts.size)
        assertTrue(dashboard.conflicts.first().reason?.contains("serverPayload=") == true)
    }

    @Test
    fun ktorRemoteSendsBearerAndIdempotencyHeaders() = runTest {
        var sawAuthorization = false
        var sawIdempotency = false
        val snapshot = RemoteSnapshot(entries = emptyList())
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/v1/books/book-main/snapshot" -> {
                    sawAuthorization = request.headers[HttpHeaders.Authorization] == "Bearer access-token"
                    respond(
                        content = format.encodeToString(snapshot),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                "/v1/sync/changes" -> {
                    sawIdempotency = request.headers["Idempotency-Key"] != null
                    respond(
                        content = format.encodeToString(PushChangeResponse(result = "applied", serverVersion = 1)),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(format) }
        }
        val api = KtorCashbookRemoteApi(
            client = client,
            baseUrl = "https://api.test",
            tokenStore = InMemoryAuthTokenStore(AuthTokens(accessToken = "access-token")),
        )
        val container = AppContainer(databaseName = "test-${newUid("ktor")}.db")
        container.initialize()
        container.entries.addIncome("book-main", 1, "header test")
        val change = container.database.pendingChanges().first()

        api.fetchSnapshot("book-main")
        api.pushChange(change)

        assertTrue(sawAuthorization)
        assertTrue(sawIdempotency)
    }
    @Test
    fun ktorRemoteRefreshesSessionAfterUnauthorized() = runTest {
        var snapshotCalls = 0
        val tokenStore = InMemoryAuthTokenStore(AuthTokens(accessToken = "expired", refreshToken = "refresh-token"))
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/v1/books/book-main/snapshot" -> {
                    snapshotCalls += 1
                    if (snapshotCalls == 1) {
                        respond("{}", HttpStatusCode.Unauthorized)
                    } else {
                        val authorized = request.headers[HttpHeaders.Authorization] == "Bearer new-access"
                        respond(
                            content = if (authorized) format.encodeToString(RemoteSnapshot()) else "{}",
                            status = if (authorized) HttpStatusCode.OK else HttpStatusCode.Unauthorized,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                }
                "/v1/auth/refresh" -> respond(
                    content = format.encodeToString(AuthTokens(accessToken = "new-access", refreshToken = "new-refresh")),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(format) }
        }
        val api = KtorCashbookRemoteApi(client, "https://api.test", tokenStore)

        api.fetchSnapshot("book-main")

        assertEquals(2, snapshotCalls)
        assertEquals("new-access", tokenStore.accessToken())
    }

}
