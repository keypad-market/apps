package io.github.djmcc34.longdawn

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.random.Random

// === SECTION: Colors ===

/** Art pixels along a tile. The phone shows them one to one. */
const val TILE = 24

/** Looks of a tile, so grass and water don't repeat. */
private const val VARIANTS = 4

private fun rgb(hex: Int) = 0xFF000000.toInt() or hex

val BACKGROUND = rgb(0x1B1420)
val UNKNOWN = rgb(0x241D33)
val GRASS = rgb(0x77B84C)
val FOREST = rgb(0x5C9E45)
val HILL = rgb(0xB98E58)
val WATER = rgb(0x3E86D6)
val HIGHLIGHT = rgb(0xFFD541)
val PAPER = rgb(0xFFF7E3)
val EMPTY = rgb(0x5A5166)
private val HILL_GRASS = rgb(0x8DB352)

/** Roofs, and the clothes of tribes. */
val OWNERS = intArrayOf(rgb(0xB3341E), rgb(0x8E5BD6), rgb(0xE07B1A), rgb(0x4A4A55), rgb(0x1FA6A0), rgb(0x7A4A21), rgb(0xD6448F))

/** Clothes of your own units: white while they need an order, gray when they don't. */
private val READY = rgb(0xFFFFFF)
private val DONE = rgb(0xA0A0AC)

/** Beaches, drawn on the water side from the outside in, so corners come out right: color and depth. */
val COAST = listOf(rgb(0xCFEBFF) to 5, rgb(0xB5925A) to 4, rgb(0xEBD08E) to 3)

/** What the letters in the sprites below mean. t, h and D are the owner's color, lighter and darker. */
fun palette(owner: Int) = mapOf(
    '.' to 0, 'k' to BACKGROUND, 't' to owner, 'h' to shade(owner, 1.3f), 'D' to shade(owner, 0.72f),
    's' to rgb(0xF2BE94), 'c' to rgb(0xF1E3C6), 'p' to PAPER,
    'w' to rgb(0xE6ECF5), 'W' to rgb(0x9EA3B3), 'y' to HIGHLIGHT, 'Y' to rgb(0xB8791B),
    'n' to rgb(0xC47A35), 'N' to rgb(0x7A4A21), 'o' to rgb(0xB5763C), 'e' to rgb(0x8A5628), 'm' to rgb(0x3A2418),
    'r' to rgb(0xE5342A), 'u' to WATER, 'U' to rgb(0x7DB9F2), 'g' to rgb(0x163523), 'a' to rgb(0x4FA04B), 'b' to rgb(0x2F7B3F),
    'H' to rgb(0xE3C48A), 'I' to HILL, 'J' to rgb(0x87613D), 'K' to rgb(0x4A3423),
)

private fun shade(color: Int, by: Float) =
    rgb(listOf(16, 8, 0).fold(0) { sum, bits -> sum or ((((color shr bits) and 255) * by).toInt().coerceAtMost(255) shl bits) })

// === SECTION: Units ===

/** Part of a picture, with its top left corner. Every letter is a pixel. */
class Part(val x: Int, val y: Int, val rows: List<String>)

private val MAN = """
...kkkk...
..kthhtk..
.kthhtttk.
.ktttttDk.
.kskssksk.
..kssssk..
.kkttttkk.
kthttttDDk
ktkttttkDk
kskttttksk
.kkNNNNkk.
..ktttDk..
..kDkkDk..
..kNkkNk..
..kkkkkk..""".rows()

private val ROUND_SHIELD = """
.kkkkk.
kDDDDDk
kDtttDk
kDtytDk
kDtytDk
kDtttDk
kDDDDDk
.kkkkk.""".rows()

private val TALL_SHIELD = """
kkkkkkkk
kwwwwwwk
kwttttwk
kwtyytwk
kwtyytwk
kwttttwk
kwttttwk
kwttttwk
.kwttwk.
..kwwk..
...kk...""".rows()

