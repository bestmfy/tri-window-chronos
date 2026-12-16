package com.spaceapp.triwindowchronos

/** Only teach the first gesture. Let the player discover what else carries across days. */
internal val RelayWorld.teachBridge: Boolean
    get() = level == RelayLevel.BRIDGE && !won && vault == null &&
        placement(RelayPropId.PLANK, Era.PAST).location == RelaySlot.FLOOR &&
        robotEra == Era.PAST

internal val RelayWorld.clearPath: Boolean
    get() = Era.entries.drop(robotEra.ordinal).all { isDayOpen(it) }

internal fun RelayWorld.guideLine(activeEra: Era): String = when {
    won -> "小人走出了明天。"
    clearPath -> "门开了。陪它走完最后几步。"
    teachBridge && activeEra != Era.PAST -> "轻捏左边的小屋，回到昨天。"
    teachBridge -> "捏住蓝圈里的木板，拖到河上的绿圈，松开。"
    vault != null -> "轻捏小屋切换日期，再把宝物从保管箱拖进屋里。"
    level == RelayLevel.BRIDGE && !isGateOpen(RelayGate.TREE, Era.FUTURE) ->
        "明天的树挡住了门。它昨天是什么样子？"
    level == RelayLevel.KETTLE && isDayOpen(Era.PAST) ->
        "前方是时空保管箱。放进去的东西，过多久也不会变。"
    level == RelayLevel.TREE -> "轻捏一间小屋，看看同一株植物在三天里的变化。"
    level == RelayLevel.KEY && thawMs > 0L -> "再等一会儿，冰正在融化。"
    else -> "发条小人在「${robotEra.label}」。轻捏小屋切换日期。"
}

internal fun RelayHint.instruction(activeEra: Era): String {
    val day = when (val action = command) {
        is RelayCommand.MoveProp -> action.era
        is RelayCommand.StoreInVault -> action.era
        is RelayCommand.PourWater -> action.era
        is RelayCommand.DropFromVault -> action.era
        null -> era
    }
    return if (day == null || day == activeEra) label else "轻捏「${day.label}」的小屋，再试试这一步。"
}
