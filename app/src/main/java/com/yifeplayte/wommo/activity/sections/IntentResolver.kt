package com.yifeplayte.wommo.activity.sections

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yifeplayte.wommo.R
import com.yifeplayte.wommo.activity.ui.SPSwitch
import com.yifeplayte.wommo.activity.ui.SectionTitle
import com.yifeplayte.wommo.utils.Build.HYPER_OS_VERSION
import top.yukonga.miuix.kmp.basic.Card

fun LazyListScope.intentResolver() {
    if (HYPER_OS_VERSION >= 2) {
        item {
            SectionTitle(
                titleId = R.string.intent_resolver,
                packages = listOf("com.android.intentresolver"),
            )
        }
        item {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp)
            ) {
                SPSwitch(
                    key = "use_aosp_share_sheet",
                    titleId = R.string.use_aosp_share_sheet,
                    summaryId = R.string.use_aosp_share_sheet_tips,
                )
                SPSwitch(
                    key = "use_theme_icons_in_share_sheet",
                    titleId = R.string.use_theme_icons_in_share_sheet,
                    summaryId = R.string.use_theme_icons_in_share_sheet_tips,
                )
                SPSwitch(
                    key = "honor_display_activity_icon",
                    titleId = R.string.honor_display_activity_icon,
                    summaryId = R.string.honor_display_activity_icon_tips,
                )
            }
        }
    }
}