private val AXE = """
.k.kk.
knkwwk
knwwwk
knwwWk
knwwWk
knkwWk
knkkk.
knk...
knk...
knk...
knk...
knk...
knk...
knk...
kkk...""".rows()

private val SPEAR = """
..k..
.kwk.
kwwWk
kwwWk
.kWk.
.knk.
.knk.
.knk.
.knk.
.knk.
.knk.
.knk.
.knk.
.knk.
.knk.
.knk.
.knk.
.knk.
.knk.
..k..""".rows()

private val BOW = """
.kkk...
kyyyk..
kwkyyk.
kwkkyk.
kwk.kyk
kwk.kyk
kwk.kyk
kwk.kyk
kwk.kyk
kwk.kyk
kwk.kyk
kwkkyk.
kwkyyk.
kyyyk..
.kkk...""".rows()

private val SWORD = """
..kk..
.kwWk.
.kwWk.
.kwWk.
.kwWk.
.kwWk.
.kwWk.
.kwWk.
.kwWk.
.kwWk.
.kwWk.
kkkkkk
kyyyyk
kkNNkk
.kNNk.
.kkkk.""".rows()

private val CREST = """
.kk.
kyyk
kyyk
kyYk
kyYk""".rows()

private val STAFF = List(15) { "knk" } + "kkk"

private val PACK = """
.kkkk
knnnk
knYnk
knnnk
knnnk
kNNNk
.kkkk""".rows()

private val HORSE = """
...............kkk....
..............kmokk...
.............kmmooook.
.............kmmokoook
............kmmooooook
..kkkkkkkkkkkmmoookkk.
.kmoooooooooommook....
kmkoooooooooooooek....
kmkooooooooooooeek....
kmkeooooooooooeek.....
.k.kookkkkkkeookk.....
...kook....kookek.....
...kokek...kokkek.....
...kNkNk...kNkkNk.....
...kkkkk...kkkkkk.....""".rows()

private val LEG = """
kDDk
kDDk
kNNk
.kk.""".rows()

private val WHEEL = """
.kkkk.
knnnnk
knkknk
knkknk
knnnnk
.kkkk.""".rows()

private val WAGON = """
....kkkkkkkkkkkk....
..kkhhhhhhhhhhhhkk..
.kttDttttDttttDtttk.
ktttDttttDttttDttttk
ktttDttttDttttDttttk
ktttDttttDttttDttttk
ktttDttttDttttDttttk
ktttDttttDttttDttttk
ktttDttttDttttDttttk
ktttDttttDttttDttttk
kDDDDDDDDDDDDDDDDDDk
kkkkkkkkkkkkkkkkkkkk
knnnnnnnnnnnnnnnnnnk
kNNNNNNNNNNNNNNNNNNk
.kkkkkkkkkkkkkkkkkk.""".rows()

private val CATAPULT_ARM = """
........kkkk.
.......kwwWWk
.......kwWWWk
......kknnkk.
.....knnkk...
....knnk.....
...knnk......
..knnk.......
.knnk........
knnk.........""".rows()

private val CATAPULT_BASE = """
.........kttk.........
.........kttk.........
.........kttk.........
.........kttk.........
kkkkkkkkkkttkkkkkkkkkk
khhhhhhhhhhhhhhhhhhhhk
kttttttttttttttttttttk
kDDDDDDDDDDDDDDDDDDDDk
kkkkkkkkkkkkkkkkkkkkkk""".rows()

private val BOAT = """
..........kk..........
..........knkk........
.........kknttk.......
........kDknhttk......
........kDknhttk......
.......kDDknhtttk.....
.......kDDknhtttk.....
......kDDDknhttttk....
......kDDDknhttttk....
.....kDDDDknhtttttk...
.....kkkkkknhttttttk..
..........knkkkkkkkk..
kkkkkkkkkkknkkkkkkkkkk
knnnnnnnnnnnnnnnnnnnnk
.knnnnnnnnnnnnnnnnnnk.
.kNNNNNNNNNNNNNNNNNNk.
..kNNNNNNNNNNNNNNNNk..
...kNNNNNNNNNNNNNNk...
....kkkkkkkkkkkkkk....""".rows()

