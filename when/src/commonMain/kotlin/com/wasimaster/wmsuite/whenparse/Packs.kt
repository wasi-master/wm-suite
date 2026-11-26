package com.wasimaster.wmsuite.whenparse

import com.wasimaster.wmsuite.platform.nfd
import kotlinx.datetime.DayOfWeek

/**
 * Lower case with accents taken off, so "mañana" and "manana" read the same: every mark NFD
 * splits off is dropped, as the regex \p{M} did, by its Unicode category.
 */
internal fun fold(s: String): String = nfd(s.lowercase()).filterNot { it.isMark() }

private fun Char.isMark(): Boolean = when (category) {
    CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK -> true
    else -> false
}

private val MONDAY = DayOfWeek.MONDAY
private val TUESDAY = DayOfWeek.TUESDAY
private val WEDNESDAY = DayOfWeek.WEDNESDAY
private val THURSDAY = DayOfWeek.THURSDAY
private val FRIDAY = DayOfWeek.FRIDAY
private val SATURDAY = DayOfWeek.SATURDAY
private val SUNDAY = DayOfWeek.SUNDAY

enum class Unit { MINUTE, HOUR, DAY, WEEK, MONTH, YEAR }

/**
 * The words of one language. Rules are shared; only these differ. Every entry is folded
 * (lower case, no accents); phrases are space-separated words.
 */
class Pack(
    val code: String,
    weekdays: Map<String, DayOfWeek>,
    months: Map<String, Int>,
    val today: Set<String>,
    val tomorrow: Set<String>,
    val dayAfter: Set<String>,
    val yesterday: Set<String>,
    val tonight: Set<String>,
    /** "next Monday", "Monday next" (the second set follows the day). */
    val next: Set<String>,
    val nextAfter: Set<String>,
    val thisWord: Set<String>,
    val every: Set<String>,
    val other: Set<String>,
    val daily: Map<String, Unit>,
    val weekdaysWord: Set<String>,
    val weekend: Set<String>,
    val week: Set<String>,
    val at: Set<String>,
    val on: Set<String>,
    val from: Set<String>,
    val to: Set<String>,
    val between: Set<String>,
    val and: Set<String>,
    val forWord: Set<String>,
    val inWord: Set<String>,
    val before: Set<String>,
    val until: Set<String>,
    val remind: Set<String>,
    val units: Map<String, Unit>,
    val am: Set<String>,
    val pm: Set<String>,
    val noon: Set<String>,
    val midnight: Set<String>,
    val parts: Map<String, Int>,
    val allDay: Set<String>,
    val half: Set<String>,
    val an: Set<String>,
    val numbers: Map<String, Int>,
    /** Words that only glue a time or date on and leave the title when they are left over at its ends. */
    val glue: Set<String>,
    val ofWord: Set<String>,
    val hourWord: Set<String>,
    val monthFirst: Boolean,
) {
    val weekdays = weekdays.mapKeys { fold(it.key) }
    val months = months.mapKeys { fold(it.key) }
}

private fun s(vararg w: String) = w.map(::fold).toSet()

private val enDays = mapOf(
    "monday" to MONDAY, "mon" to MONDAY, "tuesday" to TUESDAY, "tue" to TUESDAY, "tues" to TUESDAY, "wednesday" to WEDNESDAY, "wed" to WEDNESDAY,
    "thursday" to THURSDAY, "thu" to THURSDAY, "thur" to THURSDAY, "thurs" to THURSDAY, "friday" to FRIDAY, "fri" to FRIDAY,
    "saturday" to SATURDAY, "sat" to SATURDAY, "sunday" to SUNDAY, "sun" to SUNDAY,
) + mapOf("mondays" to MONDAY, "tuesdays" to TUESDAY, "wednesdays" to WEDNESDAY, "thursdays" to THURSDAY, "fridays" to FRIDAY, "saturdays" to SATURDAY, "sundays" to SUNDAY)

private val enMonths = mapOf(
    "january" to 1, "jan" to 1, "february" to 2, "feb" to 2, "march" to 3, "mar" to 3, "april" to 4, "apr" to 4, "may" to 5, "june" to 6, "jun" to 6,
    "july" to 7, "jul" to 7, "august" to 8, "aug" to 8, "september" to 9, "sep" to 9, "sept" to 9, "october" to 10, "oct" to 10,
    "november" to 11, "nov" to 11, "december" to 12, "dec" to 12,
)

