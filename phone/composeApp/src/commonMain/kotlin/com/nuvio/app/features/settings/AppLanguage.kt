package com.nuvio.app.features.settings

import com.nuvio.app.features.player.DeviceLanguagePreferences
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.lang_arabic
import nuvio.composeapp.generated.resources.lang_bengali
import nuvio.composeapp.generated.resources.lang_bulgarian
import nuvio.composeapp.generated.resources.lang_croatian
import nuvio.composeapp.generated.resources.lang_czech
import nuvio.composeapp.generated.resources.lang_dutch
import nuvio.composeapp.generated.resources.lang_english
import nuvio.composeapp.generated.resources.lang_french
import nuvio.composeapp.generated.resources.lang_german
import nuvio.composeapp.generated.resources.lang_greek
import nuvio.composeapp.generated.resources.lang_hebrew
import nuvio.composeapp.generated.resources.lang_hungarian
import nuvio.composeapp.generated.resources.lang_indonesian
import nuvio.composeapp.generated.resources.lang_italian
import nuvio.composeapp.generated.resources.lang_polish
import nuvio.composeapp.generated.resources.lang_portuguese_brazil
import nuvio.composeapp.generated.resources.lang_portuguese_portugal
import nuvio.composeapp.generated.resources.lang_romanian
import nuvio.composeapp.generated.resources.lang_russian
import nuvio.composeapp.generated.resources.lang_slovak
import nuvio.composeapp.generated.resources.lang_slovenian
import nuvio.composeapp.generated.resources.lang_spanish
import nuvio.composeapp.generated.resources.lang_turkish
import nuvio.composeapp.generated.resources.lang_tamil
import nuvio.composeapp.generated.resources.lang_ukrainian
import nuvio.composeapp.generated.resources.lang_urdu
import nuvio.composeapp.generated.resources.lang_norwegian
import nuvio.composeapp.generated.resources.lang_japanese
import nuvio.composeapp.generated.resources.lang_vietnamese
import nuvio.composeapp.generated.resources.lang_chinese
import nuvio.composeapp.generated.resources.lang_chinese_traditional
import nuvio.composeapp.generated.resources.settings_appearance_app_language_device
import org.jetbrains.compose.resources.StringResource

enum class AppLanguage(
    val code: String,
) {
    DEVICE("device"),
    ARABIC("ar"),
    BENGALI("bn"),
    BULGARIAN("bg"),
    CROATIAN("hr"),
    CZECH("cs"),
    DUTCH("nl"),
    ENGLISH("en"),
    FRENCH("fr"),
    GERMAN("de"),
    GREEK("el"),
    HEBREW("he"),
    HUNGARIAN("hu"),
    INDONESIAN("id"),
    ITALIAN("it"),
    POLISH("pl"),
    PORTUGUESE_BRAZIL("pt-BR"),
    PORTUGUESE("pt"),
    ROMANIAN("ro"),
    RUSSIAN("ru"),
    SLOVAK("sk"),
    SLOVENIAN("sl"),
    SPANISH("es"),
    TAMIL("ta"),
    TURKISH("tr"),
    UKRAINIAN("uk"),
    URDU("ur"),
    NORWEGIAN("nb"),
    JAPANESE("ja"),
    VIETNAMESE("vi"),
    CHINESE("zh"),
    CHINESE_TRADITIONAL("zh-Hant"),
    ;

    // Not a constructor value: a text loads its entry for every language, too much work for a list the app reads as it starts.
    val labelRes: StringResource
        get() = when (this) {
            DEVICE -> Res.string.settings_appearance_app_language_device
            ARABIC -> Res.string.lang_arabic
            BENGALI -> Res.string.lang_bengali
            BULGARIAN -> Res.string.lang_bulgarian
            CROATIAN -> Res.string.lang_croatian
            CZECH -> Res.string.lang_czech
            DUTCH -> Res.string.lang_dutch
            ENGLISH -> Res.string.lang_english
            FRENCH -> Res.string.lang_french
            GERMAN -> Res.string.lang_german
            GREEK -> Res.string.lang_greek
            HEBREW -> Res.string.lang_hebrew
            HUNGARIAN -> Res.string.lang_hungarian
            INDONESIAN -> Res.string.lang_indonesian
            ITALIAN -> Res.string.lang_italian
            POLISH -> Res.string.lang_polish
            PORTUGUESE_BRAZIL -> Res.string.lang_portuguese_brazil
            PORTUGUESE -> Res.string.lang_portuguese_portugal
            ROMANIAN -> Res.string.lang_romanian
            RUSSIAN -> Res.string.lang_russian
            SLOVAK -> Res.string.lang_slovak
            SLOVENIAN -> Res.string.lang_slovenian
            SPANISH -> Res.string.lang_spanish
            TAMIL -> Res.string.lang_tamil
            TURKISH -> Res.string.lang_turkish
            UKRAINIAN -> Res.string.lang_ukrainian
            URDU -> Res.string.lang_urdu
            NORWEGIAN -> Res.string.lang_norwegian
            JAPANESE -> Res.string.lang_japanese
            VIETNAMESE -> Res.string.lang_vietnamese
            CHINESE -> Res.string.lang_chinese
            CHINESE_TRADITIONAL -> Res.string.lang_chinese_traditional
        }

    fun isRightToLeft(): Boolean {
        val languageCode = if (this == DEVICE) DeviceLanguagePreferences.preferredLanguageCodes().firstOrNull() else code
        return languageCode?.substringBefore('-') in setOf(ARABIC.code, HEBREW.code, URDU.code)
    }

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: DEVICE
    }
}
