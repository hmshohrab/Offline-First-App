package org.company.offline

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import org.company.offline.theme.AppTheme
import org.company.offline.ui.CashbookScreen

@Preview
@Composable
fun App(
    onThemeChanged: @Composable (isDark: Boolean) -> Unit = {}
) = AppTheme(onThemeChanged) {
    CashbookScreen()
}
