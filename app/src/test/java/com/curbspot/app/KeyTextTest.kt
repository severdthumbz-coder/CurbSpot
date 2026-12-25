package com.curbspot.app

import com.curbspot.app.domain.logic.KeyText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyTextTest {
    private val sample = "0123456789abcdef0123456789abcdef"

    @Test fun `a pasted key is cleaned of spaces, quotes and line breaks`() {
        assertEquals(KeyText.Result.Ok(sample), KeyText.check("  $sample\n"))
        assertEquals(KeyText.Result.Ok(sample), KeyText.check("\"$sample\""))
    }

    @Test fun `things that are not a key are refused with a reason`() {
        listOf("", "   ", "short", "has space inside 0123456789abcdef0123456789", "$sample!!", "x".repeat(200)).forEach {
            assertTrue(it, KeyText.check(it) is KeyText.Result.Bad)
        }
    }
}
