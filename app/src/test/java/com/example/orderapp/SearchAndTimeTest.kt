package com.example.orderapp

import com.example.orderapp.its_ui.formatRelativeTime
import com.example.orderapp.model.Order
import com.example.orderapp.model.matches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class SearchAndTimeTest {

    private val noon = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 14, 12, 0, 0) }.timeInMillis
    private val minute = 60_000L
    private val hour = 60 * minute

    @Test
    fun relativeTime() {
        assertEquals("только что", formatRelativeTime(noon - 30_000, noon))
        assertEquals("3 мин назад", formatRelativeTime(noon - 3 * minute, noon))
        assertEquals("2 ч назад", formatRelativeTime(noon - 2 * hour, noon))
        assertEquals("вчера", formatRelativeTime(noon - 24 * hour, noon))
    }

    @Test
    fun searchIgnoresCaseAndChecksProduct() {
        val order = Order("1", "Заказ №1", catalogProductTitle = "Red Lipstick")
        assertTrue(order.matches("заказ"))
        assertTrue(order.matches(" lipstick "))
        assertTrue(order.matches(""))
        assertFalse(order.matches("mascara"))
    }
}
