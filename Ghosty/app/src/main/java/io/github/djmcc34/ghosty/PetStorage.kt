package io.github.djmcc34.ghosty

import android.content.Context
import android.content.SharedPreferences

// Every ghost has its own file: "pet" for the current one, then "hall_0", "hall_1" and so on.
private const val CURRENT_PET = "pet"

private fun Context.petFile(name: String) = getSharedPreferences(name, Context.MODE_PRIVATE)
private fun Context.hallFile(number: Int) = petFile("hall_$number")

/** A pet and the moment it was saved. */
class SavedPet(val pet: Pet, val savedAt: Long)

/** Loads the pet, caught up on the time away. Returns null if no ghost has hatched yet. */
fun Context.loadPet(): Pet? {
    val saved = petFile(CURRENT_PET).readPet() ?: return null
    return saved.pet.updated(from = saved.savedAt, to = System.currentTimeMillis())
}

/** Saves the pet as it is right now. */
fun Context.savePet(pet: Pet) = petFile(CURRENT_PET).edit().putPet(pet).apply()

/** Moves the pet to the hall. Returns false, and keeps the pet, if that could not be saved. */
fun Context.retirePet(pet: Pet): Boolean {
    // commit() waits until it is safely stored, unlike apply().
    if (!hallFile(loadHall().size).edit().putPet(pet).commit()) return false
    return petFile(CURRENT_PET).edit().clear().commit()
}

/** The retired ghosts, oldest first. */
fun Context.loadHall(): List<SavedPet> =
    generateSequence(0) { it + 1 }.map { hallFile(it).readPet() }.takeWhile { it != null }
        .filterNotNull().toList()

private fun SharedPreferences.readPet(): SavedPet? {
    val name = getString("name", null) ?: return null
    val now = System.currentTimeMillis()
    val itemNames = getStringSet("items", null) ?: emptySet()
    val pet = Pet(
        name = name,
        color = GhostColor.valueOf(getString("color", null) ?: GhostColor.WHITE.name),
        gender = Gender.valueOf(getString("gender", null) ?: Gender.GIRL.name),
        bornAt = getLong("bornAt", now),
        hunger = getFloat("hunger", 0f),
        happiness = getFloat("happiness", 0f),
        sadMillis = getLong("sadMillis", 0),
        items = Item.entries.filter { it.name in itemNames }.toSet(),
        wearing = getString("wearing", null)?.let { Item.valueOf(it) },
        wins = getInt("wins", 0),
    )
    return SavedPet(pet, savedAt = getLong("lastUpdate", now))
}

private fun SharedPreferences.Editor.putPet(pet: Pet) = this
    .putString("name", pet.name)
    .putString("color", pet.color.name)
    .putString("gender", pet.gender.name)
    .putLong("bornAt", pet.bornAt)
    .putFloat("hunger", pet.hunger)
    .putFloat("happiness", pet.happiness)
    .putLong("sadMillis", pet.sadMillis)
    .putStringSet("items", pet.items.map { it.name }.toSet())
    .putString("wearing", pet.wearing?.name)
    .putInt("wins", pet.wins)
    .putLong("lastUpdate", System.currentTimeMillis())
