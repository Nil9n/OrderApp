package com.example.orderapp.network

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

@Serializable
data class DummyProductsResponse(
    val products: List<DummyProductDto> = emptyList()
)

@Serializable
data class DummyProductDto(
    val id: Int,
    val title: String,
    val price: Double
)

interface CatalogApi {
    @GET("products")
    suspend fun getProducts(@Query("limit") limit: Int): Response<DummyProductsResponse>
}