private val WARSHIP = """
...........kk...........
....kkkkkkkkkkkkkkkk....
....knnnnnnnnnnnnnnk....
....kttttttttttttttk....
....kttttttttttttttk....
....kDDDDDDDDDDDDDDk....
....kttttttttttttttk....
....kttttttttttttttk....
....kDDDDDDDDDDDDDDk....
....kttttttttttttttk....
....kkkkkkkkkkkkkkkk....
...........knnk.........
kkk........knnk......kkk
kyykkkkkkkkkkkkkkkkkkyyk
knnnyynnyynnyynnyynnnyk.
knnnyynnyynnyynnyynnnnk.
.kNNNNNNNNNNNNNNNNNNNk..
..kNNNNNNNNNNNNNNNNNk...
...kkkkkkkkkkkkkkkkk....""".rows()

/** Later parts cover earlier ones. */
val UNITS = mapOf(
    Kind.SETTLER to listOf(Part(2, 2, WAGON), Part(4, 15, WHEEL), Part(14, 15, WHEEL)),
    Kind.SCOUT to listOf(Part(5, 6, MAN), Part(14, 6, STAFF), Part(2, 12, PACK)),
    Kind.WARRIOR to listOf(Part(5, 6, MAN), Part(14, 5, AXE), Part(2, 13, ROUND_SHIELD)),
    Kind.SPEARMAN to listOf(Part(5, 6, MAN), Part(15, 1, SPEAR), Part(2, 13, ROUND_SHIELD)),
    Kind.ARCHER to listOf(Part(4, 6, MAN), Part(14, 4, BOW)),
    Kind.HORSEMAN to listOf(Part(1, 8, HORSE), Part(4, 1, MAN.take(11)), Part(7, 12, LEG)),
    Kind.SWORDSMAN to listOf(Part(6, 6, MAN), Part(9, 3, CREST), Part(15, 2, SWORD), Part(0, 11, TALL_SHIELD)),
    Kind.CATAPULT to listOf(Part(1, 8, CATAPULT_BASE), Part(3, 1, CATAPULT_ARM), Part(2, 16, WHEEL), Part(16, 16, WHEEL)),
    Kind.BOAT to listOf(Part(1, 3, BOAT)),
    Kind.WARSHIP to listOf(Part(0, 3, WARSHIP)),
)

// === SECTION: Badges ===

/** Units inside a city, where a whole figure would be too small to read: only what they carry. */
val BADGES = mapOf(
    Kind.SETTLER to """
.ttttttttt.
ttttttttttt
ttttttttttt
ttttttttttt
ttttttttttt
...........
nnnnnnnnnnn
.nnn...nnn.
.n.n...n.n.
.nnn...nnn.""",
    Kind.SCOUT to """
...tttt....
...tttt....
...tttt....
...tttt....
...tttt....
...ttttt...
...ttttttt.
...tttttttt
...........
...nnnnnnnn""",
    Kind.WARRIOR to """
.tt..n..tt.
tttt.n.tttt
tttttnttttt
tttttnttttt
tttt.n.tttt
.tt..n..tt.
.....n.....
.....n.....
.....n.....
.....n.....
.....n.....""",
    Kind.SPEARMAN to """
.....t.....
....ttt....
...ttttt...
...ttttt...
....ttt....
.....n.....
.....n.....
.....n.....
.....n.....
.....n.....
.....n.....""",
    Kind.ARCHER to """
...ttt.....
...n.ttt...
...n...tt..
...n....tt.
...n.....t.
nnnnnnnnnnn
...n.....t.
...n....tt.
...n...tt..
...n.ttt...
...ttt.....""",
    Kind.HORSEMAN to """
......t.t..
.....tttt..
....tttttt.
...ttt.tttt
..ttttttttt
..tttttttt.
.tttttt....
.tttttt....
.ttttttt...
.tttttttt..""",
    Kind.SWORDSMAN to """
tt.......tt
ttt.....ttt
.ttt...ttt.
..ttt.ttt..
...ttttt...
....ttt....
...ttttt...
y.ttt.ttt.y
.ytt...tty.
.yy.....yy.
n..y...y..n""",
    Kind.CATAPULT to """
........tt.
.......tttt
.......tttt
......n.tt.
.....n.....
....n......
...n.......
ttttttttttt
.nn.....nn.
nnnn...nnnn
.nn.....nn.""",
    Kind.BOAT to """
.....nt....
....tntt...
....tntt...
...ttnttt..
...ttnttt..
..tttntttt.
.....n.....
nnnnnnnnnnn
.nnnnnnnnn.
..nnnnnnn..""",
    Kind.WARSHIP to """
..ttttttt..
..ttttttt..
..ttttttt..
..ttttttt..
..ttttttt..
.....n.....
y....n....y
nnnnnnnnnnn
nynnynnynnn
.nnnnnnnnn.""",
).mapValues { it.value.rows() }

