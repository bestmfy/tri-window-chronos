package com.spaceapp.triwindowchronos

import java.security.MessageDigest

/** One-byte stable wire format shared with the independent model. The digest covers the state,
 * day gates and every accepted labelled transition. The traversal order does not affect it. */
internal class RulesFingerprint(private val label: String) {
    private val rows = mutableListOf<String>()
    private var count = 0

    fun add(from: String, result: String, moves: List<String>) {
        check(moves.size<256)
        count += moves.size
        rows.add(buildString {
            append(from)
            append(result)
            append(moves.size.toChar())
            for (m in moves.sorted()) append(m)
        })
    }

    fun report() {
        val digest = MessageDigest.getInstance("SHA-256")
        rows.sort()
        for (record in rows) digest.update(record.toByteArray(Charsets.ISO_8859_1))
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        println("RULES $label ${rows.size} $count $hash")
    }

    companion object {
        fun octets(vararg values: Int) = String(CharArray(values.size) { values[it].toChar() })
        fun item(obj: Item): Int = obj.site.ordinal*5+obj.form.ordinal
        private fun flags(vararg bits: Boolean) =
            bits.foldIndexed(0) { i,acc,value -> if (value) acc or (1 shl i) else acc }

        fun command(c: RelayCommand) = octets(c.era.ordinal,c.id.ordinal,c.target.ordinal,if (c.unbox) 1 else 0)
        fun key(w: RelayWorld) = buildString(23) {
            append((if (w.won) 3 else w.robotEra.ordinal).toChar())
            append(flags(w.planted,w.diverted,w.wound,w.lowered,w.thawed).toChar())
            val v = w.vault
            append((v?.id?.ordinal ?: 0).toChar())
            append((if (v==null) 0 else item(v.item)).toChar())
            append((v?.sourceEra?.ordinal ?: 0).toChar())
            for (r in w.rooms) {
                append(item(r.fruit).toChar())
                append(item(r.jug).toChar())
                append(item(r.cog).toChar())
                append(item(r.brass).toChar())
                append(item(r.glass).toChar())
                append(flags(r.folded,r.water).toChar())
            }
        }
        fun gates(w: RelayWorld) = octets(flags(w.isDayOpen(Era.PAST),w.isDayOpen(Era.PRESENT),w.isDayOpen(Era.FUTURE)))
    }
}
