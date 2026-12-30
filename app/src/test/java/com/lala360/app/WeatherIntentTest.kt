package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherIntentTest {
    @Test
    fun recognizesCommonTurkishWeatherQuestions() {
        assertTrue(isWeatherQuestion("Bugün hava nasıl?"))
        assertTrue(isWeatherQuestion("Eskişehir'de yağmur yağacak mı?"))
        assertTrue(isWeatherQuestion("Yarın hava kaç derece olacak?"))
        assertTrue(isWeatherForecastQuestion("Yarın hava nasıl olacak?"))
        assertFalse(isWeatherForecastQuestion("Şu anda hava nasıl?"))
        assertFalse(isWeatherQuestion("Bugün ne yapalım?"))
    }

    @Test
    fun extractsExplicitProvinceNamesWithTurkishSuffixes() {
        assertEquals("Eskişehir", findExplicitWeatherCity("Eskişehir'de hava durumu nasıl?"))
        assertEquals("İstanbul", findExplicitWeatherCity("İstanbul için hava kaç derece?"))
        assertEquals("Şanlıurfa", findExplicitWeatherCity("Şanlıurfa'da yağış var mı?"))
    }

    @Test
    fun doesNotTreatOrdinaryWordsAsProvinceNames() {
        assertEquals(null, findExplicitWeatherCity("Başım ağrıyor, hava nasıl?"))
        assertEquals(null, findExplicitWeatherCity("Bugün hava nasıl?"))
    }
}
