package com.example.orderapp.network

import com.example.orderapp.model.CatalogErrorKind
import com.example.orderapp.model.CatalogItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

private const val CATALOG_URL = "https://dummyjson.com/products?limit=15"
private const val CONNECT_TIMEOUT_MS = 5_000
private const val READ_TIMEOUT_MS = 5_000
private const val MAX_RETRY_ATTEMPTS = 2

data class CatalogLoadFailure(
    val message: String,
    val errorKind: CatalogErrorKind,
    val attemptsMade: Int
)

sealed interface CatalogFetchResult {
    data class Success(val items: List<CatalogItem>) : CatalogFetchResult
    data class Failure(val failure: CatalogLoadFailure) : CatalogFetchResult
}

@Serializable
private data class DummyProductsResponse(
    val products: List<DummyProductDto> = emptyList()
)

@Serializable
private data class DummyProductDto(
    val id: Int,
    val title: String,
    val price: Double
)

private sealed class CatalogException(
    message: String,
    val kind: CatalogErrorKind,
    val retryable: Boolean,
    cause: Throwable? = null
) : Exception(message, cause) {
    class TransientNetwork(message: String, cause: Throwable? = null) :
        CatalogException(message, CatalogErrorKind.Network, retryable = true, cause)

    class RetryableHttp(val code: Int) :
        CatalogException("Ошибка сервера (HTTP $code)", CatalogErrorKind.Http(code), retryable = true)

    class NonRetryableHttp(val code: Int) :
        CatalogException("Ошибка запроса (HTTP $code)", CatalogErrorKind.Http(code), retryable = false)

    class BadJson(cause: Throwable? = null) :
        CatalogException("Некорректный формат ответа сервера", CatalogErrorKind.Serialization, retryable = false, cause)

    class EmptyCatalog :
        CatalogException("Сервер вернул пустой список товаров", CatalogErrorKind.EmptyData, retryable = false)
}

class CatalogRepository(
    private val endpointUrl: String = CATALOG_URL,
    private val json: Json = NetworkJson.instance
) {
    suspend fun loadCatalogWithRetry(
        onAttemptState: (attempt: Int, isRetrying: Boolean) -> Unit = { _, _ -> }
    ): CatalogFetchResult {
        var attempt = 0
        while (true) {
            attempt += 1
            onAttemptState(attempt, attempt > 1)
            try {
                val items = fetchOnce()
                return CatalogFetchResult.Success(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CatalogException) {
                val retriesUsed = attempt - 1
                if (e.retryable && retriesUsed < MAX_RETRY_ATTEMPTS) {
                    delay(500L * attempt)
                } else {
                    return CatalogFetchResult.Failure(
                        CatalogLoadFailure(
                            message = e.message ?: "Ошибка загрузки каталога",
                            errorKind = e.kind,
                            attemptsMade = attempt
                        )
                    )
                }
            } catch (e: Exception) {
                return CatalogFetchResult.Failure(
                    CatalogLoadFailure(
                        message = e.message ?: "Непредвиденная ошибка",
                        errorKind = CatalogErrorKind.Network,
                        attemptsMade = attempt
                    )
                )
            }
        }
    }

    private suspend fun fetchOnce(): List<CatalogItem> = withContext(Dispatchers.IO) {
        val connection = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
        }

        try {
            connection.connect()
            val code = connection.responseCode
            if (code in 500..599 || code == 408 || code == 429) {
                throw CatalogException.RetryableHttp(code)
            }
            if (code !in 200..299) {
                throw CatalogException.NonRetryableHttp(code)
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val parsed = try {
                json.decodeFromString<DummyProductsResponse>(body)
            } catch (e: SerializationException) {
                throw CatalogException.BadJson(e)
            }

            val mapped = parsed.products
                .filter { it.title.isNotBlank() }
                .map { dto ->
                    val rubPrice = (dto.price * 10.0).roundToInt().coerceAtLeast(100)
                    CatalogItem(
                        id = dto.id,
                        title = dto.title.trim(),
                        priceRub = rubPrice
                    )
                }

            if (mapped.isEmpty()) {
                throw CatalogException.EmptyCatalog()
            }
            mapped
        } catch (e: CancellationException) {
            throw e
        } catch (e: CatalogException) {
            throw e
        } catch (e: IOException) {
            throw CatalogException.TransientNetwork(
                "Нет сети или соединение прервано",
                e
            )
        } finally {
            connection.disconnect()
        }
    }
}