package org.xebia.spdmanager.ui.components.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.xebia.spdmanager.ui.theme.*

/** Small non-blocking "work in progress" chip. */
@Composable
fun BusyIndicator(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(ColorSurface, ShapeCard)
            .border(1.dp, ColorDivider, ShapeCard)
            .padding(horizontal = Spacing.xl, vertical = Spacing.l),
        horizontalArrangement = Arrangement.spacedBy(Spacing.l),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(Spacing.xxl),
            color = ColorAccentOrange,
            strokeWidth = 2.dp
        )
        Text(text, style = Typography.body, color = ColorTextPrimary)
    }
}
