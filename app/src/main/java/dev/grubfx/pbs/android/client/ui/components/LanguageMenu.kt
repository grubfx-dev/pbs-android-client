package dev.grubfx.pbs.android.client.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import dev.grubfx.pbs.android.client.R
import dev.grubfx.pbs.android.client.data.LanguageSwitcher

@Composable
fun LanguageMenu() {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val currentTag = remember { LanguageSwitcher.currentTag(context) }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                painter = painterResource(R.drawable.ic_language),
                contentDescription = stringResource(R.string.action_select_language),
                tint = MaterialTheme.colorScheme.primary,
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
}
