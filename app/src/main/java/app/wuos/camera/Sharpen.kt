package app.wuos.camera

/**
 * « Netteté »: a 3×3 convolution, one row at a time (only three rows of the
 * picture in memory, never a second copy of it). Weight [k] above 0 sharpens
 * (centre 1+4k, its four neighbours −k), below 0 softens. Pure (tested).
 */
object Sharpen {
    /** Row [cur] convolved with the rows above ([prev]) and below ([next]) into [out]; alpha kept. */
    fun row(prev: IntArray, cur: IntArray, next: IntArray, out: IntArray, w: Int, k: Float) {
        val centre = 1f + 4f * k
        for (x in 0 until w) {
            val c = cur[x]
            val l = cur[if (x > 0) x - 1 else 0]
            val r = cur[if (x < w - 1) x + 1 else w - 1]
            val u = prev[x]; val d = next[x]
            fun ch(shift: Int): Int {
                val v = centre * ((c shr shift) and 0xFF) - k * (((l shr shift) and 0xFF) + ((r shr shift) and 0xFF) + ((u shr shift) and 0xFF) + ((d shr shift) and 0xFF))
                return (v + 0.5f).toInt().coerceIn(0, 255)
            }
            out[x] = (c and -0x1000000) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }

    /**
     * The whole picture through [row], [h] rows of [w] read by [read] (row y into the array)
     * and written back by [write]: rows are written only once the next one has been read.
     */
    fun image(w: Int, h: Int, k: Float, read: (Int, IntArray) -> Unit, write: (Int, IntArray) -> Unit) {
        if (k == 0f || w < 3 || h < 3) return
        var prev = IntArray(w); var cur = IntArray(w); var next = IntArray(w)
        val out = IntArray(w)
        read(0, cur)
        cur.copyInto(prev)
        for (y in 0 until h) {
            if (y + 1 < h) read(y + 1, next) else cur.copyInto(next)
            row(prev, cur, next, out, w, k)
            write(y, out)
            val t = prev; prev = cur; cur = next; next = t
        }
    }
}
