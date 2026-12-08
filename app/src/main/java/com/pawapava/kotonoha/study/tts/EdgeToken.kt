package com.pawapava.kotonoha.study.tts

/**
 * Sec-MS-GEC v2 token of the Edge read aloud service, ported from edge-tts (drm.py) through the iOS app.
 * It is SHA-256 over a hidden 57 byte prefix plus the time salt, joined with a CS64 checksum.
 * All words are 32 bit values kept in Longs; products wrap like Swift's &* and are masked afterwards.
 */
object EdgeToken {
    private const val MASK = 0xFFFF_FFFFL
    private val initial = longArrayOf(0x6A09E667, 0xBB67AE85, 0x3C6EF372, 0xA54FF53A, 0x510E527F, 0x9B05688C, 0x1F83D9AB, 0x5BE0CD19)
    private val hiddenState = longArrayOf(0xFD9FBEA2, 0x91243CE7, 0xBE499094, 0xCD2E1E0A, 0x6C006F49, 0x04BD35AB, 0xFEB0A7E4, 0x03EFFBD2)
    private val hiddenSchedule = longArrayOf(
        0xEB24BF9E, 0x1558691F, 0xA0C09EE2, 0x0CFA32BA, 0xA622EE8C, 0xD1DD9491, 0xC0DD25A0,
        0xF9E70AB6, 0xF0C31573, 0x7058CE4E, 0x7188E606, 0x00E5AB33, 0xD258B060, 0x72766564,
    )
    private val k = longArrayOf(
        0x428A2F98, 0x71374491, 0xB5C0FBCF, 0xE9B5DBA5, 0x3956C25B, 0x59F111F1, 0x923F82A4, 0xAB1C5ED5, 0xD807AA98, 0x12835B01,
        0x243185BE, 0x550C7DC3, 0x72BE5D74, 0x80DEB1FE, 0x9BDC06A7, 0xC19BF174, 0xE49B69C1, 0xEFBE4786, 0x0FC19DC6, 0x240CA1CC,
        0x2DE92C6F, 0x4A7484AA, 0x5CB0A9DC, 0x76F988DA, 0x983E5152, 0xA831C66D, 0xB00327C8, 0xBF597FC7, 0xC6E00BF3, 0xD5A79147,
        0x06CA6351, 0x14292967, 0x27B70A85, 0x2E1B2138, 0x4D2C6DFC, 0x53380D13, 0x650A7354, 0x766A0ABB, 0x81C2C92E, 0x92722C85,
        0xA2BFE8A1, 0xA81A664B, 0xC24B8B70, 0xC76C51A3, 0xD192E819, 0xD6990624, 0xF40E3585, 0x106AA070, 0x19A4C116, 0x1E376C08,
        0x2748774C, 0x34B0BCB5, 0x391C0CB3, 0x4ED8AA4A, 0x5B9CCA4F, 0x682E6FF3, 0x748F82EE, 0x78A5636F, 0x84C87814, 0x8CC70208,
        0x90BEFFFA, 0xA4506CEB, 0xBEF9A3F7, 0xC67178F2,
    )
    private const val ADJUSTMENT = 0xC9DC06A7L
    private const val SIGMA0_ADJUSTMENT = 0x059C0B80L
    private const val SIGMA1_ADJUSTMENT = 0x000B92C0L
    private val cs64Coefficients = arrayOf(
        0xE82E91B1L to 0xB32700D0L, 0x44DE24C6L to 0x88DFF51DL, 0x3BEB65BCL to 0x29514038L, 0xC89C5933L to 0xB328CBDFL,
        0x8D1EC211L to 0xD405B4D5L, 0x314EF5D5L to 0x26E55F3CL, 0xE92491B1L to 0x607801C6L, 0xF0A5B9D5L to 0x82B2C1FBL,
        0x06064CF3L to 0xFA51A3DAL, 0xDA79FA60L to 0x207CC464L, 0xBED20560L to 0x3C3C74F3L, 0x89F9C9F8L to 0xD2D14B61L,
        0x35FA38C6L to 0xBB04A2C1L, 0xCB49E3C6L to 0xC5626167L,
    )
    private const val CS64_FACTOR = 0x82893933L
    private const val CS64_ADJUSTMENT0 = 0xF2F90B1AL
    private const val CS64_ADJUSTMENT1 = 0x0B1A0000L

