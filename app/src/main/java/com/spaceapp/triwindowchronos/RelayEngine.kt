package com.spaceapp.triwindowchronos

enum class Era(val label: String) {
    PAST("昨天"), PRESENT("今天"), FUTURE("明天");
    val next get() = entries.getOrNull(ordinal + 1)
}

enum class SoundCue {
    INTERACT, STAGE_COMPLETE, TRANSFER, REWRITE, WARNING, VICTORY,
    SPLASH, KNOCK, STEAM, ICE_CRACK, BELL, WOBBLE, GROW, DOOR_OPEN,
}

data class SoundEvent(val cue: SoundCue, val era: Era, val serial: Int)

enum class RelayLevel(val number: Int, val title: String, val goal: String) {
    ORCHARD(1, "没有树的果子", "让小人从昨天走到明天"),
    SNOW(2, "只下过一场雪", "让三座浮桥都托起小人"),
    GEAR(3, "炉火里的齿轮", "让升降台停在对岸的高度"),
    LIGHT(4, "借一束冬阳", "让阳光照到门上的金色日轮"),
    HUB(5, "把冬天带回家", "送小人去左上层的家");

    val isMainRoom get() = this != HUB
    fun next() = entries[number % 4]
    companion object {
        val mainRooms = entries.filter { it.isMainRoom }
    }
}

enum class Piece(val title: String) {
    SEED("树苗"), APPLE("金果"), JUG("水壶"), COG("铜齿轮"),
    BRASS("金框镜"), GLASS("蓝框镜"), TROUGH("水槽"), BOARD("桥把手"),
    WHEEL("摇轮"), BRAKE("红色棘爪");

    val mirror get() = this == BRASS || this == GLASS
    val portable get() = this == APPLE || this == JUG || this == COG || mirror
    val switch get() = this == TROUGH || this == BOARD || this == WHEEL || this == BRAKE
}

/** Each location has a real receiving surface. The light rack counts from the upper left. */
enum class Site(val title: String) {
    AWAY(""), VAULT("保管箱"), POT("花盆"), DISH("浅碟"), TREE("枝头"),
    BASKET("绳篮"), DRAIN("排水口"), SHELF("果碟"), STAND("壶座"),
    LOAD("配重篮"), DRIP("炉边滴槽"), WELL("水井"), RACK("齿轮架"), FIRE("炉排"), AXLE("空轴"),
    PRESS(""), SPIN("转镜"), NW("左上"), N("上中"), NE("右上"),
    W("左中"), M("正中"), E("右中"), SW("左下"), S("下中"), SE("右下"),
    GOLD_REST("金镜托"), BLUE_REST("蓝镜托");

    val socket get() = if (ordinal in NW.ordinal..SE.ordinal) ordinal - NW.ordinal else -1
    companion object {
        val sockets = entries.subList(NW.ordinal,SE.ordinal + 1)
        fun socket(i: Int) = sockets[i]
    }
}

enum class Form { DRY, FULL, FROZEN, SLASH, BACKSLASH }

data class Item(val site: Site, val form: Form = Form.DRY) {
    val exists get() = site != Site.AWAY
    val wet get() = form == Form.FULL
    val frozen get() = form == Form.FROZEN
    val slash get() = form == Form.SLASH
    fun label(id: Piece) = when {
        id == Piece.JUG -> if (wet) "满壶水" else "空水壶"
        frozen -> "冰封的齿轮"
        else -> id.title
    }
    companion object {
        val missing = Item(Site.AWAY)
        // The only seed has no upstream copy. Like items stored in a room it must
        // keep its identity when the renderer queries it again on the next frame.
        internal val plantedSeed = Item(Site.POT)
        internal val liftedSeed = Item(Site.DISH)
    }
}

data class RelayVaulted(val id: Piece, val item: Item, val sourceEra: Era)

data class Room(
    val fruit: Item = Item.missing,
    val jug: Item = Item.missing,
    val cog: Item = Item.missing,
    val brass: Item = Item.missing,
    val glass: Item = Item.missing,
    val folded: Boolean = true,
    val water: Boolean = false,
) {
    fun get(id: Piece): Item = when (id) {
        Piece.APPLE -> fruit
        Piece.JUG -> jug
        Piece.COG -> cog
        Piece.BRASS -> brass
        Piece.GLASS -> glass
        else -> Item.missing
    }
    fun with(id: Piece, item: Item): Room = when (id) {
        Piece.APPLE -> copy(fruit = item, water = water && (fruit.site != Site.DRAIN || item.site == Site.DRAIN))
        Piece.JUG -> copy(jug = item)
        Piece.COG -> copy(cog = item)
        Piece.BRASS -> copy(brass = item)
        Piece.GLASS -> copy(glass = item)
        else -> this
    }
}

data class RelayCommand(val era: Era, val id: Piece, val target: Site, val unbox: Boolean = false) {
    val stores get() = target == Site.VAULT
    val source get() = if (unbox) null else era
    fun label(w: RelayWorld): String {
        val day = w.location(era)
        val name = (if (unbox) w.vault?.item else w.item(id, era))?.label(id) ?: id.title
        return when {
            stores -> "把${day}的${name}放进紫色保管箱"
            unbox -> "把箱里的${name}放到${day}的${target.title}"
            id == Piece.SEED && target == Site.DISH -> "轻捏${day}的树苗，或把它拔出花盆"
            id == Piece.SEED -> "轻捏树苗，种回${day}的花盆"
            target == Site.SPIN -> "轻捏${day}的$name，转动九十度"
            id.switch -> "轻捏${day}的$name"
            target == Site.WELL -> "把${day}的水倒进水井"
            else -> "把${day}的${name}拖到${target.title}"
        }
    }
}