private val enUnits = mapOf(
    "minute" to Unit.MINUTE, "minutes" to Unit.MINUTE, "min" to Unit.MINUTE, "mins" to Unit.MINUTE, "m" to Unit.MINUTE,
    "hour" to Unit.HOUR, "hours" to Unit.HOUR, "hr" to Unit.HOUR, "hrs" to Unit.HOUR, "h" to Unit.HOUR,
    "day" to Unit.DAY, "days" to Unit.DAY, "d" to Unit.DAY, "week" to Unit.WEEK, "weeks" to Unit.WEEK, "wk" to Unit.WEEK, "wks" to Unit.WEEK, "w" to Unit.WEEK,
    "month" to Unit.MONTH, "months" to Unit.MONTH, "year" to Unit.YEAR, "years" to Unit.YEAR, "yr" to Unit.YEAR, "yrs" to Unit.YEAR,
)

val EN = Pack(
    "en", enDays, enMonths,
    today = s("today"), tomorrow = s("tomorrow", "tmrw", "tmr", "tom"), dayAfter = s("day after tomorrow"), yesterday = s("yesterday"), tonight = s("tonight"),
    next = s("next", "coming"), nextAfter = emptySet(), thisWord = s("this"),
    every = s("every", "each"), other = s("other"),
    daily = mapOf("daily" to Unit.DAY, "weekly" to Unit.WEEK, "monthly" to Unit.MONTH, "yearly" to Unit.YEAR, "annually" to Unit.YEAR, "fortnightly" to Unit.WEEK),
    weekdaysWord = s("weekday", "weekdays", "workday", "workdays"), weekend = s("weekend", "weekends"), week = s("week"),
    at = s("at", "@"), on = s("on"), from = s("from"), to = s("to", "till", "til", "until", "-", "–"), between = s("between"), and = s("and", "&", ","),
    forWord = s("for"), inWord = s("in"), before = s("before", "early", "prior"), until = s("until", "till", "through"),
    remind = s("remind", "reminder", "alert", "alarm", "notify"),
    units = enUnits, am = s("am", "a.m.", "a"), pm = s("pm", "p.m.", "p"), noon = s("noon", "midday"), midnight = s("midnight"),
    parts = mapOf("morning" to 9, "afternoon" to 14, "evening" to 19, "night" to 21, "lunchtime" to 12, "breakfast" to 8, "dinnertime" to 19).mapKeys { fold(it.key) },
    allDay = s("all day", "all-day", "allday"), half = s("half"), an = s("an", "a", "one"),
    numbers = mapOf("one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty five" to 45),
    glue = s("on", "at", "in", "from", "for", "the", "by", "@", "-", ",", "starting", "this", "me", "and"),
    ofWord = s("of"), hourWord = s("o'clock", "oclock"), monthFirst = true,
)

val DE = Pack(
    "de",
    mapOf("montag" to MONDAY, "mo" to MONDAY, "dienstag" to TUESDAY, "di" to TUESDAY, "mittwoch" to WEDNESDAY, "mi" to WEDNESDAY, "donnerstag" to THURSDAY, "do" to THURSDAY,
        "freitag" to FRIDAY, "fr" to FRIDAY, "samstag" to SATURDAY, "sa" to SATURDAY, "sonnabend" to SATURDAY, "sonntag" to SUNDAY, "so" to SUNDAY,
        "montags" to MONDAY, "dienstags" to TUESDAY, "mittwochs" to WEDNESDAY, "donnerstags" to THURSDAY, "freitags" to FRIDAY, "samstags" to SATURDAY, "sonntags" to SUNDAY),
    mapOf("januar" to 1, "jan" to 1, "jänner" to 1, "februar" to 2, "feb" to 2, "märz" to 3, "mär" to 3, "april" to 4, "apr" to 4, "mai" to 5, "juni" to 6, "jun" to 6, "juli" to 7, "jul" to 7,
        "august" to 8, "aug" to 8, "september" to 9, "sep" to 9, "oktober" to 10, "okt" to 10, "november" to 11, "nov" to 11, "dezember" to 12, "dez" to 12),
    today = s("heute"), tomorrow = s("morgen"), dayAfter = s("übermorgen"), yesterday = s("gestern"), tonight = s("heute abend", "heuteabend"),
    next = s("nächsten", "nächste", "nächster", "kommenden", "kommende"), nextAfter = emptySet(), thisWord = s("diesen", "diese", "dieser"),
    every = s("jeden", "jede", "jedes", "alle"), other = s("zweiten"),
    daily = mapOf("täglich" to Unit.DAY, "wöchentlich" to Unit.WEEK, "monatlich" to Unit.MONTH, "jährlich" to Unit.YEAR).mapKeys { fold(it.key) },
    weekdaysWord = s("werktag", "werktags", "wochentag", "wochentags"), weekend = s("wochenende"), week = s("woche"),
    at = s("um", "@", "bei", "im"), on = s("am"), from = s("von", "vom", "ab"), to = s("bis", "-", "–"), between = s("zwischen"), and = s("und", ","),
    forWord = s("für"), inWord = s("in"), before = s("vorher", "davor", "vor"), until = s("bis"),
    remind = s("erinnere", "erinnerung", "erinnern", "alarm", "wecker"),
    units = mapOf("minute" to Unit.MINUTE, "minuten" to Unit.MINUTE, "min" to Unit.MINUTE, "stunde" to Unit.HOUR, "stunden" to Unit.HOUR, "std" to Unit.HOUR, "h" to Unit.HOUR,
        "tag" to Unit.DAY, "tage" to Unit.DAY, "tagen" to Unit.DAY, "woche" to Unit.WEEK, "wochen" to Unit.WEEK, "monat" to Unit.MONTH, "monate" to Unit.MONTH, "monaten" to Unit.MONTH,
        "jahr" to Unit.YEAR, "jahre" to Unit.YEAR, "jahren" to Unit.YEAR).mapKeys { fold(it.key) },
    am = emptySet(), pm = emptySet(), noon = s("mittag", "mittags"), midnight = s("mitternacht"),
    parts = mapOf("früh" to 8, "morgens" to 9, "vormittag" to 10, "vormittags" to 10, "nachmittag" to 14, "nachmittags" to 14, "abend" to 19, "abends" to 19, "nacht" to 21, "nachts" to 21).mapKeys { fold(it.key) },
    allDay = s("ganztägig", "ganztags", "den ganzen tag"), half = s("halbe", "halb"), an = s("eine", "einen", "ein"),
    numbers = mapOf("eins" to 1, "zwei" to 2, "drei" to 3, "vier" to 4, "fünf" to 5, "sechs" to 6, "sieben" to 7, "acht" to 8, "neun" to 9, "zehn" to 10, "zwölf" to 12).mapKeys { fold(it.key) },
    glue = s("am", "um", "im", "in", "von", "vom", "für", "den", "der", "die", "das", "bei", "ab", "-", ","),
    ofWord = emptySet(), hourWord = s("uhr"), monthFirst = false,
)

