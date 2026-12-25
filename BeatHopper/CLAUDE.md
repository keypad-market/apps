# Beat Hopper

A rhythm jumping game for keypad phones, 240 x 320. The art is paper cut-outs: every piece casts a small shadow, the
ground is the darkest color of its section, and everything the cube can stand on has a cream edge.

## File map: GameView.kt

- **Setup**: constants, colors for light paper, the view's state
- **Playing**: songs, start, respawn, best results, `doFrame` and `advance`, which follow the music
- **Keys**: jumping, pausing, choosing a level
- **Menu**: menu, levels, sound delay
- **Screen**: `measure`, `onDraw`, `mirrored` for flipped gravity
- **Level**: columns, spikes, ceilings, gates, rings, the practice flag
- **Cube**: the cube, its wings and its burst
- **Bar and panel**: progress at the top, the panel before a run, `write`

`Paper.kt` has the colors of the sections and draws the sky and hills.

`Song.kt` makes the music from the level: `compose`, and `Band` with the three grooves and the instruments. Each level
picks its `Groove` in `Level.kt`. Notes the player jumps on are on exact half beats; only the small ones between swing.
