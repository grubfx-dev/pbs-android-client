package dev.grubfx.pbs.android.client.ui.components

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.LanguageSwitcher

@Composable
fun LanguageMenu() {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val currentTag = remember { LanguageSwitcher.currentTag(context) }

    TextButton(onClick = { expanded = true }) {
        Text(
            text = when (currentTag) {
                LanguageSwitcher.TAG_GERMAN -> "DE"
                else -> "EN"
            },
            fontWeight = FontWeight.Bold,
        )
    }

    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        LanguageSwitcher.supportedTags.forEach { tag ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = when (tag) {
                            LanguageSwitcher.TAG_GERMAN -> stringResource(R.string.language_german)
                            else -> stringResource(R.string.language_english)
                        },
                        fontWeight = if (tag == currentTag) FontWeight.Bold else FontWeight.Normal,
                    )
                },
                onClick = {
                    LanguageSwitcher.apply(context, tag)
                    expanded = false
                },
            )
        }
    }
}