// === SECTION: Places and signs ===

private val HOUSE = """
...kkkkkk...
..khhhhhhk..
.khhhhhhhhk.
kttttttttttk
kttttttttttk
kkkkkkkkkkkk
.kcccccccck.
.kcccccccck.
.kcccccccck.
.kcccccccck.
.kcccccccck.
.kcccccccck.
.kcccccccck.
.kkkkkkkkkk.""".rows()

private val WALLS = """
kkkk.kkkk.kkkk.kkkk.kkkk
kwwk.kwwk.kwwk.kwwk.kwwk
kwwkkkwwkkkwwkkkwwkkkwwk
kwwwwwwwwwwwwwwwwwwwwwwk
kWWWWWWWWWWWWWWWWWWWWWWk
kWkkWWWkkWWWWkkWWWkkWWWk
kWWWWWWWWWWWWWWWWWWWWWWk
kWWWkkWWWWkkWWWWkkWWWkWk
kWWWWWWWWWWWWWWWWWWWWWWk
kWkkWWWkkWWWWkkWWWkkWWWk
kWWWWWWWWWWWWWWWWWWWWWWk
kkkkkkkkkkkkkkkkkkkkkkkk""".rows()

/** Where the number of people goes. */
private val PLATE = List(12) { if (it == 0 || it == 11) "kkkkkkkkkkkkkk" else "kppppppppppppk" }

val HOUSES = listOf(Part(0, 4, HOUSE), Part(12, 4, HOUSE), Part(6, 0, HOUSE))
val CITY = HOUSES + Part(5, 10, PLATE)
val WALLED_CITY = HOUSES + Part(0, 10, WALLS) + Part(5, 10, PLATE)

val CHEST = listOf(Part(3, 3, """
.y..............y.
yyy............yyy
.y..............y.
..................
kkkkkkkkkkkkkkkkkk
kHHHHHHHHHHHHHHHHk
knnnnnnnnnnnnnnnnk
knnnnnnnnnnnnnnnnk
knnnnnyyyynnnnnnnk
kkkkkkyyyykkkkkkkk
kNNNNNykkyNNNNNNNk
kNNNNNyyyyNNNNNNNk
kNNNNNNNNNNNNNNNNk
kNNNNNNNNNNNNNNNNk
kNNNNNNNNNNNNNNNNk
kkkkkkkkkkkkkkkkkk""".rows()))

/** In front of a unit on guard. */
val GUARD = listOf(Part(0, 13, """
kkkkkkkkk
kyyyYyyyk
kyyyYyyyk
kYYYYYYYk
kyyyYyyyk
kyyyYyyyk
.kyyYyyk.
..kyYyk..
...kkk...""".rows()))

/** Under everything of a tribe at war with you. */
val WAR = listOf(Part(0, 17, """
....rrrrrrrrrrrrrrrr....
.rrrrrrrrrrrrrrrrrrrrrr.
rrrrrrrrrrrrrrrrrrrrrrrr
rrrrrrrrrrrrrrrrrrrrrrrr
rrrrrrrrrrrrrrrrrrrrrrrr
.rrrrrrrrrrrrrrrrrrrrrr.
....rrrrrrrrrrrrrrrr....""".rows()))

