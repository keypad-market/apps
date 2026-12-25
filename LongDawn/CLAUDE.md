# Long Dawn

Read `GAME.md` first: the rules, the phone, the art, and how to test without losing the real game.

## File map: Game.kt

- **Setup**: constants, such as sizes, truce, rations and when tribes get boats
- **Types**: `Level`, `Terrain`, `Kind`, `Tech`, `Build`, `Event`, `News`, `Piece`, `Step`, `City`
- **State**: the `Game` class, what it holds, and what the player can see
- **Peace and war**: anger, asking for peace, `politics`, the tribe that wants to rule, who can fight whom
- **Moving**: `route`, boats' passengers, `send`, `walk`, `arrive` and finds
- **Fighting**: `defender`, `attack`
- **Cities**: founding, food and work per tile and turn
- **Feeding the army**: free units, `rations`, dismissing, `desert`
- **Building and learning**: `choices`, research, turns left
- **Turn**: `endTurn`, winning, cities that `decide`, `grow`
- **Tribes**: what they build, settling, raids by sea, `moveTribe`
- **Saving**: `save`
- **New worlds**: `new`, making the land, islands and homes
- **Loading**: `load`, and converting older versions
- **Map helpers**: distance, neighbors, `stepsTo`

## File map: MainView.kt

- **Setup**: constants, the view's state, saving
- **Keys**: `onKeyDown`, moving the box, next city, guard
- **Orders**: what OK and the right soft key do, sending units, opening cities and learning
- **Dialogs**: menu, peace, dismissing, levels, confirm, `tell` for help, goals and winning
- **Screen**: `onDraw`, header and soft keys, names
- **Map**: scrolling, `drawMap`, `shown` for units on the move
- **World**: `drawOverview`, the whole world
- **News and info line**: `drawNews`, `tell`, `describe`
- **Tiles, cities and units**: coasts, counts, health, `drawCityIcon`, `drawPiece`, `drawBadge`
- **City and learning**: `drawCity`, `drawLearning`, the list both use, `drawText`

## File map: Art.kt

- **Colors**: map colors, owners, the letters used in sprites
- **Units**: sprite parts, and `UNITS`, which puts them together
- **Badges**: small signs for units in a city
- **Places and signs**: city, walls, chest, guard shield, war ground, fights, trees, hills
- **Buildings**: pictures for the build list
- **Bitmaps**: the `Art` class, which draws sprites and land into cached bitmaps
