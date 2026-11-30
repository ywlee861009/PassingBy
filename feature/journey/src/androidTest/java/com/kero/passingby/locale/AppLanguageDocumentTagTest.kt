package com.kero.passingby.locale

import android.os.LocaleList
import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageDocumentTagTest {
    @Test fun fixedAppLanguageOverridesDevicePreferences() {
        val deviceLocales = LocaleList.forLanguageTags("en-US,ja-JP")

        assertEquals("vi", AppLanguage.VIETNAMESE.documentTag(deviceLocales))
    }

    @Test fun systemUsesFirstSupportedLanguageAndCanonicalizesIndonesian() {
        val legacyIndonesian = LocaleList.forLanguageTags("fr-FR,in-ID,ko-KR")
        val canonicalIndonesian = LocaleList.forLanguageTags("fr-FR,id-ID,ko-KR")
        val koreanBeforeIndonesian = LocaleList.forLanguageTags("fr-FR,ko-KR,id-ID")

        assertEquals("id", AppLanguage.SYSTEM.documentTag(legacyIndonesian))
        assertEquals("id", AppLanguage.SYSTEM.documentTag(canonicalIndonesian))
        assertEquals("ko", AppLanguage.SYSTEM.documentTag(koreanBeforeIndonesian))
    }

    @Test fun systemFallsBackToEnglishWithoutSupportedLanguages() {
        val unsupportedLocales = LocaleList.forLanguageTags("fr-FR,pt-BR")

        assertEquals("en", AppLanguage.SYSTEM.documentTag(unsupportedLocales))
        assertEquals("en", AppLanguage.SYSTEM.documentTag(LocaleList.getEmptyLocaleList()))
    }
}
