package dev.grubfx.pbs.android.client.data

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Per-app language switching backed by the platform [LocaleManager] (API 33+).
 *
 * The app declares its supported locales in `res/xml/locales_config.xml`, so the
 * selection is persisted by the system and also shows up in
 * *System settings → Apps → Languages*.
 */
object LanguageSwitcher {

    const val TAG_ENGLISH = "en"
    const val TAG_GERMAN = "de"

    /**
     * Language tags in the order they are offered in the UI. English is the fallback.
     *
     * Only explicitly selectable languages are offered, so the UI language never depends on the
     * device language.
     */
    val supportedTags = listOf(TAG_ENGLISH, TAG_GERMAN)

    private fun localeManager(context: Context): LocaleManager? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        return context.getSystemService(LocaleManager::class.java)
    }

    /**
     * Currently selected tag. Defaults to English when nothing was selected yet.
     */
    fun currentTag(context: Context): String {
        val locales = localeManager(context)?.applicationLocales ?: return TAG_ENGLISH
        if (locales.isEmpty) return TAG_ENGLISH
        val tag = locales[0]?.language ?: return TAG_ENGLISH
        return if (tag in supportedTags) tag else TAG_ENGLISH
    }

    /**
     * Applies [tag] as the per-app language.
     */
    fun apply(context: Context, tag: String) {
        val manager = localeManager(context) ?: return
        manager.applicationLocales = LocaleList.forLanguageTags(
            Locale.forLanguageTag(tag).toLanguageTag(),
        )
    }
}