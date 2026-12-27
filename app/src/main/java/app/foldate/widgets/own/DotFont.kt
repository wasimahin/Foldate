// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.widgets.own

/**
 * Foldate's own dot-matrix lettering: seven rows of dots, as on a departure board. Each character is as wide as it needs to be.
 * Lower case letters are drawn as capitals, except in "3h 12m".
 */
internal object DotFont {
    const val ROWS = 7

    private val glyphs: Map<Char, List<String>> = """
        0 .###. #...# #...# #...# #...# #...# .###.
        1 .#. ##. .#. .#. .#. .#. ###
        2 .###. #...# ....# ...#. ..#.. .#... #####
        3 .###. #...# ....# ..##. ....# #...# .###.
        4 ...#. ..##. .#.#. #..#. ##### ...#. ...#.
        5 ##### #.... ####. ....# ....# #...# .###.
        6 .###. #.... #.... ####. #...# #...# .###.
        7 ##### ....# ...#. ...#. ..#.. ..#.. ..#..
        8 .###. #...# #...# .###. #...# #...# .###.
        9 .###. #...# #...# .#### ....# ....# .###.
        A .###. #...# #...# ##### #...# #...# #...#
        B ####. #...# #...# ####. #...# #...# ####.
        C .###. #...# #.... #.... #.... #...# .###.
        D ####. #...# #...# #...# #...# #...# ####.
        E ##### #.... #.... ####. #.... #.... #####
        F ##### #.... #.... ####. #.... #.... #....
        G .###. #...# #.... #.### #...# #...# .###.
        H #...# #...# #...# ##### #...# #...# #...#
        I ### .#. .#. .#. .#. .#. ###
        J ..### ...#. ...#. ...#. ...#. #..#. .##..
        K #...# #..#. #.#.. ##... #.#.. #..#. #...#
        L #.... #.... #.... #.... #.... #.... #####
        M #...# ##.## #.#.# #.#.# #...# #...# #...#
        N #...# ##..# #.#.# #..## #...# #...# #...#
        O .###. #...# #...# #...# #...# #...# .###.
        P ####. #...# #...# ####. #.... #.... #....
        Q .###. #...# #...# #...# #.#.# #..#. .##.#
        R ####. #...# #...# ####. #.#.. #..#. #...#
        S .#### #.... #.... .###. ....# ....# ####.
        T ##### ..#.. ..#.. ..#.. ..#.. ..#.. ..#..
        U #...# #...# #...# #...# #...# #...# .###.
        V #...# #...# #...# #...# #...# .#.#. ..#..
        W #...# #...# #...# #.#.# #.#.# ##.## #...#
        X #...# #...# .#.#. ..#.. .#.#. #...# #...#
        Y #...# #...# .#.#. ..#.. ..#.. ..#.. ..#..
        Z ##### ....# ...#. ..#.. .#... #.... #####
        h #... #... #... ###. #..# #..# #..#
        m ..... ..... ..... ####. #.#.# #.#.# #.#.#
        : . # # . # # .
        . . . . . . . #
        , .. .. .. .. .. .# #.
        % ##..# ##..# ...#. ..#.. .#... #..## #..##
        ° ### #.# ### ... ... ... ...
        - .... .... .... #### .... .... ....
        / ....# ....# ...#. ..#.. .#... #.... #....
    """.trimIndent().lines().associate { line ->
        val parts = line.split(' ')
        parts[0][0] to parts.drop(1)
    } + (' ' to List(ROWS) { ".." })

    private fun glyph(c: Char): List<String>? = glyphs[c] ?: glyphs[c.uppercaseChar()]

    /** It has every character of [text]. If not, the phone's font takes over: names can be in any script. */
    fun has(text: String) = text.all { glyph(it) != null }

    /** How many dots wide [text] is. */
    fun columns(text: String): Int = text.sumOf { glyph(it)!![0].length + 1 } - 1

    /** Calls [dot] with the column and row of every dot of [text]. */
    inline fun each(text: String, dot: (Int, Int) -> Unit) {
        var left = 0
        for (c in text) {
            val rows = rowsOf(c)
            for (row in rows.indices) for (col in rows[row].indices) if (rows[row][col] == '#') dot(left + col, row)
            left += rows[0].length + 1
        }
    }

    fun rowsOf(c: Char): List<String> = glyph(c)!!

    /** Every character it can draw, for its test. */
    internal val all: Map<Char, List<String>> get() = glyphs
}
