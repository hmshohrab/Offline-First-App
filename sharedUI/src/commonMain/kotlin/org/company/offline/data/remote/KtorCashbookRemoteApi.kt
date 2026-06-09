package org.company.offline.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import org.company.offline.domain.AuthTokens
import org.company.offline.domain.ChangeLog
import org.company.offline.domain.RemoteSnapshot

/**
 * Minimal token storage contract. Back it with encrypted storage on Android/iOS in production.
 */
interface AuthTokenStore {
    suspend fun accessToken(): String?
    suspend fun refreshToken(): String?
    suspend fun save(tokens: AuthTokens)
    suspend fun clear()
}

class InMemoryAuthTokenStore(initialTokens: AuthTokens? = null) : AuthTokenStore {
    private val mutex = Mutex()
    private var tokens = initialTokens

    override suspend fun accessToken(): String? = mutex.withLock { tokens?.accessToken }
    override suspend fun refreshToken(): String? = mutex.withLock { tokens?.refreshToken }
    override suspend fun save(tokens: AuthTokens) = mutex.withLock { this.tokens = tokens }
    override suspend fun clear() = mutex.withLock { tokens = null }
}

class RemoteApiException(message: String, val statusCode: Int? = null) : RuntimeException(message)

@Serializable
data class PushChangeRequest(val change: ChangeLog)

@Serializable
data class PushChangeResponse(
    val result: String,
    val serverVersion: Long? = null,
    val serverPayload: String? = null,
    val alreadyProcessed: Boolean = false,
    val reason: String? = null,
)

@Serializable
data class RefreshTokenRequest(val refreshToken: String)

/**
 * Real HTTP implementation for production. It keeps Store-like repository code unchanged while
 * swapping the sample in-memory server for your backend.
 *
 * Expected server contract:
 * - GET  /v1/books/{bookUid}/snapshot -> RemoteSnapshot
 * - POST /v1/sync/changes             -> PushChangeResponse
 * - POST /v1/auth/refresh             -> AuthTokens
 *
 * The `Idempotency-Key` header must be persisted server-side and return the same result when a
 * client retries the same outbox row after network interruption.
 */
class KtorCashbookRemoteApi(
    private val client: HttpClient,
    private val baseUrl: String,
    private val tokenStore: AuthTokenStore? = null,
) : CashbookRemoteApi {

    override suspend fun fetchSnapshot(bookUid: String): RemoteSnapshot = authorizedRequest { token ->
        get("${baseUrl.trimEnd('/')}/v1/books/$bookUid/snapshot") {
            bearer(token)
        }
    }

    override suspend fun pushChange(change: ChangeLog): PushResult {
        val response: PushChangeResponse = authorizedRequest { token ->
            post("${baseUrl.trimEnd('/')}/v1/sync/changes") {
                contentType(ContentType.Application.Json)
                header("Idempotency-Key", change.idempotencyKey)
                bearer(token)
                setBody(PushChangeRequest(change))
            }
        }
        return when (response.result) {
            "applied" -> PushResult.Applied(
                serverVersion = response.serverVersion ?: 0,
                serverPayload = response.serverPayload,
                alreadyProcessed = response.alreadyProcessed,
            )
            "conflict" -> PushResult.Conflict(
                serverVersion = response.serverVersion ?: 0,
                serverPayload = response.serverPayload
                    ?: throw RemoteApiException("Conflict response is missing serverPayload"),
            )
            "rejected" -> PushResult.Rejected(response.reason ?: "Server rejected the change")
            else -> PushResult.Rejected("Unknown push result '${response.result}'")
        }
    }

    private suspend inline fun <reified T> authorizedRequest(
        crossinline block: suspend HttpClient.(String?) -> HttpResponse,
    ): T {
        val first = client.block(tokenStore?.accessToken())
        val response = if (first.status == HttpStatusCode.Unauthorized && refreshSession()) {
            client.block(tokenStore?.accessToken())
        } else {
            first
        }
        if (response.status.value !in 200..299) {
            throw RemoteApiException("Remote API failed with HTTP ${response.status.value}", response.status.value)
        }
        return response.body()
    }

    private suspend fun refreshSession(): Boolean {
        val store = tokenStore ?: return false
        val refreshToken = store.refreshToken() ?: return false
        val response = client.post("${baseUrl.trimEnd('/')}/v1/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody(RefreshTokenRequest(refreshToken))
        }
        if (response.status.value !in 200..299) {
            store.clear()
            return false
        }
        store.save(response.body<AuthTokens>())
        return true
    }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String?) {
        if (!token.isNullOrBlank()) header(HttpHeaders.Authorization, "Bearer $token")
    }
}
