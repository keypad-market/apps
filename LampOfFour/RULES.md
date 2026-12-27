# Lamp of Four: the rules

Under the old town lies the Lampworks. Its Great Lamp has gone out, and the dark is coming up the stairs. Four people take a small lamp down to light the
great one again.

All dice are six-sided. The tables are in app/src/main/assets: classes.txt, foes.txt, events.txt, items.txt and rooms.txt.

## The party
Choose 4 of the 8 classes. Two stand in front, two behind. When nobody in front is standing, the back becomes the front.
The order can be changed at any time between fights.

## The lamp
It starts with 15 oil (18 with the Wick) and holds 18. Every new room burns 1. At 0 it is dark: every blow of a foe does 1 more, and every new room costs the first hero 1 health.

## Exploring
A room has at most one door on each side. Behind a new door, two dice decide the shape and one die the number of further doors. A shape that doesn't fit the
paper is replaced by the next smaller one. There is always a way on until the Great Lamp is found, which is one of the 14th to the 18th room. Before it
everybody rests once and heals 5. The same foes don't come twice while there are others of their kind of strength.
What is in a room: a fight, a chest, an event, a quiet place, or nothing. Events never repeat in a run.

## Fights
1. Every foe shows what it is going to do, and to whom.
2. One die is rolled for each hero who stands. All dice lie open.
3. The heroes act from first to last. Each takes one of the dice that are left and does one thing with it.
4. The foes that are left do what they showed.

From round 7 on, every round hits 1 harder than the one before, so that no fight drags on.

What everybody can do with a die:
- Strike: half the die, rounded down (0, 1, 1, 2, 2, 3). From the back 1 less.
- Guard: block half the die, rounded up (1, 1, 2, 2, 3, 3), this round.
- Use an item. The lowest die is spent on it.

Armor takes 1 or more off every blow, unless the blow says that it goes through armor.

A hero without health falls, and gets up with 1 health when the fight is won. When all four have fallen, the run is over.

Fleeing: at the start of a round, one die. 4 or more: away. Otherwise the foes strike first. Both cost 1 oil, and the foes stay where they are, as hurt as they were.

## The eight
Each has one thing of their own, and it asks for a different die. That is the heart of the game: a good party can use every roll. The numbers are in classes.txt.
- Smith: Break, with a 5 or 6: a heavy blow through armor, and the armor stays broken.
- Doorkeeper: guards better. Hold: a block for everybody.
- Wick: Flare, for 1 oil: burns all foes. Brings 3 oil.
- Mender: Bind, for 1 of the herbs: heals, also between fights. With a 6 it raises a fallen hero.
- Slinger: strikes from the back as well as from the front. Trick, with an odd die: a small hit, and the foe's blows are weaker.
- Locksmith: Slip, with a 1 or 2: a stab through armor. Good with chests and traps.
- Ringer: Toll: rolls the dice that are left again, and all foes strike weaker.
- Surveyor: Point, with 2 or more: a small hit, and every later blow against that foe does more this round. Sees what is behind doors.

## Things
Items are used up. Gear stays with one hero, one piece each. The bag holds 6 items. When a seventh is found, one has to go, or the oil can be poured in.

## The Great Lamp
One of three keepers sits before it. Below half its health it acts twice a round. When it is beaten the lamp burns, and the run is won.

## Between runs
Nobody dies for good. Everybody who went down gets the embers that were found: 1 for a fight, more for the keeper. Embers buy levels, up to 5 (8, 12, 16 and 20 embers), and each level
is a choice: 2 more health, or their own thing gets stronger, each at most twice. After a win a deeper Lampworks opens: its foes have more health and strike harder.

## Luck and saving
Every run has a number, the seed. The same number and the same choices give the same run. Every choice is saved with the run, so that quitting never gives a new roll.