/** Over a place where units fight. */
val CLASH = listOf(Part(4, 4, """
.......y.......
.y.....y.....y.
..yy..yyy..yy..
..yyyyrrryyyy..
...yyrrrrryy...
...yrrwwwrry...
..yyrwwwwwryy..
yyyrrwwwwwrryyy
..yyrwwwwwryy..
...yrrwwwrry...
...yyrrrrryy...
..yyyyrrryyyy..
..yy..yyy..yy..
.y.....y.....y.
.......y.......""".rows()))

private val TREE = """
....gg....
...gaag...
...gabg...
..gaabbg..
..gabbbg..
.gaaabbbg.
.gabbbbbg.
gaaabbbbbg
gabbbbbbbg
.gggNNggg.
...gNNg...""".rows()

val TREES = listOf(Part(7, 1, TREE), Part(0, 6, TREE), Part(13, 8, TREE), Part(6, 12, TREE))

val HILLS = listOf(Part(1, 8, """
..........KK..........
.........KHHK.........
........KHHHIK........
.......KHHHIIJK.......
...KK.KHHHHIIJJK......
..KHHKHHHHIIIJJJK.....
.KHHIKHHHIIIIJJJJK.KK.
KHHHIIHHHIIIJJJJJKKHJK
KHHIIIHHIIIIJJJJJJHIJK
KHIIIIIIIIIJJJJJJHIIJK
KKKKKKKKKKKKKKKKKKKKKK""".rows()))

// === SECTION: Buildings ===