data class RelayHint(val label: String, val command: RelayCommand)
data class RelayResult(val world: RelayWorld, val accepted: Boolean, val message: String? = null)

/**
 * A board is independent of its animation clock. An accepted move writes only its own future.
 * The two intentional causal dependencies are the single snowfall and the orchard's fruit.
 */
data class RelayWorld(
    val level: RelayLevel,
    val rooms: List<Room>,
    val vault: RelayVaulted? = null,
    val planted: Boolean = true,
    val diverted: Boolean = false,
    val wound: Boolean = false,
    val lowered: Boolean = false,
    val thawed: Boolean = false,
    val robotEra: Era = Era.PAST,
    val robotWalkMs: Long = 0,
    val won: Boolean = false,
    val lastSound: SoundEvent? = null,
) {
    operator fun get(day: Era) = rooms[day.ordinal]
    fun item(id: Piece, day: Era) = when {
        id == Piece.SEED && (level == RelayLevel.ORCHARD || finale) && day == Era.PAST ->
            if (planted) Item.plantedSeed else Item.liftedSeed
        else -> get(day).get(id)
    }

    val finale get() = level == RelayLevel.HUB
    val onMove get() = robotWalkMs > 0 && !won
    val grown get() = when (level) {
        RelayLevel.ORCHARD, RelayLevel.HUB -> planted
        RelayLevel.SNOW -> !diverted
        else -> false
    }
    val clearPath get() = !won && (onMove || isDayOpen(robotEra))

    fun isDayOpen(day: Era): Boolean {
        val r = get(day)
        return when (level) {
            RelayLevel.ORCHARD -> r.fruit.site == Site.BASKET && (day == Era.PAST || !planted)
            RelayLevel.SNOW -> !r.folded && r.water && (day != Era.FUTURE || r.fruit.site == Site.DRAIN)
            RelayLevel.GEAR -> when (day) {
                Era.PAST -> wound
                Era.PRESENT -> loaded(r) && wound
                Era.FUTURE -> lowered
            }
            RelayLevel.LIGHT -> Sunlight.trace(this, day).lit && (day != Era.FUTURE || thawed)
            RelayLevel.HUB -> when (day) {
                Era.PAST -> r.fruit.site == Site.BASKET
                Era.PRESENT -> !grown && loaded(r)
                Era.FUTURE -> r.water && r.fruit.site == Site.DRAIN && Sunlight.trace(this, day).lit
            }
        }
    }
    // The mill's crank has a non-return pawl. Disconnect it for gravity to drive the lift.
    // In the tower the shaft instead joins the basket directly to the lift, without the crank.
    fun loaded(r: Room) = (if (finale) r.cog.site == Site.AXLE else r.cog.site != Site.AXLE) &&
        r.jug.site == Site.LOAD && r.jug.wet

    internal fun edit(day: Era, change: (Room) -> Room): RelayWorld =
        copy(rooms = rooms.toMutableList().apply { set(day.ordinal, change(get(day.ordinal))) })
    internal fun writeFrom(day: Era, change: (Era, Room) -> Room): RelayWorld =
        copy(rooms = rooms.mapIndexed { i, r -> if (i < day.ordinal) r else change(Era.entries[i], r) })

    internal fun sound(cue: SoundCue, day: Era) =
        copy(lastSound = SoundEvent(cue, day, (lastSound?.serial ?: 0) + 1))
}

class RelayEngine {
    fun start(level: RelayLevel): RelayWorld {
        val fruit = Item(Site.TREE)
        val empty = Item(Site.STAND)
        val ice = Item(Site.RACK, Form.FROZEN)
        val gold = Item(Site.SW, Form.BACKSLASH)
        val blue = Item(Site.NE, Form.SLASH)
        val rooms = when (level) {
            RelayLevel.ORCHARD -> listOf(Room(), Room(), Room(fruit = fruit))
            RelayLevel.SNOW -> listOf(Room(jug = empty, water = true), Room(jug = empty), Room(fruit, empty))
            RelayLevel.GEAR -> listOf(Room(jug = empty), Room(jug = empty, cog = ice), Room(jug = empty, cog = ice))
            RelayLevel.LIGHT -> listOf(Room(brass = gold), Room(brass = gold), Room(brass = gold, glass = blue))
            RelayLevel.HUB -> listOf(Room(), Room(jug = empty), Room(fruit, empty, ice, gold, blue))
        }
        return RelayWorld(level, rooms)
    }

    /** Only a completed crossing commits the day. No previous gate is ever re-tested. */
    fun advance(w: RelayWorld, elapsed: Long): RelayWorld {
        if (w.won || elapsed <= 0L || !w.clearPath) return w
        val ms = w.robotWalkMs + elapsed.coerceAtMost(Clockhouse.walkMs(w.level, w.robotEra))
        val day = w.robotEra
        if (ms < Clockhouse.walkMs(w.level, day)) return w.copy(robotWalkMs = ms)
        val next = day.next
        return if (next == null) w.copy(won = true, robotWalkMs = 0).sound(SoundCue.VICTORY, day)
        else w.copy(robotEra = next, robotWalkMs = 0).sound(SoundCue.DOOR_OPEN, next)
    }

    fun execute(w: RelayWorld, c: RelayCommand): RelayResult {
        if (w.won || w.onMove) return RelayResult(w, false)
        return SeasonMechanisms.move(w, c)
    }

    fun hint(w: RelayWorld): RelayHint? = if (w.won || w.clearPath) null else
        WinterPlan.next(w)?.let { RelayHint(it.label(w), it) }
}
