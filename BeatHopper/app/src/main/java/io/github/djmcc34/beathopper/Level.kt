package io.github.djmcc34.beathopper

/** The cube covers this many blocks each beat, and a jump lasts exactly one beat. */
const val BLOCKS_PER_BEAT = 4

/** Practice checkpoints; every section starts with a flat, safe beat. */
const val SECTION = 16

/** Ground height where there is no ground. */
const val PIT = -99
private const val NO_CAP = 999
private const val NO_SLAB = PIT

/** Blocks from the floor to the ceiling the cube runs along while gravity is flipped, and while flying. */
const val ROOF = 6
const val SKY = 8

/** Thickness of a floating platform. */
const val SLAB = 0.5f

/**
 * One beat, four blocks wide. 0 is level ground, + the height after [rise], _ a gap, ^ a spike, * a pad and
 * # a pillar with an opening from [low] to [high] blocks above the floor.
 */
private class Shape(val blocks: String, val rise: Int = 0, val low: Int = 0, val high: Int = SKY)

private val SHAPES = mapOf(
    // Ground and platforms. Jump on the beat for s d g u f n, half a beat late for x (y follows it).
    '.' to Shape("0000"), 's' to Shape("0^00"), 'd' to Shape("0^^0"), 'x' to Shape("000^"), 'y' to Shape("^000"),
    'g' to Shape("0__0"), 'f' to Shape("00__"), 'n' to Shape("00_+", 1),
    'u' to Shape("00++", 1), 'v' to Shape("00++", -1), 'D' to Shape("00++", -3),
    // A pad crosses the wide gap "po" or goes up "P"; a jump with a ring crosses "ro" or goes up "R".
    'p' to Shape("*___"), 'P' to Shape("*0++", 3), 'r' to Shape("0___"), 'R' to Shape("0___", 3), 'o' to Shape("__00"),
    // F flips gravity, W starts flying and E ends it. Flying goes past pillars and through tunnels.
    'F' to Shape("0000"), 'W' to Shape("0000"), 'E' to Shape("0000"),
    'l' to Shape("0##0", high = 4), 'm' to Shape("0##0", low = 2, high = 6), 't' to Shape("0##0", low = 4),
    'L' to Shape("####", high = 4), 'T' to Shape("####", low = 4),
)

/**
 * One block's width of level. Heights are blocks above the starting floor, or where gravity is [flipped],
 * blocks down from the [ceiling].
 */
class Column(
    /** World height of the floor the camera follows. */
    val base: Int,
    val ground: Int,
    val spike: Boolean = false,
    val slab: Int = NO_SLAB,
    val slabSpike: Boolean = false,
    val pad: Boolean = false,
    val flipped: Boolean = false,
    val flying: Boolean = false,
    val ceiling: Int = NO_CAP,
    /** Height the cube's head cannot pass. */
    val cap: Int = NO_CAP,
) {
    val floats get() = slab != NO_SLAB
    val top get() = if (floats) slab else ground
}

private val NOTHING = Column(0, PIT)

/**
 * [plan] has a letter per beat, see [SHAPES]; spaces are ignored. Between [ and ] the ground is made of
 * floating platforms over a floor of spikes. While gravity is flipped, the letters describe the ceiling.
 */
class Level(val name: String, val bpm: Int, val root: Int, plan: String, val groove: Groove = Groove.DISCO) {
    val beats = plan.filter { it !in " []" }
    private val columns = ArrayList<Column>()
    private val heights = IntArray(beats.length)

    init {
        var height = 0
        var floor = 0
        var ceiling = NO_CAP
        var spikes = PIT
        var flipped = false
        var flying = false
        var n = 0
        for (letter in plan) {
            when (letter) {
                ' ' -> continue
                '[' -> { spikes = height - 2; continue }
                ']' -> { spikes = PIT; continue }
                'F' -> {
                    flipped = !flipped
                    if (flipped) {
                        floor = height
                        ceiling = height + ROOF
                        height = 0
                    } else {
                        height = floor
                    }
                }
                'W' -> { flying = true; ceiling = height + SKY }
                'E' -> flying = false
            }
            val shape = SHAPES.getValue(letter)
            heights[n++] = height
            for (block in shape.blocks) {
                val top = if (block == '+') height + shape.rise else height
                val pit = spikes != PIT
                val solid = block != '_'
                columns += Column(
                    base = if (flipped) floor else top,
                    ground = when {
                        pit -> spikes
                        !solid -> PIT
                        block == '#' -> top + shape.low
                        else -> top
                    },
                    spike = pit || block == '^',
                    slab = if (pit && solid) top else NO_SLAB,
                    slabSpike = pit && block == '^',
                    pad = block == '*',
                    flipped = flipped,
                    flying = flying,
                    ceiling = if (flipped || flying) ceiling else NO_CAP,
                    cap = when {
                        flipped -> ROOF
                        flying && block == '#' -> height + shape.high
                        flying -> ceiling
                        else -> NO_CAP
                    },
                )
            }
            height += shape.rise
        }
    }

