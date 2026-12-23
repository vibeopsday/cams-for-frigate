package app.cams.client

import app.cams.client.domain.AppLanguage
import app.cams.client.domain.languageFromTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguageTest {
    @Test fun noTagIsPhoneLanguage() {
        assertEquals(AppLanguage.PHONE, languageFromTag(null))
        assertEquals(AppLanguage.PHONE, languageFromTag(""))
    }
    @Test fun romanianWithOrWithoutRegion() {
        assertEquals(AppLanguage.ROMANIAN, languageFromTag("ro"))
        assertEquals(AppLanguage.ROMANIAN, languageFromTag("ro-RO"))
    }
    @Test fun englishWithRegion() = assertEquals(AppLanguage.ENGLISH, languageFromTag("en-GB"))
    @Test fun unknownLanguageIsPhone() = assertEquals(AppLanguage.PHONE, languageFromTag("de"))
    @Test fun phoneHasNoTag() = assertNull(AppLanguage.PHONE.tag)
}
