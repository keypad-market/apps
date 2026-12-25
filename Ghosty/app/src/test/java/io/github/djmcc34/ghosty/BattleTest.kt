package io.github.djmcc34.ghosty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleTest {
    private val pet = Pet("Boo", GhostColor.MINT, Gender.GIRL, bornAt = 0, hunger = 100f, happiness = 100f)
    private val slime = pet.fight(Enemy.SLIME, health = 10, Stage.BABY)

    @Test
    fun attackMustBeatTheEnemyRoll() {
        assertEquals(2, slime.after(Action.ATTACK, 4, 3).enemyHealth)
        assertEquals(9, slime.after(Action.ATTACK, 3, 3).health) // a tie loses
        assertEquals(2, pet.fight(Enemy.SLIME, 10, Stage.KID).after(Action.ATTACK, 3, 3).enemyHealth)
    }

    @Test
    fun guardHelpsOnlyTheNextAttack() {
        val guarded = slime.after(Action.GUARD, 1, 3)
        assertEquals(10, guarded.health)
        assertEquals(9, slime.after(Action.GUARD, 1, 4).health)
        val attacked = guarded.after(Action.ATTACK, 2, 3)
        assertEquals(2, attacked.enemyHealth)
        assertEquals(8, attacked.after(Action.ATTACK, 2, 3).health) // split slimes hit for 2
    }

    @Test
    fun spookIsRisky() {
        assertEquals(1, slime.after(Action.SPOOK, 5, 6).enemyHealth)
        assertEquals(slime, slime.after(Action.SPOOK, 4, 6))
        assertEquals(9, slime.after(Action.SPOOK, 2, 1).health)
        val imp = pet.copy(sadMillis = Long.MAX_VALUE).fight(Enemy.SLIME, 10, Stage.ADULT)
        assertTrue(imp.after(Action.SPOOK, 4, 6).isWon)
    }

    private fun fight(enemy: Enemy) = pet.fight(enemy, health = 10, Stage.BABY)

    @Test
    fun batDodgesANarrowWin() {
        val dodged = fight(Enemy.BAT).after(Action.ATTACK, 3, 3) // the bat has -1, so a win by 1
        assertEquals(2, dodged.enemyHealth)
        assertEquals(10, dodged.health)
        assertTrue(dodged.trickHappened)
        assertTrue(fight(Enemy.BAT).after(Action.ATTACK, 4, 3).isWon)
    }

    @Test
    fun slimeSplitsAndHitsHarder() {
        val split = slime.after(Action.ATTACK, 6, 1)
        assertTrue(split.isSplit && split.trickHappened)
        val hurt = split.after(Action.ATTACK, 1, 6)
        assertEquals(8, hurt.health)
        assertFalse(hurt.trickHappened)
    }

    @Test
    fun skeletonGetsUpOnceUnlessSpooked() {
        val weak = fight(Enemy.SKELETON).copy(enemyHealth = 2)
        val up = weak.after(Action.ATTACK, 6, 1)
        assertEquals(REVIVED_HEALTH, up.enemyHealth)
        assertTrue(up.after(Action.ATTACK, 6, 1).isWon)
        assertTrue(weak.after(Action.SPOOK, 6, 1).isWon)
    }

    @Test
    fun webLastsUntilTheNextAttack() {
        val webbed = fight(Enemy.SPIDER).after(Action.ATTACK, 1, 6)
        assertTrue(webbed.isWebbed)
        assertTrue(webbed.after(Action.SPOOK, 3, 1).isWebbed)
        val attacked = webbed.after(Action.ATTACK, 5, 2) // 5 - 2 still beats 2
        assertEquals(2, attacked.enemyHealth)
        assertFalse(attacked.isWebbed)
    }

    @Test
    fun othersHealShrugOffOrGetAngry() {
        assertEquals(3, fight(Enemy.MUSHROOM).copy(enemyHealth = 2).after(Action.GUARD, 1, 1).enemyHealth)
        assertEquals(4, fight(Enemy.MUSHROOM).after(Action.GUARD, 1, 1).enemyHealth) // already full
        assertEquals(3, fight(Enemy.WISP).after(Action.SPOOK, 6, 1).enemyHealth)
        assertEquals(6, fight(Enemy.VAMPIRE).copy(enemyHealth = 5).after(Action.ATTACK, 1, 6).enemyHealth)
        val king = fight(Enemy.PUMPKIN_KING)
        assertEquals(6, king.after(Action.ATTACK, 5, 3).enemyHealth) // 5 beats 3 + 1
        assertEquals(4, king.copy(enemyHealth = 4).after(Action.ATTACK, 5, 3).enemyHealth) // ties 3 + 2
    }

    @Test
    fun itemsHelp() {
        assertEquals(11, pet.copy(wearing = Item.SCARF).dungeonHealth())
        assertEquals(2, pet.copy(wearing = Item.CROWN).dungeonRerolls())
        assertEquals(4, pet.copy(wearing = Item.WITCH_HAT).fight(Enemy.BAT, 10, Stage.BABY).spookFrom)
        assertEquals(3, pet.copy(wearing = Item.CAPE).fight(Enemy.BAT, 10, Stage.BABY).guardBonus)
    }

    @Test
    fun roomsAreThreeMobsARestAndABoss() = repeat(50) {
        val rooms = randomRooms()
        assertEquals(5, rooms.size)
        assertEquals(4, rooms.filterNotNull().toSet().size)
        assertEquals(null, rooms[3])
        assertTrue(rooms[4] == Enemy.PUMPKIN_KING || rooms[4] == Enemy.VAMPIRE)
    }

    @Test
    fun healthNeverGoesBelowZero() {
        val dying = pet.fight(Enemy.PUMPKIN_KING, health = 1, Stage.BABY)
        assertTrue(dying.after(Action.SPOOK, 1, 1).isLost)
    }

    @Test
    fun careDecidesDungeonHealthAndRerolls() {
        assertEquals(10, pet.dungeonHealth())
        assertEquals(4, pet.copy(hunger = 0f).dungeonHealth())
        assertEquals(1, pet.dungeonRerolls())
        assertEquals(0, pet.copy(happiness = 20f).dungeonRerolls())
    }

    @Test
    fun lootIsKeptAndWorn() {
        val home = pet.copy(happiness = 50f).cameHome(2, listOf(Item.SCARF, Item.CROWN), beatBoss = true)
        assertEquals(1, home.wins)
        assertEquals(1, home.cameHome(1, emptyList(), beatBoss = false).wins)
        assertEquals(62f, home.happiness, 0f)
        assertEquals(Item.CROWN, home.wearing)
        assertEquals(null, home.wearNext().wearing)
        assertEquals(Item.SCARF, home.wearNext().wearNext().wearing)
        assertEquals(80f, home.copy(hunger = 100f).knockedOut().hunger, 0f)
    }

    @Test
    fun spritesHaveEvenRows() {
        for (sprite in Enemy.entries.map { enemySprite(it) } + listOf(enemySprite(Enemy.SLIME, true)) + (1..6).map { dieSprite(it, 'I') }) {
            assertTrue(sprite.all { it.length == sprite[0].length })
        }
        for (item in Item.entries) for (stage in Stage.entries) {
            assertTrue(ghostSprite(pet.copy(wearing = item), stage).all { it.length == SPRITE_WIDTH })
        }
    }
}
