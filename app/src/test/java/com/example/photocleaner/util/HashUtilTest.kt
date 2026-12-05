package com.example.photocleaner.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.MessageDigest

class HashUtilTest {

    @Test
    fun hamming_is_zero_for_identical_hashes() {
        assertEquals(0, HashUtil.hamming(0x123456789ABCDEFL, 0x123456789ABCDEFL))
    }

    @Test
    fun hamming_counts_differing_bits() {
        assertEquals(2, HashUtil.hamming(0b1010L, 0b1100L))
        assertEquals(3, HashUtil.hamming(0b1010L, 0b1101L))
    }

    @Test
    fun hamming_handles_full_64_bits() {
        assertEquals(64, HashUtil.hamming(0L, -1L))
    }

    @Test
    fun partial_hash_reads_only_up_to_limit() {
        val data = ByteArray(256) { it.toByte() }
        val expected = MessageDigest.getInstance("SHA-256")
            .digest(data.copyOfRange(0, 16))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

        val actual = HashUtil.partialSha256(ByteArrayInputStream(data), 16)

        assertEquals(expected, actual)
    }

    @Test
    fun similar_hashes_are_within_threshold() {
        val base = 0b10110100L
        val similar = base xor 1L
        assertTrue(HashUtil.hamming(base, similar) <= 1)
    }
}
