package com.example.harpapp.presentation.ui.components.song

import androidx.compose.foundation.gestures.BringIntoViewSpec

object CenteredBringIntoViewSpec : BringIntoViewSpec {

    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float
    ): Float = offset - (containerSize - size) / 2f
}
