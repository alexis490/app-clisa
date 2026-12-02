package com.example.app_clisa.data

import com.example.app_clisa.data.backend.ClisaBackendClient
import com.example.app_clisa.data.backend.BackendFailure
import com.example.app_clisa.data.backend.FirebaseBackendSession

/** Per-user novelty state is read and written through the authenticated inventory service. */
internal class ProductNoveltyRepository(
    private val client: ClisaBackendClient = ClisaBackendClient(FirebaseBackendSession())
) {
    val currentUid: String? get() = client.currentUid

    suspend fun pendingProducts(ids: List<String>) = PerformanceMetrics.measure("products", "product_novelties_request") {
        client.pendingProductNovelties(ids)
    }
    suspend fun pendingCategories(ids: List<String>) = PerformanceMetrics.measure("products", "category_novelties_request") {
        client.pendingCategoryNovelties(ids)
    }
    suspend fun markReviewed(productId: String) = PerformanceMetrics.measure("products", "mark_product_novelty_reviewed") {
        client.markProductNoveltyReviewed(productId)
    }

    fun errorMessage(error: Exception): String = when (error) {
        is BackendFailure -> error.message ?: error.problem.userMessage
        else -> inventoryError(error)
    }
}
