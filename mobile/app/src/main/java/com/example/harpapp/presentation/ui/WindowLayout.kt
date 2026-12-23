package com.example.harpapp.presentation.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val CompactHeightLimit = 480.dp
private val MinRailWindowWidth = 600.dp

fun isLowWindow(width: Dp, height: Dp): Boolean =
    height < CompactHeightLimit && width >= MinRailWindowWidth

@Composable
fun isLowWindow(): Boolean {
    val size = LocalWindowInfo.current.containerDpSize
    return isLowWindow(width = size.width, height = size.height)
}
