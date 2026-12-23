package com.ahbiyout.photocleaner.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CreationOrderTest {

    data class Item(val id: Int, val dateTaken: Long, val image: Boolean = true)

    private fun order(items: List<Item>, preserveOrder: Boolean) = creationOrder(
        items = items,
        isImage = { it.image },
        dateTaken = { it.dateTaken },
        preserveOrder = preserveOrder
    )

    @Test
    fun preserve_order_keeps_input_order() {
        val items = listOf(
            Item(1, dateTaken = 300),
            Item(2, dateTaken = 100),
            Item(3, dateTaken = 200)
        )
        assertEquals(listOf(1, 2, 3), order(items, preserveOrder = true).map { it.id })
    }

    @Test
    fun default_sorts_by_date_taken() {
        val items = listOf(
            Item(1, dateTaken = 300),
            Item(2, dateTaken = 100),
            Item(3, dateTaken = 200)
        )
        assertEquals(listOf(2, 3, 1), order(items, preserveOrder = false).map { it.id })
    }

    @Test
    fun non_images_are_excluded_in_both_modes() {
        val items = listOf(
            Item(1, dateTaken = 300),
            Item(2, dateTaken = 100, image = false),
            Item(3, dateTaken = 200)
        )
        assertEquals(listOf(1, 3), order(items, preserveOrder = true).map { it.id })
        assertEquals(listOf(3, 1), order(items, preserveOrder = false).map { it.id })
    }
}
