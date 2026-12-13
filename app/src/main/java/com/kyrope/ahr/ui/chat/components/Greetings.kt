package com.kyrope.ahr.ui.chat.components

import java.util.Calendar

/**
 * The line under the mark on the new-chat screen.
 *
 * It follows the time of day, and the weekday when the day has a mood of its
 * own. A named user gets their name in the line; an unnamed user gets the same
 * line without one.
 */
object Greetings {

    /** The part of the day the line belongs to. */
    enum class Part { MORNING, AFTERNOON, EVENING, NIGHT }

    /** The line for [part], with [name] already substituted. */
    fun forPart(part: Part, name: String?): String {
        val pool = when (part) {
            Part.MORNING -> listOf(
                "Good morning", "Good morning, %s", "Coffee and AHR time?", "Rise and shine, %s",
                "Top of the morning, %s", "Morning, %s",
            )
            Part.AFTERNOON -> listOf(
                "Good afternoon", "Good afternoon, %s", "Afternoon, %s",
            )
            Part.EVENING -> listOf(
                "Evening", "Evening, %s", "Good evening", "Good evening, %s",
                "How was your day?", "How was your day, %s?",
            )
            Part.NIGHT -> listOf(
                "Hello, night owl", "Good evening, night owl", "Burning the midnight oil, %s?",
                "Up late, %s?", "Still awake, %s?",
            )
        }
        // The line is stable for the whole day and rotates the next day.
        return fill(pool[dayIndex() % pool.size], name)
    }

    /**
     * The line for a weekday, when the day has a mood of its own.
     * Returns null on a day that shares the plain time-of-day line.
     */
    fun forWeekday(dayOfWeek: Int, name: String?): String? {
        val pool = when (dayOfWeek) {
            Calendar.MONDAY -> listOf("Happy Monday", "Happy Monday, %s")
            Calendar.TUESDAY -> listOf("Happy Tuesday", "Happy Tuesday, %s")
            Calendar.WEDNESDAY -> listOf("Happy Wednesday", "Happy Wednesday, %s")
            Calendar.THURSDAY -> listOf("Happy Thursday", "Happy Thursday, %s")
            Calendar.FRIDAY -> listOf("Happy Friday", "Happy Friday, %s", "That Friday feeling", "That Friday feeling, %s")
            Calendar.SATURDAY -> listOf("Happy Saturday!", "Happy Saturday, %s")
            Calendar.SUNDAY -> listOf("Happy Sunday", "Happy Sunday, %s", "Sunday session?", "Sunday session, %s?")
            else -> return null
        }
        return fill(pool[dayIndex() % pool.size], name)
    }

    /**
     * The line under the mark: the weekday's own line when there is one, and
     * the time-of-day line otherwise.
     */
    fun line(name: String?, calendar: Calendar = Calendar.getInstance()): String {
        val weekday = forWeekday(calendar.get(Calendar.DAY_OF_WEEK), name)
        // Only some weekdays get their own line, so the screen still feels
        // different from one morning to the next.
        if (weekday != null && calendar.get(Calendar.DAY_OF_WEEK) in dayOfWeekPicks(calendar)) return weekday
        return forPart(partNow(calendar.get(Calendar.HOUR_OF_DAY)), name)
    }

    /** The part of the day the clock is in. */
    fun partNow(hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Part = when (hour) {
        in 5..11 -> Part.MORNING
        in 12..16 -> Part.AFTERNOON
        in 17..21 -> Part.EVENING
        else -> Part.NIGHT
    }

    /** The line without a name. */
    fun generic(part: Part): String = forPart(part, null)

    /** The weekday's line without a name. */
    fun genericWeekday(dayOfWeek: Int): String? = forWeekday(dayOfWeek, null)

    /**
     * Puts the name into the line.
     *
     * A line that already has a slot takes the name there. A line without one
     * gets the name appended, so a named user always sees their name.
     */
    private fun fill(template: String, name: String?): String {
        val who = name?.trim()?.takeIf { it.isNotEmpty() } ?: return template.replace("%s", "").trim()
        if (template.contains("%s")) return template.replace("%s", who)
        val separator = when {
            template.endsWith("?") -> ", "
            template.endsWith(".") -> " "
            else -> ", "
        }
        return template + separator + who
    }

    /** The weekdays that get their own line. */
    private fun dayOfWeekPicks(calendar: Calendar): Set<Int> = when (calendar.get(Calendar.DAY_OF_YEAR) % 3) {
        0 -> setOf(Calendar.MONDAY, Calendar.WEDNESDAY, Calendar.FRIDAY, Calendar.SUNDAY)
        1 -> setOf(Calendar.TUESDAY, Calendar.THURSDAY, Calendar.SATURDAY, Calendar.SUNDAY)
        else -> setOf(Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
    }

    /** The day of the year, so the line rotates daily. */
    private fun dayIndex(): Int = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
}
