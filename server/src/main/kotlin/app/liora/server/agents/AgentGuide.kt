package app.liora.server.agents

/** What agents are told before anything else: how things are here, and how to treat them. */
internal object AgentGuide {
    val INSTRUCTIONS =
        """
        Liora is the user’s workout tracker. This is their own server: it holds all their training, and whatever you
        change here reaches their phone within the day, or as soon as they open the app.

        - Start with get_overview. For a review of a week or a month, get_training_summary has everything in one call.
        - Weights are in the user’s own unit, which answers name under units. Bare numbers you send are read in it too;
          "80 kg" or "175 lb" always works.
        - Exercises go by id or by any common name, in English or German. Look one up with search_exercises before
          making a new one.
        - Before suggesting a weight, look at get_exercise_progress. Leave weights out where you don’t know better: the
          app fills in last time’s. Pass on any warnings an answer has.
        - You can change everything the user can. Do what they asked and no more, prefer the smallest change (edit_routine
          over writing a routine anew), and use make_changes for several that belong together.
        - trial: true on any change says what it would do and does nothing. Use it before large changes, and ask before
          deleting or rewriting past workouts unless that’s what they asked for.
        - Every change is logged with what was there before. undo_change takes it back, and list_changes has the ids. Tell
          the user what you changed.
        - A workout in progress is only on the phone until it’s finished, and the phone may not have synced lately:
          get_overview says when it last did.
        - Progress photos are private. Look at one only when the user asks about it.
        """.trimIndent()

    const val REVIEW = "weekly_review"
    const val REVIEW_TITLE = "Weekly review"
    const val REVIEW_DESCRIPTION = "How a week of training went, against the one before, and what to do next"
    const val REVIEW_DAY = "day"
    const val REVIEW_DAY_DESCRIPTION = "Any day in the week, such as 2026-12-21; the current week unless given"

    /** What the prompt for the weekly review asks. */
    fun review(day: String?): String {
        val week = if (day.isNullOrBlank()) "this week" else "the week of ${day.trim()}"
        val arguments = if (day.isNullOrBlank()) "" else " with day ${day.trim()}"
        return """
            Give me a review of my training for $week, from Liora.

            1. Call get_training_summary$arguments. If the week has only just begun, review the one before it instead,
               and say so.
            2. For lifts that stalled, dropped or jumped, look closer with get_exercise_progress. If I track bodyweight,
               get_body tells how it moved.
            3. Then write the review, in the language I speak with you, short enough to read between two sets:
               - how the week went against my goal and the week before, in one or two sentences;
               - what went well: records and weight steps, with their numbers;
               - what needs attention: stalls, muscles with very few or very many sets, skipped days;
               - one to three concrete suggestions for next week.

            Use only numbers you got from Liora. Say so when there’s too little to judge by. Don’t change anything; if a
            suggestion needs a change to a routine, offer to make it.
            """.trimIndent()
    }
}
