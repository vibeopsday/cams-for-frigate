package app.cams.client.ui

import app.cams.client.data.LanguageStore
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.cams.client.R
import app.cams.client.domain.AppLanguage

/** How a language is named in the list: each in its own language, so it can be found whatever is shown now. */
@Composable
internal fun languageName(language: AppLanguage): String = when (language) {
    AppLanguage.PHONE -> stringResource(R.string.language_phone)
    AppLanguage.ENGLISH -> stringResource(R.string.language_english)
    AppLanguage.ROMANIAN -> stringResource(R.string.language_romanian)
}

@Composable
internal fun LanguageDialog(current: AppLanguage, onPick: (AppLanguage) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.language)) },
        text = {
            Column {
                AppLanguage.entries.forEach { language ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(language == current, role = Role.RadioButton, onClick = { onPick(language) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = language == current, onClick = null)
                        Text(languageName(language), Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The globe button: shows the language in use and opens the choice. */
@Composable
internal fun LanguageButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val current = remember { LanguageStore.current(context) }
    TextButton(onClick = { open = true }, modifier = modifier) {
        Icon(Icons.Language, contentDescription = null, modifier = Modifier.size(20.dp))
        Text(languageName(current), Modifier.padding(start = 8.dp))
    }
    if (open) LanguageDialog(current, onPick = { picked ->
        open = false
        if (picked != current) context.findActivity()?.let { LanguageStore.set(it, picked) }
    }, onDismiss = { open = false })
}
