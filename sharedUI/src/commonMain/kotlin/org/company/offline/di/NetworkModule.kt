package org.company.offline.di

import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logging
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import org.company.offline.data.remote.AuthTokenStore
import org.company.offline.data.remote.CashbookRemoteApi
import org.company.offline.data.remote.KtorCashbookRemoteApi

fun createKtorHttpClient(): HttpClient = HttpClient {
    install(ContentNegotiation) {
        json(Json {
            ignoreUnknownKeys = true
        })
    }
    install(Logging) {
        level = LogLevel.INFO
    }
}

fun createProductionRemoteApi(
    baseUrl: String,
    tokenStore: AuthTokenStore,
    client: HttpClient = createKtorHttpClient(),
): CashbookRemoteApi = KtorCashbookRemoteApi(
    client = client,
    baseUrl = baseUrl,
    tokenStore = tokenStore,
)
