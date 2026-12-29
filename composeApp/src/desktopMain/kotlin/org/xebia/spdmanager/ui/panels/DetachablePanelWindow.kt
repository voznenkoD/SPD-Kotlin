package org.xebia.spdmanager.ui.panels

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Window

/**
 * Renders [content] in a pop-out window while [PanelEntry.windowOpen] is set — either by the
 * [PanelIconStrip] for an undocked region, or by a docked panel asking for its full view (the
 * wave "Details" button). Declared inside a screen composable so the windowed content shares the
 * screen's ViewModel/state. Closing the window only clears [PanelEntry.windowOpen]; the region's
 * docked state is left untouched.
 */
@Composable
fun DetachablePanelWindow(
    entry: PanelEntry,
    region: PanelRegion,
    content: @Composable () -> Unit
) {
    if (entry.windowOpen) {
        Window(
            onCloseRequest = { entry.windowOpen = false },
            title = regionTitle(region)
        ) {
            Box(Modifier.fillMaxSize()) {
                content()
            }
        }
    }
}