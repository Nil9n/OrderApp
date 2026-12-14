package com.example.orderapp.model

data class CatalogItem(
    val id: Int,
    val title: String,
    val priceRub: Int
)

sealed interface CatalogErrorKind {
    data object Network : CatalogErrorKind
    data class Http(val code: Int) : CatalogErrorKind
    data object Serialization : CatalogErrorKind
    data object EmptyData : CatalogErrorKind
}

sealed interface CatalogUiState {
    data object Idle : CatalogUiState
    data class Loading(val attempt: Int = 1) : CatalogUiState
    data class Success(
        val items: List<CatalogItem>,
        val lastSyncMillis: Long?,
        val isRefreshing: Boolean = false,
        // Не null, если последнее обновление не удалось и показаны сохранённые данные
        val warningMessage: String? = null
    ) : CatalogUiState
    data class Error(
        val message: String,
        val errorKind: CatalogErrorKind,
        val attemptsMade: Int
    ) : CatalogUiState
}