package io.github.djmcc34.longdawn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtTest {
    /** A row of the wrong length or an unknown letter would only show up, or crash, once that thing is on the map. */
    private fun check(name: String, parts: List<Part>, size: Int) {
        for (part in parts) {
            assertEquals("$name has uneven rows", 1, part.rows.map { it.length }.distinct().size)
            assertTrue("$name is too big", part.x + part.rows[0].length <= size && part.y + part.rows.size <= size)
            assertTrue("$name has unknown letters", palette(0).keys.containsAll(part.rows.joinToString("").toList()))
        }
    }

    @Test fun everythingHasAPicture() {
        for (kind in Kind.entries) {
            check("$kind", UNITS.getValue(kind), TILE)
            check("badge $kind", listOf(Part(0, 0, BADGES.getValue(kind))), 11)
        }
        for (build in Build.entries) if (build.kind == null) check("$build", BUILDINGS.getValue(build), TILE)
        for ((name, parts) in mapOf("city" to CITY, "walls" to WALLED_CITY, "chest" to CHEST, "guard" to GUARD, "war" to WAR, "clash" to CLASH, "trees" to TREES, "hills" to HILLS))
            check(name, parts, TILE)
    }
}
