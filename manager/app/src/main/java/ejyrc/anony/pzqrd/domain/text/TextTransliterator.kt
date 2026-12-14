package ejyrc.anony.pzqrd.domain.text

fun interface TextTransliterator {
    fun transliterate(value: String): String
}
