package com.example.harpapp.presentation.ui.components

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlin.math.max

internal const val NAV_INDICATOR_ALPHA = 0.14f

@Composable
internal fun NavItemIcon(item: NavBarItem) {
    Icon(
        imageVector = item.icon,
        contentDescription = stringResource(item.titleResId)
    )
}

@Composable
internal fun NavItemLabel(item: NavBarItem) {
    val fontScale = LocalDensity.current.fontScale

    Text(
        text = stringResource(item.titleResId),
        fontSize = (11f / max(1f, fontScale)).sp,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip
    )
}
