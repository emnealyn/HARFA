package com.example.harpapp.presentation.ui.components.guide

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.example.harpapp.R

enum class GuideTab(@StringRes val title: Int, val icon: ImageVector) {
    HARP(R.string.key_info_tab_harp, Icons.Default.Piano),
    SCALES(R.string.key_info_tab_scales, Icons.Default.MusicNote)
}

@Composable
fun GuideTabs(selectedTab: GuideTab, onTabSelect: (GuideTab) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        GuideTab.entries.forEachIndexed { index, tab ->
            SegmentedButton(
                selected = tab == selectedTab,
                onClick = { onTabSelect(tab) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = GuideTab.entries.size),
                icon = {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = null,
                        modifier = Modifier.size(SegmentedButtonDefaults.IconSize)
                    )
                }
            ) {
                Text(stringResource(tab.title))
            }
        }
    }
}