    private fun rotr(x: Long, n: Int): Long = ((x ushr n) or (x shl (32 - n))) and MASK
    private fun rol16(v: Long): Long {
        val x = v and MASK
        return ((x shl 16) or (x ushr 16)) and MASK
    }
    private fun sigma0(x: Long) = (rotr(x, 7) xor rotr(x, 18) xor (x ushr 3)) and MASK
    private fun sigma1(x: Long) = (rotr(x, 17) xor rotr(x, 19) xor (x ushr 10)) and MASK

    private fun rounds(state: LongArray, w: List<Long>, first: Int): LongArray {
        var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
        var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
        for (i in first until 64) {
            val kc = if (first == 14 && i == 14) ADJUSTMENT else k[i]
            val s1 = rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)
            val ch = g xor (e and (f xor g))
            val t1 = (h + s1 + ch + kc + w[i]) and MASK
            val s0 = rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)
            val maj = (a and b) or (c and (a or b))
            val t2 = (s0 + maj) and MASK
            h = g; g = f; f = e; e = (d + t1) and MASK; d = c; c = b; b = a; a = (t1 + t2) and MASK
        }
        return longArrayOf(a, b, c, d, e, f, g, h)
    }

    private fun expand(w: MutableList<Long>, first: Int) {
        for (i in first until 64) {
            w.add((sigma1(w[i - 2]) + w[i - 7] + sigma0(w[i - 15]) + w[i - 16]) and MASK)
        }
    }

    private fun be(bytes: ByteArray, from: Int, to: Int): Long {
        var v = 0L
        for (i in from until to) v = (v shl 8) or (bytes[i].toLong() and 0xFF)
        return v
    }

    private fun initState(head: ByteArray): LongArray {
        val w = MutableList(14) { 0L }
        w.add(be(head, 0, 3))
        w.add(be(head, 3, 7))
        for (i in 16 until 30) {
            var v = hiddenSchedule[i - 16]
            if (i - 2 >= 14) v += if (i == 16) (sigma1(w[i - 2]) xor SIGMA1_ADJUSTMENT) else sigma1(w[i - 2])
            if (i - 7 >= 14) v += w[i - 7]
            if (i - 15 >= 14) v += if (i == 29) (sigma0(w[i - 15]) xor SIGMA0_ADJUSTMENT) else sigma0(w[i - 15])
            w.add(v and MASK)
        }
        w.add((sigma1(w[28]) + w[23] + sigma0(w[15]) + w[14] + ADJUSTMENT - k[14]) and MASK)
        expand(w, 31)
        val working = rounds(hiddenState, w, 14)
        return LongArray(8) { (initial[it] + working[it]) and MASK }
    }

    private fun digest(data: ByteArray): ByteArray {
        val length = 57 + data.size
        val padded = ArrayList<Byte>()
        for (i in 7 until data.size) padded.add(data[i])
        padded.add(0x80.toByte())
        repeat((((55 - length) % 64) + 64) % 64) { padded.add(0) }
        val bits = (length * 8).toLong()
        for (s in 56 downTo 0 step 8) padded.add(((bits ushr s) and 0xFF).toByte())
        val bytes = padded.toByteArray()
        var state = initState(data.copyOfRange(0, 7))
        var offset = 0
        while (offset < bytes.size) {
            val w = MutableList(16) { be(bytes, offset + it * 4, offset + it * 4 + 4) }
            expand(w, 16)
            val working = rounds(state, w, 0)
            state = LongArray(8) { (state[it] + working[it]) and MASK }
            offset += 64
        }
        val out = ByteArray(32)
        for ((i, v) in state.withIndex()) {
            for ((j, s) in (24 downTo 0 step 8).withIndex()) out[i * 4 + j] = ((v ushr s) and 0xFF).toByte()
        }
        return out
    }

    private fun le32(b: ByteArray, i: Int): Long =
        (b[i].toLong() and 0xFF) or ((b[i + 1].toLong() and 0xFF) shl 8) or
            ((b[i + 2].toLong() and 0xFF) shl 16) or ((b[i + 3].toLong() and 0xFF) shl 24)

    private fun cs64(data: ByteArray, digest: ByteArray): Pair<Long, Long> {
        val keyA = le32(digest, 0) or 1
        val keyB = le32(digest, 4) or 1
        val factors = longArrayOf((keyA * CS64_FACTOR) and MASK, (keyB * CS64_FACTOR) and MASK)
        val terms = cs64Coefficients.mapIndexed { i, c -> (c.first * factors[i % 2]) and MASK }.toMutableList()
        val offsets = cs64Coefficients.map { it.second }.toMutableList()
        val bytes = ArrayList<Byte>()
        bytes.add(0)
        for (b in data) bytes.add(b)
        while (bytes.size % 4 != 0) bytes.add(0)
        val arr = bytes.toByteArray()
        val words = ArrayList<Long>()
        for (i in arr.indices step 4) words.add(le32(arr, i))
        if (words.size % 2 == 1) words.add(0)
        for ((i, word) in words.withIndex()) {
            var term = word * (if (i % 2 == 0) keyA else keyB)
            var off = rol16(word) * (if (i % 2 == 0) 0xEF0569FBL else 0xC31713DBL)
            if (i == 0) {
                term += CS64_ADJUSTMENT0 * factors[0]
                off += CS64_ADJUSTMENT1
            }
            terms.add(term and MASK)
            offsets.add(off and MASK)
        }
        var swapAcc = 0L
        var swapLast = 0L
        var state = 0L
        var acc = 0L
        var i = 0
        while (i < terms.size) {
            val x = terms[i]
            val y = terms[i + 1]
            var t = rol16((offsets[i] + x) and MASK)
            var q = (t * 0x76F50F34L) and MASK
            swapAcc += (rol16(q) * 0xC3EFEA97L + q) and MASK
            t = rol16((offsets[i + 1] + y) and MASK)
            q = (t * 0x1881CE3CL) and MASK
            swapLast = (rol16(q) * 0x35BD1EC9L + q) and MASK
            swapAcc = (swapAcc + swapLast) and MASK
            state = (state * keyA + x) and MASK
            state = (rol16(state) * 0xCF98B111L) and MASK
            state = (rol16(state) * 0x87085B9FL) and MASK
            state = (rol16(state) * 0x12CEB96DL) and MASK
            state = (rol16(state) * 0x257E1D83L) and MASK
            acc += state
            t = (state * keyB + y) and MASK
            t = (rol16(t) * 0xA27416F5L) and MASK
            t = (rol16(t) * 0xD38396FFL) and MASK
            state = (rol16((rol16(t) * 0x7C932B89L) and MASK) * 0xBFA49F69L) and MASK
            acc = (acc + state) and MASK
            i += 2
        }
        return (swapLast xor state) to (swapAcc xor acc)
    }

    fun make(unixSeconds: Long, clientToken: String): String {
        var ticks = unixSeconds + 11_644_473_600L
        ticks -= ticks % 300
        val salt = ((ticks * 10_000_000L).toString() + clientToken).toByteArray(Charsets.UTF_8)
        val d = digest(salt)
        val (lo, hi) = cs64(salt, d)
        val cs = ByteArray(8)
        for ((n, v) in listOf(lo, hi).withIndex()) {
            for ((j, s) in (0..24 step 8).withIndex()) cs[n * 4 + j] = ((v ushr s) and 0xFF).toByte()
        }
        fun hex(b: ByteArray) = b.joinToString("") { "%02X".format(it.toInt() and 0xFF) }
        return hex(cs) + "-" + hex(d)
    }
}
