package com.example.habithack

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

// Firebase requires default values so it can recreate objects from the database.
data class Habit(
    var id: String = "",
    var name: String = "",
    var frequency: String = "daily", // daily or weekly
    var goal: Int = 1,
    var completions: Map<String, Int> = emptyMap()
)

data class Hobby(
    var id: String = "",
    var name: String = "",
    var goalMinutes: Int = 600,
    var totalMinutes: Int = 0,
    var milestone: String = ""
)

data class FocusSession(
    var id: String = "",
    var activityType: String = "general", // general, habit, hobby
    var activityId: String = "",
    var activityName: String = "",
    var minutes: Int = 25,
    var completedAt: Long = 0L
)

data class Book(
    val key: String,
    val title: String,
    val authors: String,
    val year: String,
    val coverId: Int
)

fun periodKey(habit: Habit, date: LocalDate = LocalDate.now()): String {
    val periodDate = if (habit.frequency == "weekly") {
        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    } else date
    return periodDate.toString()
}

fun currentCompletions(habit: Habit): Int {
    return habit.completions[periodKey(habit)] ?: 0
}

fun habitStreak(habit: Habit): Int {
    var day = LocalDate.now()
    val weekly = habit.frequency == "weekly"
    val step = if (weekly) 7L else 1L

    // Count an unfinished current period without breaking an existing streak.
    if ((habit.completions[periodKey(habit, day)] ?: 0) < habit.goal) {
        day = day.minusDays(step)
    }

    var streak = 0
    while (streak < 10000 && (habit.completions[periodKey(habit, day)] ?: 0) >= habit.goal) {
        streak++
        day = day.minusDays(step)
    }
    return streak
}
