package org.fossify.calendar.helpers

/** The user-visible part of a description and the optional Business Calendar 2 color. */
data class EventNotes(val text: String, val bc2Color: Int?) {
    fun eventColor(explicitColor: Int): Int = if (explicitColor != 0) explicitColor else bc2Color ?: 0

    fun withColor(color: Int): String = when {
        color == 0 -> text
        text.isEmpty() -> "$BC2_COLOR $color"
        else -> "$text\n\n$BC2_COLOR $color"
    }

    fun editedDescription(editedText: String, newColor: Int?): String {
        val edited = parse(editedText)
        val marker = edited.bc2Color ?: bc2Color ?: return editedText
        return edited.withColor(newColor ?: marker)
    }

    companion object {
        const val BC2_COLOR = "BC2-Color:"

        fun parse(description: String): EventNotes {
            if (!description.contains(BC2_COLOR, ignoreCase = true)) return EventNotes(description, null)

            var color: Int? = null
            val notes = mutableListOf<String>()
            for (line in description.lineSequence()) {
                val value = parseColorLine(line)
                if (value == null) {
                    notes.add(line)
                } else {
                    color = value
                    if (notes.lastOrNull() == "") notes.removeAt(notes.lastIndex)
                }
            }
            return EventNotes(if (color == null) description else notes.joinToString("\n"), color)
        }

        fun parseColorLine(line: String): Int? {
            if (!line.startsWith(BC2_COLOR, ignoreCase = true)) return null
            return line.substring(BC2_COLOR.length).trim().toIntOrNull()
        }
    }
}
