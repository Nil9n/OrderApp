package com.example.orderapp.network

import kotlinx.serialization.json.Json

object NetworkJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
    }
}