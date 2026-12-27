package io.github.djmcc34.ghosty

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import android.widget.TextView

private enum class Phase { FIGHT, ROLLING, LAST_CHANCE, CHOICE, OVER }

/** How the last run ended, for the ghost to talk about at home. */
class Homecoming(val situation: Situation, val rooms: Int)

var homecoming: Homecoming? = null

/** One run through the dungeon. It is saved after every turn; the ghost itself only when the run ends. */
class DungeonActivity : Activity() {

    private lateinit var dungeonView: DungeonView
    private lateinit var status: TextView
    private lateinit var message: TextView
    private lateinit var hint: TextView

    private lateinit var pet: Pet
    private var rooms = randomRooms() // null is the room without an enemy
    private val run by lazy { getSharedPreferences("run", MODE_PRIVATE) }
    private var room = 0
    private var maxHealth = 0
    private var health = 0
    private var rerolls = 0
    private val loot = mutableListOf<Item>()

    private var phase = Phase.FIGHT
    private lateinit var battle: Battle
    private lateinit var beforeTurn: Battle // what a reroll goes back to
    private var lastAction = Action.ATTACK
    private var warnedAboutRunning = false

    private val canReroll get() = rerolls > 0 && battle.health < beforeTurn.health

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dungeon)
        dungeonView = findViewById(R.id.dungeon)
        status = findViewById(R.id.status)
        message = findViewById(R.id.message)
        hint = findViewById(R.id.hint)

        pet = loadPet()!! // MainActivity only opens the dungeon for a hatched ghost
        hideSystemBars()
        if (!restoreRun()) {
            maxHealth = pet.dungeonHealth()
            health = maxHealth
            rerolls = pet.dungeonRerolls()
            enterRoom()
        }
    }

    // === Saving the run ===

    private fun Battle.encode() = "$health,$enemyHealth,$hasGuarded,$isWebbed,$hasRevived,$trickHappened"

    private fun decode(text: String): Battle {
        val p = text.split(",")
        return pet.fight(rooms[room]!!, p[0].toInt(), pet.stage(System.currentTimeMillis())).copy(
            enemyHealth = p[1].toInt(), hasGuarded = p[2].toBoolean(), isWebbed = p[3].toBoolean(),
            hasRevived = p[4].toBoolean(), trickHappened = p[5].toBoolean(),
        )
    }

    private fun saveRun() {
        val edit = run.edit()
            .putLong("pet", pet.bornAt)
            .putString("rooms", rooms.joinToString(",") { it?.name ?: "" })
            .putInt("room", room).putInt("health", health).putInt("maxHealth", maxHealth).putInt("rerolls", rerolls)
            .putString("loot", loot.joinToString(",") { it.name })
            .putString("phase", phase.name).putString("action", lastAction.name)
            .putString("message", message.text.toString())
        if (::battle.isInitialized && rooms[room] != null) {
            edit.putString("battle", battle.encode()).putString("before", beforeTurn.encode())
        }
        edit.apply()
    }

    /** False if there is no run of this ghost to go back to. */
    private fun restoreRun(): Boolean {
        if (!run.contains("pet") || run.getLong("pet", 0) != pet.bornAt) return false
        rooms = run.getString("rooms", "")!!.split(",").map { if (it.isEmpty()) null else Enemy.valueOf(it) }
        room = run.getInt("room", 0)
        health = run.getInt("health", 1)
        maxHealth = run.getInt("maxHealth", 1)
        rerolls = run.getInt("rerolls", 0)
        loot += run.getString("loot", "")!!.split(",").filter { it.isNotEmpty() }.map(Item::valueOf)
        phase = Phase.valueOf(run.getString("phase", null)!!)
        lastAction = Action.valueOf(run.getString("action", null)!!)
        message.text = run.getString("message", "")
        val fighting = phase == Phase.FIGHT || phase == Phase.LAST_CHANCE
        if (fighting) {
            battle = decode(run.getString("battle", null)!!)
            beforeTurn = decode(run.getString("before", null)!!)
            dungeonView.isSplit = battle.isSplit
        }
        dungeonView.show(pet, if (fighting) rooms[room] else null)
        showStatus()
        return true
    }

    override fun onStart() {
        super.onStart()
        dungeonView.startAnimating()
    }

    override fun onStop() {
        dungeonView.stopAnimating()
        super.onStop()
    }

    // Back still arrives here on new Android versions: see enableOnBackInvokedCallback in the manifest.
    @SuppressLint("GestureBackNavigation")
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.repeatCount == 0) goBack()
            return true
        }
        val key = when (keyCode) {
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_5 -> keyCode - KeyEvent.KEYCODE_0
            KeyEvent.KEYCODE_DPAD_CENTER -> 5
            else -> return super.onKeyDown(keyCode, event)
        }
        if (event.repeatCount > 0) return true

        warnedAboutRunning = false
        when (phase) {
            Phase.FIGHT -> when (key) {
                1 -> takeTurn(Action.ATTACK, battle)
                2 -> takeTurn(Action.GUARD, battle)
                3 -> takeTurn(Action.SPOOK, battle)
                4 -> if (canReroll) reroll()
            }
            Phase.LAST_CHANCE -> when (key) {
                4 -> reroll()
                5 -> knockOut()
            }
            Phase.CHOICE -> when (key) {
                1 -> {
                    room++
                    enterRoom()
                }
                2 -> leave()
            }
            Phase.OVER -> if (key == 5) finish()
            Phase.ROLLING -> Unit // wait for the dice
        }
        return true
    }

    /** Running from a fight counts as a knockout, so it takes two presses. */
    private fun goBack() {
        when (phase) {
            Phase.FIGHT, Phase.LAST_CHANCE -> if (warnedAboutRunning) {
                knockOut()
            } else {
                warnedAboutRunning = true
                message.setText(R.string.run_warning)
            }
            Phase.CHOICE -> leave()
            Phase.OVER -> finish()
            Phase.ROLLING -> Unit // wait for the dice
        }
    }

    // === Rooms ===

    private fun enterRoom() {
        val enemy = rooms[room]
        dungeonView.show(pet, enemy)
        if (enemy == null) {
            enterQuietRoom()
            return
        }
        battle = pet.fight(enemy, health, pet.stage(System.currentTimeMillis()))
        beforeTurn = battle
        phase = Phase.FIGHT
        message.text = getString(R.string.enemy_appears, enemy.label, enemy.tip)
        showStatus()
    }

    private fun enterQuietRoom() {
        if (isNew(Item.WITCH_HAT) && listOf(true, false).random()) {
            loot += Item.WITCH_HAT
            message.text = getString(R.string.found_item, Item.WITCH_HAT.label, Item.WITCH_HAT.effect)
        } else {
            heal(REST_HEALING)
            message.setText(R.string.rest)
        }
        phase = Phase.CHOICE
        showStatus()
    }

    private fun winFight() {
        val lines = mutableListOf(getString(R.string.enemy_defeated, battle.enemy.label))
        val isAngel = pet.stage(System.currentTimeMillis()) == Stage.ADULT &&
            pet.personality() == Personality.ANGEL
        if (isAngel) heal(ANGEL_HEALING)

        val isBoss = room == rooms.lastIndex
        val drop = when (battle.enemy) {
            Enemy.PUMPKIN_KING -> Item.CROWN
            Enemy.VAMPIRE -> Item.CAPE
            else -> Item.SCARF
        }
        if (isNew(drop) && (isBoss || listOf(true, false).random())) {
            loot += drop
            lines += getString(R.string.found_item, drop.label, drop.effect)
        }
        dungeonView.show(pet, null)
        val text = lines.joinToString("\n")
        if (isBoss) {
            goHome(text, beatBoss = true)
        } else {
            message.text = text
            phase = Phase.CHOICE
            showStatus()
        }
    }

    private fun isNew(item: Item) = item !in pet.items && item !in loot

    private fun heal(amount: Int) {
        health = (health + amount).coerceAtMost(maxHealth)
    }

    // === Fighting ===

    private fun takeTurn(action: Action, from: Battle) {
        phase = Phase.ROLLING
        beforeTurn = from
        lastAction = action
        dungeonView.isSplit = from.isSplit // a reroll can undo a split
        val ghostRoll = (1..6).random()
        val enemyRoll = (1..6).random()
        hint.text = ""
        dungeonView.roll(
            if (action == Action.GUARD) null else ghostRoll,
            if (action == Action.SPOOK) null else enemyRoll,
        ) {
            if (!isFinishing) finishTurn(from.after(action, ghostRoll, enemyRoll))
        }
    }

    private fun reroll() {
        rerolls--
        takeTurn(lastAction, beforeTurn)
    }

    private fun finishTurn(after: Battle) {
        battle = after
        health = after.health
        dungeonView.isSplit = after.isSplit
        val hurt = beforeTurn.health - after.health
        val hit = beforeTurn.enemyHealth - after.enemyHealth
        if (hurt > 0) dungeonView.flashGhost()
        if (hit > 0) dungeonView.flashEnemy()
        val result = when {
            hit > 0 -> getString(R.string.you_hit, hit)
            hurt > 0 -> getString(R.string.enemy_hits, after.enemy.label, hurt)
            lastAction == Action.GUARD -> getString(R.string.blocked, after.guardBonus)
            after.trickHappened -> getString(R.string.no_damage)
            else -> getString(R.string.nothing_happens)
        }
        message.text = if (after.trickHappened) "$result\n${after.enemy.trickMessage}" else result
        when {
            after.isWon -> winFight()
            after.isLost && canReroll -> phase = Phase.LAST_CHANCE
            after.isLost -> knockOut()
            else -> phase = Phase.FIGHT
        }
        showStatus()
    }

    // === Going home ===

    private fun leave() = goHome(getString(R.string.dungeon_left), beatBoss = false)

    private fun goHome(text: String, beatBoss: Boolean) {
        val roomsCleared = room + 1 // you can only leave after clearing the room
        // Load again, because time has passed since the run started.
        pet = loadPet()!!.cameHome(roomsCleared, loot, beatBoss)
        savePet(pet)
        homecoming = Homecoming(if (beatBoss) Situation.BOSS else Situation.HOME, roomsCleared)
        dungeonView.show(pet, null)
        endRun(text)
    }

    private fun knockOut() {
        savePet(loadPet()!!.knockedOut())
        homecoming = Homecoming(Situation.KNOCKOUT, room)
        endRun(getString(R.string.knocked_out, pet.name))
    }

    private fun endRun(text: String) {
        message.text = text
        phase = Phase.OVER
        showStatus()
    }

    private fun showStatus() {
        val enemy = if (phase == Phase.FIGHT || phase == Phase.LAST_CHANCE) {
            getString(R.string.enemy_health, battle.enemy.label, battle.enemyHealth, battle.enemy.health)
        } else {
            ""
        }
        status.text = getString(R.string.dungeon_status, room + 1, rooms.size, health, maxHealth, enemy)
        hint.text = when (phase) {
            Phase.FIGHT -> getString(R.string.fight_hint) +
                if (canReroll) "\n" + getString(R.string.reroll_hint) else ""
            Phase.LAST_CHANCE -> getString(R.string.last_chance_hint)
            Phase.CHOICE -> getString(R.string.choice_hint)
            Phase.OVER -> getString(R.string.over_hint)
            Phase.ROLLING -> ""
        }
        // A roll in progress keeps the save from just before it.
        when (phase) {
            Phase.OVER -> run.edit().clear().apply()
            Phase.ROLLING -> Unit
            else -> saveRun()
        }
    }
}
