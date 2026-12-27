// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.motion

import app.foldate.sound.SoundDesign
import app.foldate.sound.SoundLook
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlwaysViewTest {
    @Test
    fun theTextMovesEveryMinuteAndNeverFar() {
        val spots = (0L until 24L).map { textNudge(it, 1_000f) }
        assertEquals("a new place each minute", 24, spots.map { (x, y) -> x.toInt() to y.toInt() }.toSet().size)
        assertTrue(spots.all { (x, y) -> hypot(x, y) <= 50.1f })
        assertTrue("never visibly to one side", spots.all { (x, _) -> abs(x) <= 12.1f })
        assertTrue("far enough to rest what was lit", spots.zipWithNext { a, b -> hypot(a.first - b.first, a.second - b.second) }.min() > 20f)
        assertTrue("and centred over time", hypot(spots.map { it.first }.average(), spots.map { it.second }.average()) < 1.0)
    }

    @Test
    fun everyMinuteCanBeSaid() {
        assertEquals(listOf("Twelve", "o’clock"), timeInWords(0, 0))
        assertEquals(listOf("Twelve", "oh five"), timeInWords(12, 5))
        assertEquals(listOf("Ten", "ten"), timeInWords(22, 10))
        assertEquals(listOf("One", "nineteen"), timeInWords(13, 19))
        assertEquals(listOf("Eleven", "forty"), timeInWords(23, 40))
        assertEquals(listOf("Nine", "fifty", "nine"), timeInWords(9, 59))
        val said = (0 until 12).flatMap { h -> (0 until 60).map { m -> timeInWords(h, m) } }
        assertEquals("no two times read the same", 720, said.toSet().size)
        assertTrue(said.flatten().none { it.isBlank() })
    }

    @Test
    fun slidersInTheMiddleChangeNothing() {
        assertEquals(1f, sizeScale(0.5f, 1.7f), 1e-6f)
        assertEquals(1f, sceneRate(0.5f), 1e-6f)
        assertEquals(1.7f, sizeScale(1f, 1.7f), 1e-4f)
        assertEquals(1f / 3f, sceneRate(0f), 1e-4f)
    }

    @Test
    fun aDesignKeepsWhatIsTheUsersOwn() {
        val mine = AlwaysLook(
            on = true, pictures = listOf("a.jpg"), every = SlideEvery.HOUR, fill = false, battery = true, alarm = true, message = "Hello",
            brightness = 0.2f, turn = AlwaysTurn.LEFT, chargingOnly = true, hours = HourStyle.TWENTY_FOUR,
            music = true, sound = SoundLook(SoundDesign.ORB),
        )
        for ((name, preset) in AlwaysLook.PRESETS) {
            val next = mine.designedLike(preset)
            assertEquals(name, mine, next.designedLike(mine))
            assertEquals("$name is chosen once picked", next, next.designedLike(preset))
        }
        val designs = AlwaysLook.PRESETS.map { mine.designedLike(it.second) }
        assertEquals("each is its own", designs.size, designs.toSet().size)
        // What everyone has had until now is one of them.
        assertEquals(AlwaysLook(), AlwaysLook.PRESETS.first().second)
    }

    @Test
    fun chanceIsSpreadOutAndAlwaysTheSame() {
        val some = (0L until 4_000L).map { ScenePainter.chance(it, 3) }
        assertTrue(some.all { it in 0f..1f })
        assertEquals(0.5, some.average(), 0.02)
        for (tenth in 0 until 10) assertEquals(400.0, some.count { (it * 10).toInt() == tenth }.toDouble(), 80.0)
        assertEquals(ScenePainter.chance(17, 2), ScenePainter.chance(17, 2), 0f)
        assertTrue(ScenePainter.chance(17, 2) != ScenePainter.chance(17, 3))
    }
}