/** For the list of things to build. Units show themselves there. */
val BUILDINGS = mapOf(
    Build.GRANARY to listOf(Part(5, 4, """
......kk......
....kkyykk....
..kkyyyyYYkk..
.kyyyyyyYYYYk.
kyyyyyyyYYYYYk
kkkkkkkkkkkkkk
.kcccccccccck.
.kcccccccccck.
.kcckkkkkkcck.
.kckyyyyyykck.
.kckyyYyyykck.
.kckyyyyYykck.
.kcckkkkkkcck.
.kcccccccccck.
.kkkkkkkkkkkk.""".rows())),
    Build.WORKSHOP to listOf(Part(4, 4, """
..kkkkkkkkkk....
.kwwwwwwwwwwk...
.kwwwwwwwwwwWk..
.kWWWWWWWWWWWk..
..kkkkknnkkkk...
......knNk......
......knNk......
......knNk......
......knNk......
......knNk......
......knNk......
......knNk......
......knNk......
......knNk......
......kkkk......""".rows())),
    Build.LIBRARY to listOf(Part(2, 6, """
..kkkkkkk..kkkkkkk..
.kpppppppkkpppppppk.
kkpWWWWWpkkpWWWWWpkk
krpppppppkkppppppprk
krpWWWWWpkkpWWWWWprk
krpppppppkkppppppprk
krpWWWWWpkkpWWWWWprk
krpppppppkkppppppprk
krpWWWWWpkkpWWWWWprk
krpppppppkkppppppprk
krrkkkkkkkkkkkkkkrrk
krrrrrrrkkkkrrrrrrrk
.kkkkkkk....kkkkkkk.""".rows())),
    Build.WALLS to listOf(Part(0, 8, WALLS)),
    Build.GATHER to listOf(Part(3, 6, """
.....kkkk.kkkk....
....krrrrkaaaak...
...kkrrrrkaaaakk..
..kyykrrkyykaakyk.
kkkkkkkkkkkkkkkkkk
knnnnnnnnnnnnnnnnk
kkkkkkkkkkkkkkkkkk
.knNnNnNnNnNnNnNk.
.kNnNnNnNnNnNnNnk.
.knNnNnNnNnNnNnNk.
.kNnNnNnNnNnNnNnk.
..kkkkkkkkkkkkkk..""".rows())),
    Build.MARKET to listOf(Part(2, 4, """
kkkkkkkkkkkkkkkkkkkk
krrrppprrrppprrrpppk
krrrppprrrppprrrpppk
krrrppprrrppprrrpppk
krrrppprrrppprrrpppk
kkkkkkkkkkkkkkkkkkkk
.knk............knk.
.knk............knk.
.knk............knk.
kkkkkkkkkkkkkkkkkkkk
kaayyrraayyrraayyrrk
knnnnnnnnnnnnnnnnnnk
kNNNNNNNNNNNNNNNNNNk
kNNNNNNNNNNNNNNNNNNk
kkkkkkkkkkkkkkkkkkkk""".rows())),
    Build.HARBOR to listOf(Part(4, 3, """
......kkkk......
.....kwwwwk.....
.....kwkkWk.....
.....kwwWWk.....
......kwWk......
...kkkkwWkkkk...
...kwwwwWWWWk...
...kkkkwWkkkk...
......kwWk......
......kwWk......
kk....kwWk....kk
kwk...kwWk...kWk
kwwk..kwWk..kWWk
kwwwk.kwWk.kWWWk
.kwwwkkwWkkWWWk.
..kwwwwwWWWWWk..
...kkwwwWWWkk...
.....kkkkkk.....""".rows())),
    Build.SCHOOL to listOf(Part(1, 3, """
..........kk..........
.......kkkppkkk.......
....kkkppppppppkkk....
.kkkppppppppppppppkkk.
kppppppppppppppppppppk
kkkkkkkkkkkkkkkkkkkkkk
.kcccccccccccccccccck.
.kkkkkkkkkkkkkkkkkkkk.
.kpck.kpck..kpck.kpck.
.kpck.kpck..kpck.kpck.
.kpck.kpck..kpck.kpck.
.kpck.kpck..kpck.kpck.
.kpck.kpck..kpck.kpck.
.kpck.kpck..kpck.kpck.
.kkkkkkkkkkkkkkkkkkkk.
kcccccccccccccccccccck
kkkkkkkkkkkkkkkkkkkkkk""".rows())),
    Build.FORGE to listOf(Part(7, 5, """
kkkkkkkk
krryyyyk
kkkkkkkk""".rows()), Part(2, 7, """
kkkkkkkkkkkkkkkkkkkk
kwwwwwwwwwwwwwwwwwwk
.kkWWWWWWWWWWWWWWWWk
...kkWWWWWWWWWWWkkk.
.....kkWWWWWWWkk....
.......kWWWWWk......
.......kWWWWWk......
......kkWWWWWkk.....
....kkWWWWWWWWWkk...
....kWWWWWWWWWWWk...
....kkkkkkkkkkkkk...""".rows())),
    Build.AQUEDUCT to listOf(Part(1, 4, """
kkkkkkkkkkkkkkkkkkkkkk
kuuuUUuuuuUUuuuuUUuuuk
kuuuuuuuuuuuuuuuuuuuuk
kkkkkkkkkkkkkkkkkkkkkk
kwwwwwwwwwwwwwwwwwwwwk
kWWWkkkkkWWWWkkkkkWWWk
kWWkk...kkWWkk...kkWWk
kWWk.....kWWk.....kWWk
kWWk.....kWWk.....kWWk
kWWk.....kWWk.....kWWk
kWWk.....kWWk.....kWWk
kWWk.....kWWk.....kWWk
kWWk.....kWWk.....kWWk
kkkk.....kkkk.....kkkk""".rows())),
)

private fun String.rows() = trim('\n').lines()

// === SECTION: Bitmaps ===

/** Turns the pictures into bitmaps, each the first time it is needed. */
class Art {
    private val paint = Paint()
    private val made = HashMap<Any, Bitmap>()