val ES = Pack(
    "es",
    mapOf("lunes" to MONDAY, "lun" to MONDAY, "martes" to TUESDAY, "mar" to TUESDAY, "miércoles" to WEDNESDAY, "mié" to WEDNESDAY, "jueves" to THURSDAY, "jue" to THURSDAY,
        "viernes" to FRIDAY, "vie" to FRIDAY, "sábado" to SATURDAY, "sáb" to SATURDAY, "sábados" to SATURDAY, "domingo" to SUNDAY, "dom" to SUNDAY, "domingos" to SUNDAY),
    mapOf("enero" to 1, "ene" to 1, "febrero" to 2, "feb" to 2, "marzo" to 3, "abril" to 4, "abr" to 4, "mayo" to 5, "junio" to 6, "jun" to 6, "julio" to 7, "jul" to 7,
        "agosto" to 8, "ago" to 8, "septiembre" to 9, "setiembre" to 9, "sep" to 9, "octubre" to 10, "oct" to 10, "noviembre" to 11, "nov" to 11, "diciembre" to 12, "dic" to 12),
    today = s("hoy"), tomorrow = s("mañana"), dayAfter = s("pasado mañana"), yesterday = s("ayer"), tonight = s("esta noche"),
    next = s("próximo", "próxima", "siguiente"), nextAfter = s("próximo", "próxima", "que viene"), thisWord = s("este", "esta"),
    every = s("cada", "todos los", "todas las"), other = s("por medio"),
    daily = mapOf("diario" to Unit.DAY, "diariamente" to Unit.DAY, "semanal" to Unit.WEEK, "semanalmente" to Unit.WEEK, "mensual" to Unit.MONTH, "anual" to Unit.YEAR).mapKeys { fold(it.key) },
    weekdaysWord = s("día laborable", "días laborables", "entre semana"), weekend = s("fin de semana"), week = s("semana"),
    at = s("a", "a las", "a la", "en", "@"), on = s("el"), from = s("de", "del", "desde"), to = s("a", "al", "hasta", "-", "–"), between = s("entre"), and = s("y", ","),
    forWord = s("durante", "por"), inWord = s("en", "dentro de"), before = s("antes"), until = s("hasta"),
    remind = s("recuérdame", "recordatorio", "recordar", "alarma", "aviso"),
    units = mapOf("minuto" to Unit.MINUTE, "minutos" to Unit.MINUTE, "min" to Unit.MINUTE, "hora" to Unit.HOUR, "horas" to Unit.HOUR, "h" to Unit.HOUR,
        "día" to Unit.DAY, "días" to Unit.DAY, "semana" to Unit.WEEK, "semanas" to Unit.WEEK, "mes" to Unit.MONTH, "meses" to Unit.MONTH, "año" to Unit.YEAR, "años" to Unit.YEAR).mapKeys { fold(it.key) },
    am = s("am"), pm = s("pm"), noon = s("mediodía"), midnight = s("medianoche"),
    parts = mapOf("mañana" to 9, "tarde" to 16, "noche" to 21).mapKeys { fold(it.key) },
    allDay = s("todo el día"), half = s("media"), an = s("una", "un"),
    numbers = mapOf("una" to 1, "uno" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5, "seis" to 6, "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "once" to 11, "doce" to 12).mapKeys { fold(it.key) },
    glue = s("el", "la", "las", "los", "a", "al", "en", "de", "del", "desde", "durante", "por", "-", ","),
    ofWord = s("de"), hourWord = emptySet(), monthFirst = false,
)

val FR = Pack(
    "fr",
    mapOf("lundi" to MONDAY, "lun" to MONDAY, "mardi" to TUESDAY, "mar" to TUESDAY, "mercredi" to WEDNESDAY, "mer" to WEDNESDAY, "jeudi" to THURSDAY, "jeu" to THURSDAY,
        "vendredi" to FRIDAY, "ven" to FRIDAY, "samedi" to SATURDAY, "sam" to SATURDAY, "dimanche" to SUNDAY, "dim" to SUNDAY,
        "lundis" to MONDAY, "mardis" to TUESDAY, "mercredis" to WEDNESDAY, "jeudis" to THURSDAY, "vendredis" to FRIDAY, "samedis" to SATURDAY, "dimanches" to SUNDAY),
    mapOf("janvier" to 1, "janv" to 1, "février" to 2, "févr" to 2, "mars" to 3, "avril" to 4, "avr" to 4, "mai" to 5, "juin" to 6, "juillet" to 7, "juil" to 7,
        "août" to 8, "septembre" to 9, "sept" to 9, "octobre" to 10, "oct" to 10, "novembre" to 11, "nov" to 11, "décembre" to 12, "déc" to 12),
    today = s("aujourd'hui", "aujourdhui"), tomorrow = s("demain"), dayAfter = s("après-demain", "apres demain"), yesterday = s("hier"), tonight = s("ce soir"),
    next = s("prochain", "prochaine"), nextAfter = s("prochain", "prochaine"), thisWord = s("ce", "cette"),
    every = s("chaque", "tous les", "toutes les"), other = s("deux"),
    daily = mapOf("quotidien" to Unit.DAY, "quotidiennement" to Unit.DAY, "hebdomadaire" to Unit.WEEK, "mensuel" to Unit.MONTH, "annuel" to Unit.YEAR).mapKeys { fold(it.key) },
    weekdaysWord = s("jour ouvré", "jours ouvrés", "en semaine"), weekend = s("week-end", "weekend"), week = s("semaine"),
    at = s("à", "a", "@", "chez"), on = s("le"), from = s("de", "du"), to = s("à", "a", "au", "jusqu'à", "-", "–"), between = s("entre"), and = s("et", ","),
    forWord = s("pendant", "pour"), inWord = s("dans"), before = s("avant"), until = s("jusqu'au", "jusqu'à"),
    remind = s("rappelle", "rappel", "rappeler", "alarme", "alerte"),
    units = mapOf("minute" to Unit.MINUTE, "minutes" to Unit.MINUTE, "min" to Unit.MINUTE, "heure" to Unit.HOUR, "heures" to Unit.HOUR, "h" to Unit.HOUR,
        "jour" to Unit.DAY, "jours" to Unit.DAY, "semaine" to Unit.WEEK, "semaines" to Unit.WEEK, "mois" to Unit.MONTH, "an" to Unit.YEAR, "ans" to Unit.YEAR, "année" to Unit.YEAR).mapKeys { fold(it.key) },
    am = emptySet(), pm = emptySet(), noon = s("midi"), midnight = s("minuit"),
    parts = mapOf("matin" to 9, "après-midi" to 14, "apres-midi" to 14, "soir" to 19, "nuit" to 21).mapKeys { fold(it.key) },
    allDay = s("toute la journée", "journée entière"), half = s("demi", "demie"), an = s("une", "un"),
    numbers = mapOf("un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12).mapKeys { fold(it.key) },
    glue = s("le", "la", "les", "à", "a", "de", "du", "au", "pendant", "pour", "dans", "-", ","),
    ofWord = emptySet(), hourWord = s("heures", "heure"), monthFirst = false,
)

val PACKS: Map<String, Pack> = listOf(EN, DE, ES, FR).associateBy { it.code }
