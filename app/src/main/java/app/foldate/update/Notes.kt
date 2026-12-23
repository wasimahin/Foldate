// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.update

/** A line of a release's notes, which are written in Markdown for GitHub. */
internal sealed interface NoteLine {
    val text: String

    data class Heading(override val text: String) : NoteLine
    data class Bullet(override val text: String) : NoteLine
    data class Plain(override val text: String) : NoteLine
}

/** Reading release notes. Pure, so it can be tested. */
internal object Notes {
    private val link = Regex("\\[([^\\]]+)]\\([^)]+\\)")

    /** The notes' lines, those wrapped only to fit a file's width joined up again. Bold keeps its `**`. */
    fun lines(markdown: String): List<NoteLine> {
        val out = ArrayList<String>()
        for (line in markdown.lines()) {
            val t = line.trim()
            val last = out.lastOrNull().orEmpty()
            // A gap, a heading or a new item starts afresh; so does whatever follows a gap or a heading.
            val fresh = t.isEmpty() || t.startsWith("#") || t.startsWith("- ") || last.isEmpty() || last.startsWith("#")
            if (fresh) out += t else out[out.lastIndex] = "$last $t"
        }
        return out.filter { it.isNotEmpty() }.map { t ->
            val clean = t.replace(link, "$1").replace("`", "")
            when {
                clean.startsWith("#") -> NoteLine.Heading(clean.trimStart('#').trim())
                clean.startsWith("- ") -> NoteLine.Bullet(clean.removePrefix("- ").trim())
                else -> NoteLine.Plain(clean)
            }
        }
    }

    /** [text] in pieces, each bold or not. */
    fun pieces(text: String): List<Pair<String, Boolean>> =
        text.split("**").mapIndexed { i, s -> s to (i % 2 == 1) }.filter { it.first.isNotEmpty() }

    /**
     * What a release is about in a sentence or two, for a notification: its opening words, or else the first few
     * things on its list. Empty if there's neither.
     */
    fun headline(markdown: String, max: Int = 180): String {
        val all = lines(markdown)
        val opening = all.takeWhile { it is NoteLine.Plain }.joinToString(" ") { it.text }
        val text = opening.ifEmpty {
            // "**Nine animations** for the cover screen" starts with its name in bold.
            all.filterIsInstance<NoteLine.Bullet>()
                .mapNotNull { b -> pieces(b.text).firstOrNull { it.second }?.first?.trimEnd('.', ':', ',') }
                .take(3).joinToString(", ")
        }.replace("**", "")
        return if (text.length <= max) text else text.take(max).substringBeforeLast(' ').trimEnd('.', ',', ' ') + "…"
    }
}