    val chest get() = picture("chest", OWNERS[PLAYER], CHEST)
    val guard get() = picture("guard", OWNERS[PLAYER], GUARD)
    val clash get() = picture("clash", OWNERS[PLAYER], CLASH)
    val war get() = picture("war", OWNERS[PLAYER], WAR)

    fun city(owner: Int, walls: Boolean) = picture("city" to walls to owner, OWNERS[owner], if (walls) WALLED_CITY else CITY)

    fun unit(piece: Piece) = clothes(piece).let { picture(piece.kind to it, it, UNITS.getValue(piece.kind)) }

    fun build(build: Build) = picture(build, READY, build.kind?.let { UNITS.getValue(it) } ?: BUILDINGS.getValue(build))

    /** 13 pixels wide and high. The roof already shows the tribe, whose color could be too dark here. */
    fun badge(piece: Piece) = (if (piece.owner == PLAYER) clothes(piece) else READY).let { color ->
        made.getOrPut("badge" to piece.kind to color) {
            bitmap(13) {
                box(it, 0, 0, 13, 13, BACKGROUND)
                draw(it, listOf(Part(1, 1, BADGES.getValue(piece.kind))), color)
            }
        }
    }

    fun terrain(terrain: Terrain?, cell: Int): Bitmap {
        val variant = (cell / SIZE * 7 + cell % SIZE * 3 + cell / SIZE * (cell % SIZE)) % VARIANTS
        return made.getOrPut("land" to terrain to variant) { bitmap(TILE) { land(it, terrain, Random(variant + 1)) } }
    }

    private fun clothes(piece: Piece) = if (piece.owner != PLAYER) OWNERS[piece.owner] else if (piece.idle) READY else DONE

    private fun picture(key: Any, owner: Int, parts: List<Part>) = made.getOrPut(key) { bitmap(TILE) { draw(it, parts, owner) } }

    private fun bitmap(size: Int, draw: (Canvas) -> Unit) = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun land(canvas: Canvas, terrain: Terrain?, random: Random) {
        fun spot(width: Int, height: Int, color: Int) = box(canvas, random.nextInt(1, TILE - width), random.nextInt(1, TILE - height), width, height, color)
        canvas.drawColor(when (terrain) {
            Terrain.GRASS -> GRASS
            Terrain.FOREST -> FOREST
            Terrain.HILL -> HILL_GRASS
            Terrain.WATER -> WATER
            null -> UNKNOWN
        })
        when (terrain) {
            Terrain.GRASS -> {
                repeat(4) {
                    val x = random.nextInt(2, TILE - 4)
                    val y = random.nextInt(2, TILE - 4)
                    box(canvas, x, y, 1, 2, FOREST)
                    box(canvas, x + 1, y + 1, 1, 1, FOREST)
                    box(canvas, x + 2, y, 1, 2, rgb(0x96D162))
                }
                if (random.nextBoolean()) spot(2, 2, rgb(0xFFF3B0))
            }
            Terrain.FOREST -> draw(canvas, TREES, FOREST)
            Terrain.HILL -> draw(canvas, HILLS, HILL)
            Terrain.WATER -> for (y in listOf(7, 17)) {
                val x = random.nextInt(2, TILE - 9)
                box(canvas, x, y, 5, 1, rgb(0x7DB9F2))
                box(canvas, x + 5, y + 1, 2, 1, rgb(0x7DB9F2))
            }
            null -> repeat(4) { spot(3, 1, rgb(0x31284A)) }
        }
        // A faint grid, for counting steps.
        box(canvas, TILE - 1, 0, 1, TILE, 0x18000000)
        box(canvas, 0, TILE - 1, TILE, 1, 0x18000000)
    }

    private fun draw(canvas: Canvas, parts: List<Part>, owner: Int) {
        val colors = palette(owner)
        for (part in parts) part.rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, letter -> box(canvas, part.x + x, part.y + y, 1, 1, colors.getValue(letter)) }
        }
    }

    private fun box(canvas: Canvas, x: Int, y: Int, width: Int, height: Int, color: Int) {
        paint.color = color
        canvas.drawRect(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat(), paint)
    }
}
