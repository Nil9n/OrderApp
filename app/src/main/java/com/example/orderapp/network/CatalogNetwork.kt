package com.example.orderapp.network

import android.util.Log
import com.example.orderapp.data.local.CatalogCacheEntity
import com.example.orderapp.data.local.OrderDao
import com.example.orderapp.model.CatalogErrorKind
import com.example.orderapp.model.CatalogItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.SerializationException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

const val SYNC_LOG_TAG = "CatalogSync"
private const val CATALOG_LIMIT = 15
private const val MAX_RETRY_ATTEMPTS = 2

enum class NetworkSimulationMode(val label: String) {
    Normal("Обычно"),
    Slow("Медленный ответ (3.5с)"),
    ServerError("Ошибка сервера (503)"),
    Offline("Нет сети")
}

data class CatalogLoadFailure(
    val message: String,
    val errorKind: CatalogErrorKind,
    val attemptsMade: Int
)

sealed interface CatalogFetchResult {
    data class Success(val itemCount: Int) : CatalogFetchResult
    data class Failure(val failure: CatalogLoadFailure) : CatalogFetchResult
}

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

// Репозиторий только записывает ответ сервера в базу, экраны читают каталог из Room
@Singleton
class CatalogRepository @Inject constructor(
    private val orderDao: OrderDao,
    private val api: CatalogApi
) {
    @Volatile
    var simulationMode: NetworkSimulationMode = NetworkSimulationMode.Normal

    suspend fun refreshCatalog(
        onAttempt: (attempt: Int) -> Unit = {}
    ): CatalogFetchResult {
        var attempt = 0
        while (true) {
            attempt += 1
            onAttempt(attempt)
            try {
                val items = fetchOnce()
                val now = System.currentTimeMillis()
                orderDao.replaceCatalogCache(
                    items.map { CatalogCacheEntity(it.id, it.title, it.priceRub, now) }
                )
                Log.d(SYNC_LOG_TAG, "Успех: получено ${items.size} товаров")
                return CatalogFetchResult.Success(items.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CatalogException) {
                Log.d(SYNC_LOG_TAG, "Ошибка (попытка $attempt): ${e.message}")
                if (e.retryable && attempt <= MAX_RETRY_ATTEMPTS) {
                    delay(500L * attempt)
                } else {
                    return failure(e.message ?: "Ошибка загрузки каталога", e.kind, attempt)
                }
            } catch (e: Exception) {
                Log.d(SYNC_LOG_TAG, "Непредвиденная ошибка: $e")
                return failure(e.message ?: "Непредвиденная ошибка", CatalogErrorKind.Network, attempt)
            }
        }
    }

    private fun failure(message: String, kind: CatalogErrorKind, attempts: Int) =
        CatalogFetchResult.Failure(CatalogLoadFailure(message, kind, attempts))

    private suspend fun fetchOnce(): List<CatalogItem> {
        Log.d(SYNC_LOG_TAG, "Запрос к серверу: GET /products (режим: ${simulationMode.name})")
        when (simulationMode) {
            NetworkSimulationMode.Offline ->
                throw CatalogException.TransientNetwork("Тестовый режим: нет сети")
            NetworkSimulationMode.ServerError ->
                throw CatalogException.RetryableHttp(503)
            NetworkSimulationMode.Slow -> delay(3_500L)
            NetworkSimulationMode.Normal -> Unit
        }

        val response = try {
            api.getProducts(CATALOG_LIMIT)
        } catch (e: SerializationException) {
            throw CatalogException.BadJson(e)
        } catch (e: IOException) {
            throw CatalogException.TransientNetwork("Нет сети или соединение прервано", e)
        }

        val code = response.code()
        if (code in 500..599 || code == 408 || code == 429) {
            throw CatalogException.RetryableHttp(code)
        }
        if (!response.isSuccessful) {
            throw CatalogException.NonRetryableHttp(code)
        }

        val mapped = response.body()?.products.orEmpty()
            .filter { it.title.isNotBlank() }
            .map { dto ->
                CatalogItem(
                    id = dto.id,
                    title = dto.title.trim(),
                    priceRub = (dto.price * 10.0).roundToInt().coerceAtLeast(100)
                )
            }
        if (mapped.isEmpty()) {
            throw CatalogException.EmptyCatalog()
        }
        return mapped
    }
}
