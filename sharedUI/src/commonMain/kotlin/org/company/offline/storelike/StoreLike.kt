package org.company.offline.storelike

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

sealed class StoreReadRequest<Key> {
    abstract val key: Key
    abstract val refresh: Boolean
    abstract val skipMemory: Boolean

    data class Cached<Key>(
        override val key: Key,
        override val refresh: Boolean = false,
        override val skipMemory: Boolean = false,
    ) : StoreReadRequest<Key>()

    data class Fresh<Key>(
        override val key: Key,
        override val refresh: Boolean = true,
        override val skipMemory: Boolean = true,
    ) : StoreReadRequest<Key>()

    companion object {
        fun <Key> cached(key: Key, refresh: Boolean = false): StoreReadRequest<Key> =
            Cached(key = key, refresh = refresh, skipMemory = false)

        fun <Key> fresh(key: Key): StoreReadRequest<Key> = Fresh(key = key)

        fun <Key> skipMemory(key: Key, refresh: Boolean = false): StoreReadRequest<Key> =
            Cached(key = key, refresh = refresh, skipMemory = true)
    }
}

sealed class StoreReadResponse<out Value> {
    data object Loading : StoreReadResponse<Nothing>()
    data class Data<Value>(val value: Value, val origin: DataOrigin) : StoreReadResponse<Value>()
    data class Error(val throwable: Throwable, val origin: ErrorOrigin) : StoreReadResponse<Nothing>()
    data object NoNewData : StoreReadResponse<Nothing>()
}

enum class DataOrigin { MEMORY, SOURCE_OF_TRUTH, FETCHER }
enum class ErrorOrigin { FETCHER, SOURCE_OF_TRUTH, CACHE }

fun interface Fetcher<Key, Network> {
    suspend fun fetch(key: Key): Network
}

interface SourceOfTruth<Key, Local, Network> {
    fun read(key: Key): Flow<Local?>
    suspend fun write(key: Key, value: Network)
    suspend fun delete(key: Key)
    suspend fun deleteAll()
}

fun interface Validator<Value> {
    fun isValid(value: Value): Boolean
}

class MemoryCache<Key, Value>(private val ttlMillis: Long? = null) {
    private data class CacheItem<Value>(val value: Value, val createdAt: Long)
    private val mutex = Mutex()
    private val values = mutableMapOf<Any?, CacheItem<Value>>()

    suspend fun get(key: Key): Value? = mutex.withLock {
        val item = values[key] ?: return@withLock null
        val ttl = ttlMillis
        if (ttl != null && Clock.System.now().toEpochMilliseconds() - item.createdAt > ttl) {
            values.remove(key)
            null
        } else {
            item.value
        }
    }

    suspend fun put(key: Key, value: Value) {
        mutex.withLock {
            values[key] = CacheItem(value, Clock.System.now().toEpochMilliseconds())
        }
    }

    suspend fun invalidate(key: Key) {
        mutex.withLock { values.remove(key) }
    }

    suspend fun clear() = mutex.withLock { values.clear() }
}

class OfflineStore<Key, Local : Any, Network : Local>(
    private val fetcher: Fetcher<Key, Network>,
    private val sourceOfTruth: SourceOfTruth<Key, Local, Network>?,
    private val memoryCache: MemoryCache<Key, Local> = MemoryCache(ttlMillis = 5 * 60 * 1000),
    private val validator: Validator<Local> = Validator { true },
) {
    private val inFlightGuard = Mutex()
    private val inFlightFetches = mutableMapOf<Any?, CompletableDeferred<Network>>()

    fun stream(request: StoreReadRequest<Key>): Flow<StoreReadResponse<Local>> = channelFlow {
        send(StoreReadResponse.Loading)

        if (!request.skipMemory) {
            try {
                val cached = memoryCache.get(request.key)
                if (cached != null && validator.isValid(cached) && !request.refresh) {
                    send(StoreReadResponse.Data(cached, DataOrigin.MEMORY))
                }
            } catch (t: Throwable) {
                send(StoreReadResponse.Error(t, ErrorOrigin.CACHE))
            }
        }

        val sot = sourceOfTruth
        if (sot != null) {
            launch {
                sot.read(request.key)
                    .map { local -> local?.takeIf { validator.isValid(it) } }
                    .catch { send(StoreReadResponse.Error(it, ErrorOrigin.SOURCE_OF_TRUTH)) }
                    .collect { local ->
                        if (local != null) {
                            memoryCache.put(request.key, local)
                            send(StoreReadResponse.Data(local, DataOrigin.SOURCE_OF_TRUTH))
                        }
                    }
            }

            val localSnapshot = try {
                sot.read(request.key).firstOrNull()
            } catch (t: Throwable) {
                send(StoreReadResponse.Error(t, ErrorOrigin.SOURCE_OF_TRUTH))
                null
            }
            val validLocalSnapshot = localSnapshot?.takeIf { validator.isValid(it) }
            val shouldFetch = request.refresh || request is StoreReadRequest.Fresh || validLocalSnapshot == null
            if (shouldFetch) {
                try {
                    val network = fetchOnce(request.key)
                    sot.write(request.key, network)
                    memoryCache.put(request.key, network)
                    send(StoreReadResponse.Data(network, DataOrigin.FETCHER))
                } catch (t: Throwable) {
                    send(StoreReadResponse.Error(t, ErrorOrigin.FETCHER))
                }
            } else {
                send(StoreReadResponse.NoNewData)
            }
        } else {
            try {
                val network = fetchOnce(request.key)
                memoryCache.put(request.key, network)
                send(StoreReadResponse.Data(network, DataOrigin.FETCHER))
            } catch (t: Throwable) {
                send(StoreReadResponse.Error(t, ErrorOrigin.FETCHER))
            }
        }
    }

    suspend fun clear() {
        memoryCache.clear()
        sourceOfTruth?.deleteAll()
    }

    private suspend fun fetchOnce(key: Key): Network {
        val (deferred, owner) = inFlightGuard.withLock {
            val existing = inFlightFetches[key]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<Network>()
                inFlightFetches[key] = created
                created to true
            }
        }

        if (!owner) return deferred.await()

        try {
            val result = fetcher.fetch(key)
            deferred.complete(result)
            return result
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            inFlightGuard.withLock { inFlightFetches.remove(key) }
        }
    }
}
