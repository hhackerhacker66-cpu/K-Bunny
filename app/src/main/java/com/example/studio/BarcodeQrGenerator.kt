package com.example.studio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin native QR Code (ISO/IEC 18004 Version 2-L / 3-L with GF(256) Reed-Solomon ECC)
 * and Code 128B Barcode (ISO/IEC 15417) bitmap generators — 100% offline, zero external SDKs.
 */
object BarcodeQrGenerator {

    // Code 128B patterns (index 0..106)
    private val CODE128_PATTERNS = arrayOf(
        "212222","222122","222221","121223","121322","131222","122213","122312","132212","221213",
        "221312","231212","112232","122132","122231","113222","123122","123221","223211","221132",
        "221231","213212","223112","312131","311222","321122","321221","312212","322112","322211",
        "212123","212321","232121","111323","131123","131321","112313","132113","132311","211313",
        "231113","231311","112133","112331","132131","113123","113321","133121","313121","211331",
        "231131","213113","213311","213131","311123","311321","331121","312113","312311","332111",
        "314111","221411","431111","111224","111422","121124","121421","141122","141221","112214",
        "112412","122114","122411","142112","142211","241211","221114","413111","241112","134111",
        "111242","121142","121241","114212","124112","124211","411212","421112","421211","212141",
        "214121","412121","111143","111341","131141","114113","114311","411113","411311","113141",
        "114131","311141","411131","211412","211214","211232","2331112"
    )

    fun generateCode128Bitmap(content: String, width: Int = 480, height: Int = 110): Bitmap {
        val clean = content.ifBlank { "GOPI-0001" }.filter { it.code in 32..126 }.take(28)
        val codes = mutableListOf(104) // Start Code B
        var checksum = 104
        clean.forEachIndexed { idx, ch ->
            val v = ch.code - 32
            codes.add(v)
            checksum += v * (idx + 1)
        }
        codes.add(checksum % 103)
        codes.add(106) // Stop pattern

        val modules = StringBuilder()
        codes.forEach { code ->
            val pat = CODE128_PATTERNS[code]
            pat.forEachIndexed { i, digit ->
                val isBar = (i % 2 == 0)
                repeat(digit.digitToInt()) { modules.append(if (isBar) '1' else '0') }
            }
        }

        val quiet = 10
        val totalModules = modules.length + quiet * 2
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        val modW = width.toFloat() / totalModules
        for (i in modules.indices) {
            if (modules[i] == '1') {
                val left = (quiet + i) * modW
                canvas.drawRect(left, 6f, left + modW + 0.4f, height - 6f, paint)
            }
        }
        return bmp
    }

