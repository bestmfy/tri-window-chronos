package com.spaceapp.triwindowchronos

import com.spaceapp.triwindowchronos.Era.*
import com.spaceapp.triwindowchronos.Piece.*
import com.spaceapp.triwindowchronos.RelayLevel.*
import com.spaceapp.triwindowchronos.Site.*

internal val Era.roomLabel get() = when (this) {
    PAST -> "左下 · 昨天"
    PRESENT -> "右下 · 今天"
    FUTURE -> "楼上 · 明天"
}

internal val RelayLevel.opening get() = when (this) {
    ORCHARD -> "三间小屋，同一个地方的三天。"
    SNOW -> "雪只下过一次。今天的水去了哪里？"
    GEAR -> "升降台的另一头，吊着一只空篮。"
    LIGHT -> "光在每一天，从不同的方向照进来。"
    HUB -> "四间屋已经连在一起。有些东西能派上两次用场。"
}

internal fun RelayWorld.guideLine(learned: Boolean): String = when {
    onMove -> if (robotEra == FUTURE) "最后一段路了。" else "小人正从${robotEra.label}走向${robotEra.next?.label}。"
    level == ORCHARD && !planted && vault == null && rooms.none { it.fruit.exists } ->
        "树和金果一起消失了。再轻捏树苗，就能种回去。"
    level == ORCHARD && planted && vault != null ->
        "紫箱里的金果不随过去改变。看看昨天的树苗。"
    level == ORCHARD && !learned && vault == null ->
        "送小人走到明天。捏住拖动，紫箱能把一件物品带到另一天。"
    level == ORCHARD && vault != null -> "箱里的物品不随过去改变。捏住拖动，或轻捏物品再捏落点。"
    level == ORCHARD && planted && robotEra != PAST -> "横枝卡住了门。昨天的树苗还很小，拔苗会改变金果。"
    level == LIGHT -> "轻捏转向，拖动换位。沿着光束找断点。"
    level == GEAR && robotEra == PRESENT && this[PRESENT].jug.site == LOAD && !this[PRESENT].jug.wet ->
        "篮子动了一下，又升了回去。"
    level == GEAR && robotEra == PRESENT && this[PRESENT].jug.wet && this[PRESENT].jug.site == LOAD &&
        this[PRESENT].cog.site == AXLE -> "绳子拉紧了。棘爪还咬着齿，摇轮锁住了。"
    finale && robotEra == FUTURE -> "灯随升降台上楼了。小人要从楼上右侧走到左侧。"
    vault != null -> "箱里留着${vault.sourceEra.label}的${vault.item.label(vault.id)}。"
    level == SNOW && robotEra == PAST -> "红把手可以轻捏。小人找到落脚处就会出发。"
    else -> level.goal
}

/** These observations are only shown on request. They describe visible causes, not a numbered solution. */
internal fun RelayWorld.clue(): String {
    val day = robotEra
    val room = get(day)
    val stored = vault
    if (stored?.id == JUG && !stored.item.wet) {
        return if (level == GEAR) "空壶很轻，炉边的滴槽里有水吗？" else "壶里是空的。雪化的时候，壶在哪里？"
    }
    if (stored != null && item(stored.id, day).exists) {
        return "同一天放不下两份相同的东西。放回${stored.sourceEra.label}，箱子就空了。"
    }
    return when (level) {
        ORCHARD -> when {
            !planted && stored == null && rooms.none { it.fruit.exists } -> "树消失了。把苗种回去，看看明天。"
            stored?.id == APPLE && planted -> "箱子里的时间停了。现在动树苗会怎么样？"
            planted && day != PAST -> "今天的枝条太粗了。昨天它还只是一棵苗。"
            else -> "门上的绳子绕过了滑轮。什么东西能把另一头的篮子压下去？"
        }
        SNOW -> when {
            room.folded -> "桥板还竖在冰面上，红把手连着铰链。"
            day == PRESENT -> "昨天那一槽雪能流向两边。满壶以后，水会溢到哪儿？"
            else -> floodClue()
        }
        GEAR -> when {
            day == FUTURE -> "升降台已经到顶。是谁咬住轮齿，不让它落下？"
            !thawed -> "冰里有一圈铜齿，三天里只有一座炉子还在烧。"
            day == PRESENT && room.cog.site == AXLE -> "昨天的摇轮被棘爪锁住了。怎样让右边的绳轮单独转动？"
            day == PAST && room.cog.site != AXLE -> "两只轮子隔得太远，中间的轴露在外面。"
            day == PAST -> "摇柄和升降台的轮齿接上了。"
            else -> "空壶不够重。炉边的水放到第二天就干了，哪里能让时间停下？"
        }
        LIGHT -> when {
            day == PAST -> "沿日轮背后的铜线找门。把镜子移到光线和日轮的交点。"
            !room.glass.exists || !room.brass.exists -> "光要拐两次弯。哪一天有第二面镜子？"
            day == FUTURE && !thawed -> "挡住光的铜闩冻住了，冰的旁边还有一片受光板。"
            else -> "从日轮倒着看，找一条能绕过挡板、只拐两次弯的路。"
        }
        HUB -> when {
            day == PAST -> "昨天的绳篮能抬起闸门。树和壶却在争同一槽雪。"
            day == PRESENT && grown -> "树枝卡进了绞盘。改动雪的去向之前，先想想要留下什么。"
            day == PRESENT && !thawed -> "看看楼上的冰，哪束光能照到它下面的铜板？"
            day == PRESENT && room.cog.site != AXLE -> "楼上松动的齿轮，正好能填上今天绞盘的缺口。"
            day == PRESENT -> "升降台比空篮重。雪融成的水在哪里？"
            !room.water -> floodClue()
            else -> "灯随升降台上楼。让横着进来的光，落在连着左侧吊桥的日轮上。"
        }
    }
}

private fun RelayWorld.floodClue(): String = when {
    get(FUTURE).fruit.site == DRAIN -> if (vault?.id==JUG && vault.item.wet)
        "井口没有漏水了。时间停在箱里的那壶水上。" else "明天的壶空了。能不能让水跳过这一夜？"
    vault?.id == APPLE -> "圆孔会漏水。箱子里那件东西是什么形状？"
    rooms.none { it.fruit.exists } -> "想找一个圆塞子。昨天的雪流到树根时，明天的树上有什么？"
    finale && get(PAST).fruit.site == BASKET ->
        "井底有个圆孔。楼下绳篮里的东西，小人还需要吗？"
    else -> "井底的塞子融掉了。有没有一个不会化的圆东西？"
}

internal fun RelayWorld.describe(id: Piece, day: Era): String {
    val obj = item(id, day)
    val name = obj.label(id)
    return when {
        id.mirror -> "${day.label} · $name　轻捏转向，长捏选中或拖动"
        id.switch -> "${day.label} · $name　轻捏或拨动"
        id == SEED && planted -> "昨天 · 树苗　轻捏或拉出花盆即可拔起"
        id == SEED -> "昨天 · 树苗　轻捏种回花盆"
        finale && obj.frozen -> "冰把齿轮冻在了铜板上"
        else -> "${day.label} · $name　捏住拖动"
    }
}
