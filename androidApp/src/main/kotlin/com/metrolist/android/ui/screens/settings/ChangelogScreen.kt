@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.android.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.android.ui.component.AdaptiveModalBottomSheet
import com.metrolist.android.update.AppReleaseNotes
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.updates_release_notes_title
import com.metrolist.shared.ui.components.SheetCloseButton
import com.metrolist.shared.ui.components.SheetHeader
import com.metrolist.shared.ui.update.GitHubMarkdown
import com.metrolist.shared.ui.update.rememberReleaseNotesState
import com.mikepenz.markdown.model.State
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReleaseNotesSheet(
    notes: AppReleaseNotes,
    onDismiss: () -> Unit,
    onShown: () -> Unit = {},
) {
    val markdownState = rememberReleaseNotesState(notes.body)
    if (markdownState is State.Loading) return

    AdaptiveModalBottomSheet(onDismissRequest = onDismiss) {
        LaunchedEffect(notes.version) { onShown() }
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SheetHeader(
                    title = stringResource(Res.string.updates_release_notes_title, notes.version),
                    actions = { SheetCloseButton(onClick = onDismiss) },
                )
            }
            item { GitHubMarkdown(markdownState) }
            item {
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth(), shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(Res.string.close))
                }
            }
        }
    }
}
