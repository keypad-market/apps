package io.github.djmcc34.risingtower

/** One finished run. [extra] is the distance, height or whatever else the game counts. */
data class Score(val points: Int, val extra: Int)

/** The best runs, highest first. */
class Scores(val list: List<Score>) {
    fun add(score: Score) = Scores((list + score).sortedByDescending { it.points }.take(KEPT))

    fun save() = list.joinToString(";") { "${it.points},${it.extra}" }

    companion object {
        const val KEPT = 5

        fun load(text: String) = Scores(text.split(";").mapNotNull { entry ->
            val parts = entry.split(",").mapNotNull { it.toIntOrNull() }
            if (parts.size == 2) Score(parts[0], parts[1]) else null
        })
    }
}
