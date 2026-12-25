package io.github.djmcc34.ghosty

import kotlin.math.roundToInt

const val ATTACK_DAMAGE = 2
const val GUARD_BONUS = 2 // added to the attack right after guarding
const val WEB_PENALTY = 2 // taken from the attack after a spider's bite
const val SPOOK_DAMAGE = 3
const val IMP_SPOOK_DAMAGE = 4
const val REST_HEALING = 3
const val ANGEL_HEALING = 1 // after each fight
const val REVIVED_HEALTH = 2

/** Every enemy has one trick. The rules for it are in Battle.after(). */
enum class Enemy(
    val label: String, val health: Int, val power: Int, val damage: Int,
    val tip: String, // shown when it appears
    val trickMessage: String, // shown when the trick happens
) {
    BAT("Bat", 2, -1, 1, "Dodges if you only win by 1", "It dodges!"),
    SLIME("Slime", 4, 0, 1, "Splits and hits harder at half HP", "It splits in two!"),
    SKELETON("Skeleton", 4, 0, 1, "Gets up once, unless spooked", "It gets back up!"),
    SPIDER("Spider", 4, 0, 1, "Its bite webs you: next attack -2", "You are webbed: attack -2"),
    MUSHROOM("Mushroom", 4, 0, 1, "Heals 1 when you guard", "It heals while you guard!"),
    WISP("Wisp", 4, 0, 1, "Not scared: spook only does 1", "It is hardly scared."),
    PUMPKIN_KING("Pumpkin King", 8, 1, 2, "Boss! Gets stronger at half HP", "Now it is angry: +1!"),
    VAMPIRE("Vampire", 7, 1, 2, "Boss! Heals 1 when it hurts you", "It drinks and heals 1!"),
}

private val BOSSES = listOf(Enemy.PUMPKIN_KING, Enemy.VAMPIRE)

/** Three different mobs, a quiet room (null), then a boss. */
fun randomRooms(): List<Enemy?> =
    (Enemy.entries - BOSSES).shuffled().take(3) + null + BOSSES.random()

enum class Action { ATTACK, GUARD, SPOOK }

/** From 4 with no food up to 10 with a full belly. */
fun Pet.dungeonHealth() =
    4 + (hunger / 100 * 6).roundToInt() + if (wearing == Item.SCARF) 1 else 0

fun Pet.dungeonRerolls() =
    (if (mood == Mood.HAPPY) 1 else 0) + if (wearing == Item.CROWN) 1 else 0

fun Pet.fight(enemy: Enemy, health: Int, stage: Stage): Battle {
    val isImp = stage == Stage.ADULT && personality() == Personality.IMP
    return Battle(
        enemy = enemy,
        health = health,
        power = stage.ordinal, // baby 0, kid 1, adult 2
        spookFrom = (if (isImp) 4 else 5) - if (wearing == Item.WITCH_HAT) 1 else 0,
        spookDamage = if (isImp) IMP_SPOOK_DAMAGE else SPOOK_DAMAGE,
        guardBonus = GUARD_BONUS + if (wearing == Item.CAPE) 1 else 0,
    )
}

/** One fight. after() returns the fight as it is one turn later, so a reroll can go back. */
data class Battle(
    val enemy: Enemy,
    val health: Int,
    val power: Int,
    val spookFrom: Int,
    val spookDamage: Int,
    val guardBonus: Int,
    val enemyHealth: Int = enemy.health,
    val hasGuarded: Boolean = false,
    val isWebbed: Boolean = false,
    val hasRevived: Boolean = false,
    val trickHappened: Boolean = false, // in the turn that led here
) {
    val isWon get() = enemyHealth == 0
    val isLost get() = health == 0

    private val isEnemyHalfway get() = enemyHealth <= enemy.health / 2
    val isSplit get() = enemy == Enemy.SLIME && isEnemyHalfway

    fun after(action: Action, ghostRoll: Int, enemyRoll: Int): Battle {
        val enemyPower = enemy.power + if (enemy == Enemy.PUMPKIN_KING && isEnemyHalfway) 1 else 0
        val enemyDamage = enemy.damage + if (isSplit) 1 else 0
        var hit = 0
        var hurt = 0
        var trick = false

        when (action) {
            Action.ATTACK -> {
                val bonus = (if (hasGuarded) guardBonus else 0) - if (isWebbed) WEB_PENALTY else 0
                val lead = ghostRoll + power + bonus - (enemyRoll + enemyPower)
                when {
                    lead <= 0 -> hurt = enemyDamage
                    lead == 1 && enemy == Enemy.BAT -> trick = true
                    else -> hit = ATTACK_DAMAGE
                }
            }
            Action.GUARD -> if (enemyRoll >= 4) hurt = 1
            Action.SPOOK -> when {
                ghostRoll >= spookFrom -> hit = if (enemy == Enemy.WISP) 1 else spookDamage
                ghostRoll <= 2 -> hurt = enemyDamage
            }
        }

        var newEnemyHealth = (enemyHealth - hit).coerceAtLeast(0)
        var revived = hasRevived
        when (enemy) {
            Enemy.BAT -> Unit // handled in the attack above
            Enemy.WISP -> trick = action == Action.SPOOK && hit > 0
            Enemy.SPIDER -> trick = hurt > 0
            Enemy.SLIME, Enemy.PUMPKIN_KING ->
                trick = !isEnemyHalfway && newEnemyHealth in 1..enemy.health / 2
            Enemy.SKELETON -> if (newEnemyHealth == 0 && !hasRevived && action != Action.SPOOK) {
                newEnemyHealth = REVIVED_HEALTH
                revived = true
                trick = true
            }
            Enemy.MUSHROOM, Enemy.VAMPIRE -> {
                val heals = if (enemy == Enemy.MUSHROOM) action == Action.GUARD else hurt > 0
                if (heals && newEnemyHealth < enemy.health) {
                    newEnemyHealth++
                    trick = true
                }
            }
        }

        return copy(
            health = (health - hurt).coerceAtLeast(0),
            enemyHealth = newEnemyHealth,
            hasGuarded = action == Action.GUARD,
            // A web stays on until the next attack.
            isWebbed = (enemy == Enemy.SPIDER && hurt > 0) || (isWebbed && action != Action.ATTACK),
            hasRevived = revived,
            trickHappened = trick,
        )
    }
}
