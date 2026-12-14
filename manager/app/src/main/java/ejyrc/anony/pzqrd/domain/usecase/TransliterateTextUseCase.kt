package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.domain.text.TextTransliterator

class TransliterateTextUseCase(private val transliterator: TextTransliterator) {
    operator fun invoke(value: String): String = transliterator.transliterate(value)
}
