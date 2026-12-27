/*
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metrofy

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Opens the Metrofy account panel from profile avatars.
 * Null when the Metrofy interface is disabled or the host does not support the panel.
 */
val LocalMetrofyOpenProfile = staticCompositionLocalOf<(() -> Unit)?> { null }
