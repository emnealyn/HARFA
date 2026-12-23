package com.example.harpapp.presentation.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowLayoutTest {

    @Test
    fun `phone in landscape is a low window`() {
        assertTrue(isLowWindow(width = 640.dp, height = 360.dp))
        assertTrue(isLowWindow(width = 915.dp, height = 412.dp))
    }

    @Test
    fun `phone in portrait is not a low window`() {
        assertFalse(isLowWindow(width = 412.dp, height = 915.dp))
    }

    @Test
    fun `tablet in landscape is not a low window`() {
        assertFalse(isLowWindow(width = 1280.dp, height = 800.dp))
    }

    @Test
    fun `narrow split screen window is not a low window`() {
        assertFalse(isLowWindow(width = 412.dp, height = 400.dp))
    }

    @Test
    fun `limits are 600 by 480`() {
        assertTrue(isLowWindow(width = 600.dp, height = 479.dp))
        assertFalse(isLowWindow(width = 599.dp, height = 479.dp))
        assertFalse(isLowWindow(width = 600.dp, height = 480.dp))
    }
}
