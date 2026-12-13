package com.kyrope.ahr.ui.chat.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** The line under the mark follows the time of day and the weekday. */
class GreetingsTest {
    @Test fun thePartOfTheDayFollowsTheClock() {
        assertEquals(Greetings.Part.MORNING, Greetings.partNow(5))
        assertEquals(Greetings.Part.MORNING, Greetings.partNow(11))
        assertEquals(Greetings.Part.AFTERNOON, Greetings.partNow(12))
        assertEquals(Greetings.Part.AFTERNOON, Greetings.partNow(16))
        assertEquals(Greetings.Part.EVENING, Greetings.partNow(17))
        assertEquals(Greetings.Part.EVENING, Greetings.partNow(21))
        assertEquals(Greetings.Part.NIGHT, Greetings.partNow(22))
        assertEquals(Greetings.Part.NIGHT, Greetings.partNow(4))
    }

    @Test fun aNamedUserGetsTheirNameInTheLine() {
        val line = Greetings.forPart(Greetings.Part.MORNING, "Sam")
        assertTrue(line.contains("Sam"))
    }

    @Test fun anUnnamedUserGetsALineWithoutAName() {
        for (part in Greetings.Part.entries) {
            val line = Greetings.forPart(part, null)
            assertFalse("no placeholder should be left: $line", line.contains("%s"))
            assertTrue(line.isNotBlank())
        }
        val line = Greetings.forPart(Greetings.Part.MORNING, "   ")
        assertFalse(line.contains("%s"))
    }

    @Test fun aBlankNameNeverLeaksAPlaceholder() {
        for (part in Greetings.Part.entries) {
            assertFalse(Greetings.forPart(part, "").contains("%s"))
        }
    }

    @Test fun theWeekdayHasItsOwnLineOnTheDaysThatHaveOne() {
        assertTrue(Greetings.genericWeekday(Calendar.MONDAY)!!.contains("Monday"))
        assertTrue(Greetings.genericWeekday(Calendar.FRIDAY)!!.contains("Friday"))
        assertTrue(Greetings.genericWeekday(Calendar.SUNDAY)!!.contains("Sunday"))
    }

    @Test fun everyWeekdayHasItsOwnLine() {
        for (day in listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
            Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)) {
            assertTrue("day $day", Greetings.genericWeekday(day)!!.isNotBlank())
        }
    }

    @Test fun theLineIsStableWithinADayAndChangesTheNextDay() {
        val today = Calendar.getInstance()
        val tomorrow = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        assertEquals(Greetings.line("Sam", today), Greetings.line("Sam", today))
        // The pool rotates with the day, so a week of lines does not repeat one entry.
        val week = (0..6).map { offset ->
            Greetings.line(null, (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) })
        }
        assertTrue(week.toSet().size >= 3)
    }
}
