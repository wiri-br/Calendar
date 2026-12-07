package org.fossify.calendar.helpers

internal object IcsText {
    private val escape = Regex("""\\([\\nN,;])""")

    fun decode(value: String): String = escape.replace(value) {
        val character = it.groupValues[1]
        if (character.equals("n", ignoreCase = true)) "\n" else character
    }

    fun encode(text: String): String = text.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;")
        .lineSequence().joinToString("\\n")
}