    /** The same columns as seen with normal gravity: under a flipped one is plain floor. */
    private val floors = columns.map { if (it.flipped) Column(it.base, it.base) else it }
    private val before = Column(0, 0)
    private val after = columns.last().let { Column(it.base, it.base) }

    val length get() = columns.size

    fun column(i: Int): Column = if (i < 0) before else if (i < columns.size) columns[i] else after

    /** What there is at column [i] on the floor, or with [up] on the ceiling. */
    fun column(i: Int, up: Boolean): Column = when {
        up -> column(i).let { if (it.flipped) it else NOTHING }
        i in floors.indices -> floors[i]
        else -> column(i)
    }

    /** Height a ring in beat [n] is reached from by jumping on the beat, or [PIT] if there is no ring. */
    fun ring(n: Int): Int = if (n in beats.indices && beats[n] in "rR") heights[n] else PIT

    /** The beats into beat [n] at which the player should press to jump. */
    fun jumpsAt(n: Int): List<Double> = when (beats[n]) {
        's', 'd', 'g', 'u', 'f', 'n' -> ON_BEAT
        'r', 'R' -> TWICE
        'x' -> OFF_BEAT
        else -> emptyList()
    }

    /** Like [jumpsAt], but also where something else moves the cube. The melody plays there. */
    fun notesAt(n: Int): List<Double> = if (beats[n] in "pPFWElmtLT") ON_BEAT else jumpsAt(n)
}

private val ON_BEAT = listOf(0.0)
private val OFF_BEAT = listOf(0.5)
private val TWICE = listOf(0.0, 0.5)

val LEVELS = listOf(
    Level(
        "First Hop", 144, 57,
        "....s...s...s... ..u...u.s...v.v. ..[f.f.f.f.]..s... ..u.u.[f.n.]s.v..." +
            "..po...P..D..s.. ..W...m...m...E. ..s...u.[f.f.n.].. ..v.s.v.s.v.s.v." +
            "..F...s...s...F. ..s.s.u.[f.f.]v...",
        Groove.DISCO,
    ),
    Level(
        "Stepping Up", 147, 55,
        "..s.d...s.d.u.u. ..[n.n.f.n.]s.d... ..D..s..P..s..D. ..uu.uu.[f.f.]s..." +
            "..W..l..m..t..E. ..[ffff]..vv.s.... ..F..s..s.d...F. ..po.po.s.P..D.." +
            "..[nnn.f.vv.]s.... ..D..d..s.d..v.. ..u.u.[ff.ff.]s...",
        Groove.STRUT,
    ),
    Level(
        "Updraft", 150, 53,
        "..s...d...po.... ..P..D..P..s.D.. ..F..s..d..F.... ..ro...ro...s..." +
            "..[n.f.n.f.]R..... ..W..m..l..t..E. ..[f.ro.f.po.]s... ..F.s.u.v.d.F..." +
            "..D..s.P..D..d.. ..W.l.m.t.m.l.E. ..[nn.ro.nn.]d.... ..D..po.s.D..d..",
        Groove.TIGHT,
    ),
    Level(
        "Offbeat", 150, 52,
        "..s.xy..d.xy.... ..u.xy.u.xy.[f.f.] ..ro.xy.ro.xy... ..[ff.nn.ff.]s.s.." +
            "..F.xy.d.xy.F... ..W..m.t..m.l.E. ..P..xy.D..dd... ..[ro.ro.nn.]xy..." +
            "..D..dd.xy.po.s. ..F.d.po.xy.s.F. ..W.l.t.l.t.m.E. ..[fnfn.ff.]xy.d..",
        Groove.DISCO,
    ),
    Level(
        "Night Shift", 153, 50,
        "..dsd...gdg.xy.. ..uu.[nn.nn.]s.... ..ro.D..ro.D..s. ..P..R..[ff.f.]..." +
            "..F.dd.xy.ud.F.. ..W.m.l.m.t.m.E. ..D..gdg.P..xy.. ..[po.ro.nvnv.]..." +
            "..D..F.po.d.s.F. ..dd.ro.dd.po... ..W.lmt.m.tml.E. ..[ffnn.R.ff.]s..." +
            "..D..D..gg.xy.d.",
        Groove.STRUT,
    ),
    Level(
        "Overdrive", 156, 48,
        "..dd.xyd.gg.xy.. ..[nnn.ro.nn.]d... ..D..ddxy.P..dd. ..F.dd.po.xy.F.." +
            "..W.lmt.tml.mm.E ..[ro.ro.po.ff.].. ..R..D..ro.xy.d. ..[fnfnfn.vvv.]..." +
            "..F.d.F.d.F.d.F. ..D..dxyd.gg.po. ..WLLmTTmLLmTT.E ..[R.ff.nn.ro.f].." +
            "..D..dd.xy.D..s. ..P..[ff]ro.dd....",
        Groove.TIGHT,
    ),
)