    /**
     * Generates a scannable ISO/IEC 18004 QR Code (Version 3-L, 29×29 modules, up to 53 UTF-8 bytes)
     * with standard finder patterns, alignment pattern, Reed-Solomon ECC, and mask 0.
     */
    fun generateQrCodeBitmap(content: String, sizePx: Int = 280): Bitmap {
        val dataBytes = content.ifBlank { "GOPI PRINT" }.toByteArray(StandardCharsets.UTF_8).take(53)
        val size = 29 // Version 3
        val dataCapacity = 55 // Version 3-L data codewords
        val eccCount = 15     // Version 3-L ECC codewords

        // Encode byte mode bitstream
        val bits = mutableListOf<Int>()
        fun pushBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add((value ushr i) and 1)
        }
        pushBits(0b0100, 4) // Byte mode
        pushBits(dataBytes.size, 8)
        dataBytes.forEach { b -> pushBits(b.toInt() and 0xFF, 8) }
        repeat(minOf(4, dataCapacity * 8 - bits.size)) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)

        val codewords = MutableList(dataCapacity) { 0 }
        val byteLen = bits.size / 8
        for (i in 0 until byteLen) {
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            codewords[i] = v
        }
        var padIdx = 0
        val padBytes = intArrayOf(0xEC, 0x11)
        for (i in byteLen until dataCapacity) {
            codewords[i] = padBytes[padIdx++ % 2]
        }

        val ecc = computeReedSolomon(codewords.toIntArray(), eccCount)
        val allCodewords = codewords + ecc.toList()

        val matrix = Array(size) { IntArray(size) { -1 } } // -1 unset, 0 white, 1 black
        val isFunction = Array(size) { BooleanArray(size) }

        fun setFunc(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                matrix[y][x] = if (dark) 1 else 0
                isFunction[y][x] = true
            }
        }

        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val xx = cx + dx
                    val yy = cy + dy
                    if (xx in 0 until size && yy in 0 until size) {
                        val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        setFunc(xx, yy, dist != 2 && dist != 4)
                    }
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        // Version 3 alignment pattern at (22, 22)
        for (dy in -2..2) {
            for (dx in -2..2) {
                val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                setFunc(22 + dx, 22 + dy, dist != 1)
            }
        }

        // Timing patterns
        for (i in 0 until size) {
            if (!isFunction[6][i]) setFunc(i, 6, i % 2 == 0)
            if (!isFunction[i][6]) setFunc(6, i, i % 2 == 0)
        }
        // Dark module
        setFunc(8, size - 8, true)

        // Reserve format info bits (EC Level L = 01, Mask 0 = 000 -> 15-bit format word 0x77C4)
        val formatBits = 0x77C4
        for (i in 0..5) {
            val bit = ((formatBits ushr (14 - i)) and 1) == 1
            setFunc(8, i, bit)
            setFunc(size - 1 - i, 8, bit)
        }
        setFunc(8, 7, ((formatBits ushr 8) and 1) == 1)
        setFunc(8, 8, ((formatBits ushr 7) and 1) == 1)
        setFunc(7, 8, ((formatBits ushr 6) and 1) == 1)
        for (i in 0..5) {
            val bit = ((formatBits ushr i) and 1) == 1
            setFunc(i, 8, bit)
            setFunc(8, size - 1 - i, bit)
        }
        setFunc(size - 7, 8, ((formatBits ushr 8) and 1) == 1)
        setFunc(size - 8, 8, ((formatBits ushr 7) and 1) == 1)
        setFunc(8, size - 7, ((formatBits ushr 6) and 1) == 1)

        // Place data bits zig-zag with Mask 0 ((x + y) % 2 == 0)
        var bitIndex = 0
        val totalBits = allCodewords.size * 8
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right--
            for (vert in 0 until size) {
                val upward = ((right + 1) and 2) == 0
                val y = if (upward) size - 1 - vert else vert
                for (j in 0..1) {
                    val x = right - j
                    if (!isFunction[y][x]) {
                        val rawBit = if (bitIndex < totalBits) {
                            ((allCodewords[bitIndex / 8] ushr (7 - (bitIndex % 8))) and 1) == 1
                        } else {
                            false
                        }
                        bitIndex++
                        val masked = if ((x + y) % 2 == 0) !rawBit else rawBit
                        matrix[y][x] = if (masked) 1 else 0
                    }
                }
            }
            right -= 2
        }

        val quiet = 2
        val total = size + quiet * 2
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        val cell = sizePx.toFloat() / total
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (matrix[y][x] == 1) {
                    val left = (x + quiet) * cell
                    val top = (y + quiet) * cell
                    canvas.drawRect(left, top, left + cell + 0.5f, top + cell + 0.5f, paint)
                }
            }
        }
        return bmp
    }

    private fun computeReedSolomon(data: IntArray, degree: Int): IntArray {
        val gen = IntArray(degree + 1)
        gen[0] = 1
        var root = 1
        for (i in 0 until degree) {
            for (j in i + 1 downTo 1) {
                gen[j] = gen[j - 1] xor gfMul(gen[j], root)
            }
            gen[0] = gfMul(gen[0], root)
            root = gfMul(root, 2)
        }
        val rem = IntArray(degree)
        for (b in data) {
            val factor = b xor rem[0]
            System.arraycopy(rem, 1, rem, 0, degree - 1)
            rem[degree - 1] = 0
            for (i in 0 until degree) {
                rem[i] = rem[i] xor gfMul(gen[degree - 1 - i], factor)
            }
        }
        return rem
    }

    private fun gfMul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var r = 0
        while (y > 0) {
            if ((y and 1) != 0) r = r xor x
            val hi = x and 0x80
            x = (x shl 1) and 0xFF
            if (hi != 0) x = x xor 0x1D
            y = y ushr 1
        }
        return r
    }
}
