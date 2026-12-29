package com.lala360.app

import java.util.Locale

internal data class WeatherContext(
    val city: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationUnavailable: Boolean = false,
    val forecastUnsupported: Boolean = false
)

private val turkishLocale = Locale("tr", "TR")

private val turkishProvinceNames = listOf(
    "Kahramanmaraş", "Afyonkarahisar", "Diyarbakır", "Kırklareli", "Kırıkkale",
    "Şanlıurfa", "Eskişehir", "Gümüşhane", "Çanakkale", "Kırşehir",
    "Adıyaman", "Afyonkarahisar", "Ağrı", "Amasya", "Ankara", "Antalya",
    "Artvin", "Aydın", "Balıkesir", "Bilecik", "Bingöl", "Bitlis", "Bolu",
    "Burdur", "Bursa", "Çankırı", "Çorum", "Denizli", "Edirne", "Elazığ",
    "Erzincan", "Erzurum", "Gaziantep", "Giresun", "Hakkari", "Hatay",
    "Isparta", "Mersin", "İstanbul", "İzmir", "Kars", "Kastamonu",
    "Kayseri", "Kocaeli", "Konya", "Kütahya", "Malatya", "Manisa",
    "Mardin", "Muğla", "Muş", "Nevşehir", "Niğde", "Ordu", "Rize",
    "Sakarya", "Samsun", "Siirt", "Sinop", "Sivas", "Tekirdağ", "Tokat",
    "Trabzon", "Tunceli", "Uşak", "Van", "Yozgat", "Zonguldak", "Aksaray",
    "Bayburt", "Karaman", "Batman", "Şırnak", "Bartın", "Ardahan", "Iğdır",
    "Yalova", "Karabük", "Kilis", "Osmaniye", "Düzce"
).distinct().sortedByDescending { it.length }

internal fun isWeatherQuestion(message: String): Boolean {
    val query = message.lowercase(turkishLocale)
    return listOf(
        "hava durumu", "hava nasıl", "bugün hava", "yarın hava",
        "kaç derece", "sıcaklık", "yağış", "yağmur", "kar yağ",
        "rüzgar", "rüzgâr", "hava soğuk", "hava sıcak", "yağacak mı"
    ).any(query::contains)
}

internal fun isWeatherForecastQuestion(message: String): Boolean {
    val query = message.lowercase(turkishLocale)
    return listOf(
        "yarın", "yarin", "yağacak mı", "yağış beklen", "yağmur beklen",
        "saatlik tahmin", "haftalık tahmin", "hafta sonu", "önümüzdeki gün"
    ).any(query::contains)
}

internal fun findExplicitWeatherCity(message: String): String? {
    val query = message.lowercase(turkishLocale)
    return turkishProvinceNames.firstOrNull { city ->
        val normalizedCity = city.lowercase(turkishLocale)
        val suffix = "(?:['’]?(?:da|de|ta|te|dan|den|tan|ten|ya|ye|na|ne))?"
        Regex("(?<![\\p{L}])${Regex.escape(normalizedCity)}$suffix(?![\\p{L}])")
            .containsMatchIn(query)
    }
}
