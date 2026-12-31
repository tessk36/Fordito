package hu.orajegyzet.ai

/** A Gemma próbakérdése és a halandzsa felismerése (1.3) – tiszta logika, Android nélkül. */
object GemmaCheck {

    const val PROMPT = "Foglald össze egy mondatban: A projekt határideje péntek, a felelős Kovács Anna."

    /** A magyar szöveg betűi latin betűk; ha sok más írásrendszer keveredik bele, a modell rosszul számol. */
    fun looksGibberish(text: String): Boolean {
        val letters = text.codePoints().filter { Character.isLetter(it) }.toArray()
        if (letters.isEmpty()) return true
        val latin = letters.count { Character.UnicodeScript.of(it) == Character.UnicodeScript.LATIN }
        return latin < letters.size * 0.9
    }

    /** A próbakérdésre adott válasz értelmes-e: magyar, és a feltett mondatról szól. */
    fun answerOk(answer: String): Boolean {
        val a = answer.lowercase()
        return !looksGibberish(answer) && listOf("péntek", "kovács", "anna").any { it in a }
    }
}
