package com.example.orderapp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

private const val CATALOG_URL = "https://dummyjson.com/products?limit=15"
private const val CONNECT_TIMEOUT_MS = 5_000
private const val READ_TIMEOUT_MS = 5_000
private const val MAX_RETRY_ATTEMPTS = 2

data class CatalogItem(
    val id: Int,
    val title: String,
    val priceRub: Int
)

sealed interface CatalogUiState {
    data object Idle : CatalogUiState
    data object Loading : CatalogUiState
    data class Success(
        val items: List<CatalogItem>,
        val fromCache: Boolean = false
    ) : CatalogUiState
    data class Error(
        val message: String,
        val attemptsMade: Int,
        val canRetry: Boolean = true
    ) : CatalogUiState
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

private class TransientNetworkException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

class CatalogRepository(
    private val endpointUrl: String = CATALOG_URL
) {
    private val jsonParser = Json {
        ignoreUnknownKeys = true
    }

    suspend fun loadCatalogWithRetry(
        onAttemptState: (attempt: Int, isRetrying: Boolean) -> Unit = { _, _ -> }
    ): Result<List<CatalogItem>> {
        var attempt = 0
        while (true) {
            attempt += 1
            onAttemptState(attempt, attempt > 1)
            try {
                val items = fetchOnce()
                return Result.success(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TransientNetworkException) {
                val retriesUsed = attempt - 1
                if (retriesUsed < MAX_RETRY_ATTEMPTS) {
                    val pauseMs = 500L * attempt
                    delay(pauseMs)
                } else {
                    return Result.failure(
                        IllegalStateException(
                            "Не удалось загрузить каталог после $attempt попыток: ${e.message}",
                            e
                        )
                    )
                }
            } catch (e: Exception) {
                return Result.failure(
                    IllegalStateException(
                        e.message ?: "Ошибка при загрузке каталога",
                        e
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
                throw TransientNetworkException("Временная ошибка сервера (HTTP $code)")
            }
            if (code !in 200..299) {
                throw IOException("Сервер вернул код HTTP $code")
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val parsed = jsonParser.decodeFromString<DummyProductsResponse>(body)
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
                throw IOException("Сервер вернул пустой список товаров")
            }
            mapped
        } catch (e: CancellationException) {
            throw e
        } catch (e: TransientNetworkException) {
            throw e
        } catch (e: IOException) {
            throw TransientNetworkException("Проблема с сетью: ${e.message ?: "нет соединения"}", e)
        } finally {
            connection.disconnect()
        }
    }
}