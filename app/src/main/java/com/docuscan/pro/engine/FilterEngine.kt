package com.docuscan.pro.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class ScanFilter(val label: String) {
    ORIGINAL("Asli"),
    ULTRA_CLEAR("Jernih Ultra"),
    HD_PRINT("Teks HD (Cetak)"),
    ERASE_HANDWRITING("Hapus Coretan"),
    SHADOW_REMOVE("Hapus Bayangan"),
    VIVID_COLOR("Warna Tajam"),
    LIGHTEN("Cerahkan"),
    GRAYSCALE("Abu-abu"),
    BW_DOCS("Hitam Putih"),
    ECO("Hemat Tinta")
}

object FilterEngine {

    fun applyFilterAndAdjustments(
        source: Bitmap,
        filter: ScanFilter,
        brightness: Float = 0f,
        contrast: Float = 1f,
        saturation: Float = 1f,
        rotationDegrees: Int = 0,
        autoDeskew: Boolean = false
    ): Bitmap {
        var working = if (rotationDegrees % 360 != 0) {
            val m = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        // Auto-straighten tilted documents when requested or in HD_PRINT mode
        if (autoDeskew || filter == ScanFilter.HD_PRINT) {
            val angle = detectSkewAngle(working)
            if (kotlin.math.abs(angle) >= 0.45f) {
                val straightened = rotateFillWhite(working, -angle)
                working.recycle()
                working = straightened
            }
        }

        // Fast, memory-lean pixel-level clean-room filters
        when (filter) {
            ScanFilter.ULTRA_CLEAR -> applyUltraClearFast(working)
            ScanFilter.HD_PRINT -> applyHdPrintReconstruction(working)
            ScanFilter.ERASE_HANDWRITING -> applyEraseHandwritingFast(working)
            ScanFilter.SHADOW_REMOVE -> applyShadowRemovalFast(working)
            ScanFilter.BW_DOCS -> applyAdaptiveBinarizationFast(working)
            else -> Unit
        }

        val needsColorMatrix = filter in setOf(
            ScanFilter.VIVID_COLOR,
            ScanFilter.LIGHTEN,
            ScanFilter.GRAYSCALE,
            ScanFilter.ECO
        ) || brightness != 0f || contrast != 1f || saturation != 1f

        if (!needsColorMatrix) {
            return working
        }

        val out = Bitmap.createBitmap(working.width, working.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val cm = ColorMatrix()

        when (filter) {
            ScanFilter.VIVID_COLOR -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(1.35f) })
                cm.postConcat(contrastBrightnessMatrix(1.28f, 16f))
            }
            ScanFilter.LIGHTEN -> cm.postConcat(contrastBrightnessMatrix(1.10f, 32f))
            ScanFilter.GRAYSCALE -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
                cm.postConcat(contrastBrightnessMatrix(1.22f, 10f))
            }
            ScanFilter.ECO -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.35f) })
                cm.postConcat(contrastBrightnessMatrix(1.18f, 26f))
            }
            else -> Unit
        }

        if (saturation != 1f && filter != ScanFilter.GRAYSCALE && filter != ScanFilter.BW_DOCS && filter != ScanFilter.HD_PRINT) {
            cm.postConcat(ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2f)) })
        }
        if (contrast != 1f || brightness != 0f) {
            cm.postConcat(
                contrastBrightnessMatrix(
                    contrast.coerceIn(0.4f, 2.2f),
                    brightness.coerceIn(-100f, 100f)
                )
            )
        }

        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(working, 0f, 0f, paint)
        working.recycle()
        return out
    }

    private fun contrastBrightnessMatrix(c: Float, b: Float): ColorMatrix {
        val t = (-0.5f * c + 0.5f) * 255f + b
        return ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, t,
                0f, c, 0f, 0f, t,
                0f, 0f, c, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    /**
     * Fast Projection-Profile Auto-Deskew detector (~25-40ms on mobile CPUs).
     * Tests candidate angles in [-9..+9] degrees and finds the angle that maximizes
     * horizontal text-line projection variance.
     */
    fun detectSkewAngle(source: Bitmap): Float {
        val maxDim = 280
        val scale = min(maxDim.toFloat() / source.width, maxDim.toFloat() / source.height).coerceAtMost(1f)
        val sw = (source.width * scale).roundToInt().coerceAtLeast(64)
        val sh = (source.height * scale).roundToInt().coerceAtLeast(64)
        val small = Bitmap.createScaledBitmap(source, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        small.recycle()

        // Compute luminance & vertical edge/ink points (skip border margins)
        val marginX = sw / 12
        val marginY = sh / 12
        val gray = IntArray(sw * sh)
        var sumGray = 0L
        for (i in px.indices) {
            val p = px[i]
            val g = (((p ushr 16) and 0xFF) * 77 + ((p ushr 8) and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8
            gray[i] = g
            sumGray += g
        }
        val meanGray = (sumGray / px.size).toInt()
        val inkThreshold = (meanGray - 28).coerceIn(45, 195)

        // Collect compact list of dark text pixel coordinates (subsampled every 2px for ultra speed)
        val inkX = IntArray((sw * sh) / 4)
        val inkY = IntArray((sw * sh) / 4)
        var inkCount = 0
        val cx = sw * 0.5f
        val cy = sh * 0.5f

        var y = marginY
        while (y < sh - marginY) {
            val row = y * sw
            var x = marginX
            while (x < sw - marginX) {
                if (gray[row + x] < inkThreshold && inkCount < inkX.size) {
                    inkX[inkCount] = x
                    inkY[inkCount] = y
                    inkCount++
                }
                x += 2
            }
            y += 2
        }

        if (inkCount < 80) return 0f

        val bins = IntArray(sh + 40)
        fun scoreAngle(deg: Float): Double {
            bins.fill(0)
            val rad = Math.toRadians(deg.toDouble())
            val s = sin(rad).toFloat()
            val c = cos(rad).toFloat()
            val offset = 20
            for (i in 0 until inkCount) {
                val dx = inkX[i] - cx
                val dy = inkY[i] - cy
                val ry = (dy * c - dx * s + cy).toInt() + offset
                if (ry in bins.indices) bins[ry]++
            }
            // Sum of squared row differences rewards crisp alternating text lines & white gaps
            var energy = 0.0
            for (i in 1 until bins.size) {
                val d = (bins[i] - bins[i - 1]).toDouble()
                energy += d * d
            }
            return energy
        }

        // Coarse search: -18° to +18° step 1.5°
        var bestAngle = 0f
        var bestScore = scoreAngle(0f)
        var deg = -18f
        while (deg <= 18f) {
            val sc = scoreAngle(deg)
            if (sc > bestScore) {
                bestScore = sc
                bestAngle = deg
            }
            deg += 1.5f
        }

        // Fine search around bestAngle: ±1.5° step 0.25°
        var fine = bestAngle - 1.5f
        val fineEnd = bestAngle + 1.5f
        while (fine <= fineEnd) {
            val sc = scoreAngle(fine)
            if (sc > bestScore) {
                bestScore = sc
                bestAngle = fine
            }
            fine += 0.25f
        }

        return bestAngle
    }

    private fun rotateFillWhite(source: Bitmap, degrees: Float): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val m = Matrix().apply {
            postRotate(degrees, source.width / 2f, source.height / 2f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, m, paint)
        return out
    }

    /**
     * Ultra-fast, low-RAM "Jernih Ultra" pipeline:
     * - Estimates lighting map on a tiny ~128px grid (zero full-size bgBitmap allocation!).
     * - Bilinearly samples the tiny lighting grid on the fly while normalizing RGB channels.
     * - Snaps clean paper smoothly to pure white while boosting ink & stamp colors.
     * - Applies fast in-place 1-pass sharpening.
     */
    private fun applyUltraClearFast(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val bg = buildTinyLightingMap(bitmap)
        val bgW = bg.w
        val bgH = bg.h
        val bgR = bg.r
        val bgG = bg.g
        val bgB = bg.b

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val scaleX = (bgW - 1).toFloat() / (w - 1).coerceAtLeast(1)
        val scaleY = (bgH - 1).toFloat() / (h - 1).coerceAtLeast(1)

        // Precompute tone curve LUT (0..255) for zero per-pixel division
        val toneLut = IntArray(256) { v -> (((v - 26) * 255) / 206).coerceIn(0, 255) }

        for (y in 0 until h) {
            val fy = y * scaleY
            val y0 = fy.toInt().coerceIn(0, bgH - 1)
            val y1 = (y0 + 1).coerceAtMost(bgH - 1)
            val wy = fy - y0
            val wyInv = 1f - wy
            val bgRow0 = y0 * bgW
            val bgRow1 = y1 * bgW
            val rowOff = y * w

            for (x in 0 until w) {
                val fx = x * scaleX
                val x0 = fx.toInt().coerceIn(0, bgW - 1)
                val x1 = (x0 + 1).coerceAtMost(bgW - 1)
                val wx = fx - x0
                val wxInv = 1f - wx

                val i00 = bgRow0 + x0
                val i10 = bgRow0 + x1
                val i01 = bgRow1 + x0
                val i11 = bgRow1 + x1

                val w00 = wxInv * wyInv
                val w10 = wx * wyInv
                val w01 = wxInv * wy
                val w11 = wx * wy

                val lr = (bgR[i00] * w00 + bgR[i10] * w10 + bgR[i01] * w01 + bgR[i11] * w11).toInt().coerceAtLeast(36)
                val lg = (bgG[i00] * w00 + bgG[i10] * w10 + bgG[i01] * w01 + bgG[i11] * w11).toInt().coerceAtLeast(36)
                val lb = (bgB[i00] * w00 + bgB[i10] * w10 + bgB[i01] * w01 + bgB[i11] * w11).toInt().coerceAtLeast(36)

                val p = pixels[rowOff + x]
                var r = (((p ushr 16) and 0xFF) * 255 / lr).coerceIn(0, 255)
                var g = (((p ushr 8) and 0xFF) * 255 / lg).coerceIn(0, 255)
                var b = ((p and 0xFF) * 255 / lb).coerceIn(0, 255)

                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                val chroma = maxC - minC
                val luma = (r * 77 + g * 150 + b * 29) ushr 8

                if (luma > 216 && chroma < 28) {
                    pixels[rowOff + x] = -0x1 // 0xFFFFFFFF pure white
                } else {
                    r = toneLut[r]
                    g = toneLut[g]
                    b = toneLut[b]
                    if (chroma >= 24) {
                        val avg = (r + g + b) / 3
                        r = (avg + ((r - avg) * 5) / 4).coerceIn(0, 255)
                        g = (avg + ((g - avg) * 5) / 4).coerceIn(0, 255)
                        b = (avg + ((b - avg) * 5) / 4).coerceIn(0, 255)
                    }
                    pixels[rowOff + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
            }
        }

        // Lightweight row-buffered Unsharp Mask (only 3 rows of extra RAM instead of a full frame!)
        applyLightweightUnsharpInPlace(pixels, w, h)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Clean-room "Teks HD (Cetak)" — laser-printed text reconstruction look:
     * 1. Integral-image local background estimation (O(1) per pixel) removes shadows & paper bleed-through.
     * 2. Smooth anti-aliased sigmoid curve converts ink to crisp jet-black & paper to 100% spotless white
     *    without jagged 1-bit pixelation.
     * 3. Preserves strong colored stamps/signatures (red/blue) while cleaning gray paper noise.
     * 4. Despeckles isolated 1-pixel dust dots in white areas.
     */
    private fun applyHdPrintReconstruction(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val gray = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            gray[i] = (((p ushr 16) and 0xFF) * 77 + ((p ushr 8) and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8
        }

        // Build O(1) integral image
        val stride = w + 1
        val integral = LongArray(stride * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            val yOff = y * w
            val iOff = (y + 1) * stride
            val prevOff = y * stride
            for (x in 0 until w) {
                rowSum += gray[yOff + x]
                integral[iOff + x + 1] = integral[prevOff + x + 1] + rowSum
            }
        }

        // Precompute smooth anti-aliased sigmoid LUT for diff = localMean - pixelGray (-255..255)
        // High diff (darker than paper) -> jet black ink; low diff -> pure white paper
        val sigmoidLut = IntArray(511) { idx ->
            val diff = idx - 255 // positive means darker than local background
            // Transition centered around diff = 19, crisp steep slope = 0.24
            val s = 1.0 / (1.0 + exp(-(diff - 19.0) * 0.24))
            ((1.0 - s) * 255.0).roundToInt().coerceIn(8, 255)
        }

        val radius = (max(w, h) / 42).coerceIn(10, 28)

        for (y in 0 until h) {
            val y1 = (y - radius).coerceAtLeast(0)
            val y2 = (y + radius).coerceAtMost(h - 1)
            val rowOff = y * w
            val iY1 = y1 * stride
            val iY2 = (y2 + 1) * stride

            for (x in 0 until w) {
                val x1 = (x - radius).coerceAtLeast(0)
                val x2 = (x + radius).coerceAtMost(w - 1)
                val cnt = (x2 - x1 + 1) * (y2 - y1 + 1)
                val sum = integral[iY2 + x2 + 1] - integral[iY1 + x2 + 1] -
                    integral[iY2 + x1] + integral[iY1 + x1]
                val localMean = (sum / cnt).toInt()

                val p = pixels[rowOff + x]
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                val chroma = max(r, max(g, b)) - min(r, min(g, b))
                val diff = (localMean - gray[rowOff + x]).coerceIn(-255, 255)

                if (diff < 10 && chroma < 38) {
                    // Spotless white paper
                    pixels[rowOff + x] = -0x1
                } else if (chroma >= 44 && diff >= 12) {
                    // Keep vivid colored stamps / blue signatures crisp against pure white
                    val boostR = ((r * 255) / localMean.coerceAtLeast(60)).coerceIn(0, 255)
                    val boostG = ((g * 255) / localMean.coerceAtLeast(60)).coerceIn(0, 255)
                    val boostB = ((b * 255) / localMean.coerceAtLeast(60)).coerceIn(0, 255)
                    pixels[rowOff + x] = (0xFF shl 24) or (boostR shl 16) or (boostG shl 8) or boostB
                } else {
                    // Smooth, razor-sharp reconstructed ink
                    val v = sigmoidLut[diff + 255]
                    pixels[rowOff + x] = if (v >= 246) -0x1 else (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                }
            }
        }

        // Fast 1-pixel dust despeckle (removes isolated dark specks surrounded by white)
        for (y in 1 until h - 1) {
            val row = y * w
            val up = (y - 1) * w
            val down = (y + 1) * w
            for (x in 1 until w - 1) {
                if (pixels[row + x] != -0x1) {
                    if (pixels[row + x - 1] == -0x1 &&
                        pixels[row + x + 1] == -0x1 &&
                        pixels[up + x] == -0x1 &&
                        pixels[down + x] == -0x1
                    ) {
                        pixels[row + x] = -0x1
                    }
                }
            }
        }

        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun applyShadowRemovalFast(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val bg = buildTinyLightingMap(bitmap)
        val bgW = bg.w
        val bgH = bg.h
        val bgR = bg.r
        val bgG = bg.g
        val bgB = bg.b

        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val scaleX = (bgW - 1).toFloat() / (w - 1).coerceAtLeast(1)
        val scaleY = (bgH - 1).toFloat() / (h - 1).coerceAtLeast(1)

        for (y in 0 until h) {
            val fy = y * scaleY
            val y0 = fy.toInt().coerceIn(0, bgH - 1)
            val y1 = (y0 + 1).coerceAtMost(bgH - 1)
            val wy = fy - y0
            val wyInv = 1f - wy
            val bgRow0 = y0 * bgW
            val bgRow1 = y1 * bgW
            val rowOff = y * w

            for (x in 0 until w) {
                val fx = x * scaleX
                val x0 = fx.toInt().coerceIn(0, bgW - 1)
                val x1 = (x0 + 1).coerceAtMost(bgW - 1)
                val wx = fx - x0
                val wxInv = 1f - wx

                val i00 = bgRow0 + x0
                val i10 = bgRow0 + x1
                val i01 = bgRow1 + x0
                val i11 = bgRow1 + x1
                val w00 = wxInv * wyInv
                val w10 = wx * wyInv
                val w01 = wxInv * wy
                val w11 = wx * wy

                val lr = (bgR[i00] * w00 + bgR[i10] * w10 + bgR[i01] * w01 + bgR[i11] * w11).toInt().coerceAtLeast(48)
                val lg = (bgG[i00] * w00 + bgG[i10] * w10 + bgG[i01] * w01 + bgG[i11] * w11).toInt().coerceAtLeast(48)
                val lb = (bgB[i00] * w00 + bgB[i10] * w10 + bgB[i01] * w01 + bgB[i11] * w11).toInt().coerceAtLeast(48)

                val p = pixels[rowOff + x]
                val r = (((p ushr 16) and 0xFF) * 246 / lr).coerceIn(0, 255)
                val g = (((p ushr 8) and 0xFF) * 246 / lg).coerceIn(0, 255)
                val b = ((p and 0xFF) * 246 / lb).coerceIn(0, 255)
                pixels[rowOff + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private class TinyLightingMap(val w: Int, val h: Int, val r: IntArray, val g: IntArray, val b: IntArray)

    private fun buildTinyLightingMap(source: Bitmap): TinyLightingMap {
        val sw = (source.width / 10).coerceIn(48, 140)
        val sh = (source.height / 10).coerceIn(48, 180)
        val small = Bitmap.createScaledBitmap(source, sw, sh, true)
        val px = IntArray(sw * sh)
        small.getPixels(px, 0, sw, 0, 0, sw, sh)
        small.recycle()

        val size = sw * sh
        val r0 = IntArray(size)
        val g0 = IntArray(size)
        val b0 = IntArray(size)
        for (i in 0 until size) {
            val p = px[i]
            r0[i] = (p ushr 16) and 0xFF
            g0[i] = (p ushr 8) and 0xFF
            b0[i] = p and 0xFF
        }

        val r1 = IntArray(size)
        val g1 = IntArray(size)
        val b1 = IntArray(size)
        val rad = (max(sw, sh) / 24).coerceIn(3, 7)

        // Separable morphological dilation (max filter)
        for (y in 0 until sh) {
            val row = y * sw
            for (x in 0 until sw) {
                var mr = 0; var mg = 0; var mb = 0
                val x1 = (x - rad).coerceAtLeast(0)
                val x2 = (x + rad).coerceAtMost(sw - 1)
                for (kx in x1..x2) {
                    val idx = row + kx
                    if (r0[idx] > mr) mr = r0[idx]
                    if (g0[idx] > mg) mg = g0[idx]
                    if (b0[idx] > mb) mb = b0[idx]
                }
                r1[row + x] = mr; g1[row + x] = mg; b1[row + x] = mb
            }
        }
        for (y in 0 until sh) {
            val y1 = (y - rad).coerceAtLeast(0)
            val y2 = (y + rad).coerceAtMost(sh - 1)
            val row = y * sw
            for (x in 0 until sw) {
                var mr = 0; var mg = 0; var mb = 0
                for (ky in y1..y2) {
                    val idx = ky * sw + x
                    if (r1[idx] > mr) mr = r1[idx]
                    if (g1[idx] > mg) mg = g1[idx]
                    if (b1[idx] > mb) mb = b1[idx]
                }
                r0[row + x] = mr; g0[row + x] = mg; b0[row + x] = mb
            }
        }

        // Smooth separable box blur
        val bRad = (rad + 2).coerceAtMost(9)
        for (y in 0 until sh) {
            val row = y * sw
            for (x in 0 until sw) {
                var sr = 0; var sg = 0; var sb = 0
                val x1 = (x - bRad).coerceAtLeast(0)
                val x2 = (x + bRad).coerceAtMost(sw - 1)
                val cnt = x2 - x1 + 1
                for (kx in x1..x2) {
                    val idx = row + kx
                    sr += r0[idx]; sg += g0[idx]; sb += b0[idx]
                }
                r1[row + x] = sr / cnt; g1[row + x] = sg / cnt; b1[row + x] = sb / cnt
            }
        }
        for (y in 0 until sh) {
            val y1 = (y - bRad).coerceAtLeast(0)
            val y2 = (y + bRad).coerceAtMost(sh - 1)
            val cnt = y2 - y1 + 1
            val row = y * sw
            for (x in 0 until sw) {
                var sr = 0; var sg = 0; var sb = 0
                for (ky in y1..y2) {
                    val idx = ky * sw + x
                    sr += r1[idx]; sg += g1[idx]; sb += b1[idx]
                }
                r0[row + x] = sr / cnt; g0[row + x] = sg / cnt; b0[row + x] = sb / cnt
            }
        }

        return TinyLightingMap(sw, sh, r0, g0, b0)
    }

    private fun applyLightweightUnsharpInPlace(pixels: IntArray, w: Int, h: Int) {
        if (w < 3 || h < 3) return
        var prevRow = IntArray(w)
        var currRow = IntArray(w)
        System.arraycopy(pixels, 0, prevRow, 0, w)
        System.arraycopy(pixels, w, currRow, 0, w)

        for (y in 1 until h - 1) {
            val rowOff = y * w
            val nextOff = (y + 1) * w
            for (x in 1 until w - 1) {
                val c = currRow[x]
                if (c == -0x1) continue // Skip pure white paper for huge speedup
                val l = currRow[x - 1]
                val rt = currRow[x + 1]
                val u = prevRow[x]
                val d = pixels[nextOff + x]

                val cR = (c ushr 16) and 0xFF
                val cG = (c ushr 8) and 0xFF
                val cB = c and 0xFF

                val bR = (((l ushr 16) and 0xFF) + ((rt ushr 16) and 0xFF) + ((u ushr 16) and 0xFF) + ((d ushr 16) and 0xFF)) ushr 2
                val bG = (((l ushr 8) and 0xFF) + ((rt ushr 8) and 0xFF) + ((u ushr 8) and 0xFF) + ((d ushr 8) and 0xFF)) ushr 2
                val bB = ((l and 0xFF) + (rt and 0xFF) + (u and 0xFF) + (d and 0xFF)) ushr 2

                val sr = (cR + ((cR - bR) shr 1)).coerceIn(0, 255)
                val sg = (cG + ((cG - bG) shr 1)).coerceIn(0, 255)
                val sb = (cB + ((cB - bB) shr 1)).coerceIn(0, 255)
                pixels[rowOff + x] = (0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb
            }
            val tmp = prevRow
            prevRow = currRow
            currRow = tmp
            if (y + 1 < h - 1) {
                System.arraycopy(pixels, nextOff, currRow, 0, w)
            }
        }
    }

    private fun applyAdaptiveBinarizationFast(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val gray = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            gray[i] = (((p ushr 16) and 0xFF) * 77 + ((p ushr 8) and 0xFF) * 150 + (p and 0xFF) * 29) ushr 8
        }

        val stride = w + 1
        val integral = LongArray(stride * (h + 1))
        for (y in 0 until h) {
            var rowSum = 0L
            val yOff = y * w
            val iOff = (y + 1) * stride
            val prevOff = y * stride
            for (x in 0 until w) {
                rowSum += gray[yOff + x]
                integral[iOff + x + 1] = integral[prevOff + x + 1] + rowSum
            }
        }

        val radius = (max(w, h) / 48).coerceIn(8, 24)
        val bias = 14

        for (y in 0 until h) {
            val y1 = (y - radius).coerceAtLeast(0)
            val y2 = (y + radius).coerceAtMost(h - 1)
            val rowOff = y * w
            val iY1 = y1 * stride
            val iY2 = (y2 + 1) * stride

            for (x in 0 until w) {
                val x1 = (x - radius).coerceAtLeast(0)
                val x2 = (x + radius).coerceAtMost(w - 1)
                val count = (x2 - x1 + 1) * (y2 - y1 + 1)
                val sum = integral[iY2 + x2 + 1] - integral[iY1 + x2 + 1] -
                    integral[iY2 + x1] + integral[iY1 + x1]
                val localMean = (sum / count).toInt()
                val g = gray[rowOff + x]

                pixels[rowOff + x] = when {
                    g < localMean - bias -> (0xFF shl 24) or (20 shl 16) or (20 shl 8) or 24
                    g < localMean - (bias shr 1) -> {
                        val v = ((g - (localMean - bias)) * 255 / (bias shr 1).coerceAtLeast(1)).coerceIn(20, 255)
                        (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                    }
                    else -> -0x1
                }
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Clean-room "Hapus Coretan" (Erase Colored Handwriting & Highlighters):
     * Normalizes lighting first, then detects colored pen/highlighter strokes (blue, red, green,
     * yellow, pink) via chromaticity and replaces them cleanly with pure white paper while keeping
     * dark neutral printed text crisp and readable.
     */
    private fun applyEraseHandwritingFast(bitmap: Bitmap) {
        applyUltraClearFast(bitmap)
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val chroma = maxC - minC
            val luma = (r * 77 + g * 150 + b * 29) ushr 8

            // Colored handwriting (blue/red/green ink) or bright highlighter -> erase to white paper
            val isColoredStroke = (chroma >= 26 && luma > 42) || (chroma >= 18 && luma > 135)
            if (isColoredStroke || luma > 205) {
                pixels[i] = -0x1
            } else {
                // Keep crisp neutral black printed text
                val v = ((luma - 22) * 255 / 170).coerceIn(10, 255)
                pixels[i] = if (v > 225) -0x1 else (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Stitches multiple pages vertically into one crisp Long Image (great for WhatsApp sharing).
     */
    fun stitchLongImage(bitmaps: List<Bitmap>, targetWidth: Int = 1080): Bitmap {
        require(bitmaps.isNotEmpty()) { "Tidak ada halaman untuk digabung" }
        val dividerH = 14
        val scaledHeights = bitmaps.map { bmp ->
            (bmp.height.toFloat() * targetWidth / bmp.width.coerceAtLeast(1)).roundToInt().coerceAtLeast(100)
        }
        val totalHeight = (scaledHeights.sum() + dividerH * (bitmaps.size - 1)).coerceAtMost(14000)
        val out = Bitmap.createBitmap(targetWidth, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(226, 232, 240))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        var y = 0
        bitmaps.forEachIndexed { idx, bmp ->
            val h = scaledHeights[idx]
            if (y + h <= totalHeight) {
                canvas.drawBitmap(bmp, null, Rect(0, y, targetWidth, y + h), paint)
            }
            y += h + dividerH
        }
        return out
    }

    /**
     * Arranges 2 or 4 pages onto a single A4 collage sheet (2-in-1 or 4-in-1 print layout).
     */
    fun composeCollageSheet(bitmaps: List<Bitmap>): Bitmap {
        require(bitmaps.isNotEmpty()) { "Tidak ada halaman untuk kolase" }
        val sheetW = 1240
        val sheetH = 1754
        val out = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val pad = 36f
        val gap = 24f
        val slots: List<RectF> = if (bitmaps.size <= 2) {
            val cellW = sheetW - pad * 2
            val cellH = (sheetH - pad * 2 - gap) / 2f
            listOf(
                RectF(pad, pad, pad + cellW, pad + cellH),
                RectF(pad, pad + cellH + gap, pad + cellW, pad + cellH * 2 + gap)
            )
        } else {
            val cellW = (sheetW - pad * 2 - gap) / 2f
            val cellH = (sheetH - pad * 2 - gap) / 2f
            listOf(
                RectF(pad, pad, pad + cellW, pad + cellH),
                RectF(pad + cellW + gap, pad, pad + cellW * 2 + gap, pad + cellH),
                RectF(pad, pad + cellH + gap, pad + cellW, pad + cellH * 2 + gap),
                RectF(pad + cellW + gap, pad + cellH + gap, pad + cellW * 2 + gap, pad + cellH * 2 + gap)
            )
        }

        bitmaps.take(slots.size).forEachIndexed { i, bmp ->
            drawBitmapFitCenter(canvas, bmp, slots[i])
        }
        return out
    }

    /**
     * Crops a portrait image to standard Pasfoto aspect ratio (3x4 or 4x6) and optionally
     * lays out a printable photo sheet.
     */
    fun createPassportPhoto(source: Bitmap, ratioW: Float = 3f, ratioH: Float = 4f): Bitmap {
        val targetRatio = ratioW / ratioH
        val srcRatio = source.width.toFloat() / source.height.toFloat()
        val cropRect = if (srcRatio > targetRatio) {
            val newW = (source.height * targetRatio).roundToInt()
            val x = (source.width - newW) / 2
            Rect(x, 0, x + newW, source.height)
        } else {
            val newH = (source.width / targetRatio).roundToInt()
            val y = ((source.height - newH) / 3).coerceAtLeast(0)
            Rect(0, y, source.width, (y + newH).coerceAtMost(source.height))
        }

        val outW = 600
        val outH = (outW / targetRatio).roundToInt()
        val single = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val cSingle = Canvas(single)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        cSingle.drawBitmap(source, cropRect, Rect(0, 0, outW, outH), paint)

        // Compose 4 copies cleanly onto one A4 printable photo sheet
        val sheet = Bitmap.createBitmap(1240, 1754, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.WHITE)
        val photoW = 354f // ~3cm at 300dpi or scaled neatly
        val photoH = photoW / targetRatio
        val startX = (1240f - (photoW * 2 + 60f)) / 2f
        val startY = 180f
        for (row in 0..1) {
            for (col in 0..1) {
                val left = startX + col * (photoW + 60f)
                val top = startY + row * (photoH + 60f)
                canvas.drawBitmap(single, null, RectF(left, top, left + photoW, top + photoH), paint)
            }
        }
        single.recycle()
        return sheet
    }

    fun splitBookSpread(source: Bitmap, verticalSplit: Boolean = false): List<Bitmap> {
        return if (verticalSplit) {
            val midH = source.height / 2
            val top = Bitmap.createBitmap(source, 0, 0, source.width, midH)
            val bottom = Bitmap.createBitmap(source, 0, midH, source.width, source.height - midH)
            listOf(top, bottom)
        } else {
            val midW = source.width / 2
            val left = Bitmap.createBitmap(source, 0, 0, midW, source.height)
            val right = Bitmap.createBitmap(source, midW, 0, source.width - midW, source.height)
            listOf(left, right)
        }
    }

    fun warpPerspective(
        source: Bitmap,
        topLeft: PointF,
        topRight: PointF,
        bottomRight: PointF,
        bottomLeft: PointF
    ): Bitmap {
        val sw = source.width.toFloat()
        val sh = source.height.toFloat()

        val src = floatArrayOf(
            topLeft.x * sw, topLeft.y * sh,
            topRight.x * sw, topRight.y * sh,
            bottomRight.x * sw, bottomRight.y * sh,
            bottomLeft.x * sw, bottomLeft.y * sh
        )

        val widthTop = hypot(src[2] - src[0], src[3] - src[1])
        val widthBottom = hypot(src[4] - src[6], src[5] - src[7])
        val heightLeft = hypot(src[6] - src[0], src[7] - src[1])
        val heightRight = hypot(src[4] - src[2], src[5] - src[3])

        val outW = max(widthTop, widthBottom).roundToInt().coerceIn(200, 1800)
        val outH = max(heightLeft, heightRight).roundToInt().coerceIn(200, 2400)

        val dst = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val matrix = Matrix()
        matrix.setPolyToPoly(src, 0, dst, 0, 4)

        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return output
    }

    fun composeIdCardSheet(
        front: Bitmap,
        back: Bitmap?,
        watermarkText: String = ""
    ): Bitmap {
        val sheetW = 1240
        val sheetH = 1754
        val result = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.drawColor(Color.WHITE)

        val cardTargetW = (sheetW * 0.68f).toInt()
        val cardTargetH = (cardTargetW / 1.586f).toInt()
        val left = (sheetW - cardTargetW) / 2f

        val topFront = if (back != null) sheetH * 0.16f else (sheetH - cardTargetH) / 2f
        val frontRect = RectF(left, topFront, left + cardTargetW, topFront + cardTargetH)
        drawBitmapFitCenter(canvas, front, frontRect)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(60, 120, 120, 120)
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(frontRect, 14f, 14f, borderPaint)

        if (back != null) {
            val topBack = topFront + cardTargetH + 110f
            val backRect = RectF(left, topBack, left + cardTargetW, topBack + cardTargetH)
            drawBitmapFitCenter(canvas, back, backRect)
            canvas.drawRoundRect(backRect, 14f, 14f, borderPaint)
        }

        if (watermarkText.isNotBlank()) {
            drawDiagonalWatermark(canvas, sheetW, sheetH, watermarkText)
        }

        return result
    }

    private fun drawBitmapFitCenter(canvas: Canvas, bitmap: Bitmap, target: RectF) {
        val srcRatio = bitmap.width.toFloat() / bitmap.height.toFloat()
        val dstRatio = target.width() / target.height()
        val drawRect = if (srcRatio > dstRatio) {
            val h = target.width() / srcRatio
            val top = target.top + (target.height() - h) / 2f
            RectF(target.left, top, target.right, top + h)
        } else {
            val w = target.height() * srcRatio
            val left = target.left + (target.width() - w) / 2f
            RectF(left, target.top, left + w, target.bottom)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, Rect(0, 0, bitmap.width, bitmap.height), drawRect, paint)
    }

    private fun drawDiagonalWatermark(canvas: Canvas, width: Int, height: Int, text: String) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(55, 180, 40, 40)
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.save()
        canvas.rotate(-32f, width / 2f, height / 2f)
        for (y in -height / 2..height * 3 / 2 step 240) {
            for (x in -width / 2..width * 3 / 2 step 520) {
                canvas.drawText(text, x.toFloat(), y.toFloat(), paint)
            }
        }
        canvas.restore()
    }

    fun overlaySignature(
        pageBitmap: Bitmap,
        signatureBitmap: Bitmap,
        centerXNorm: Float,
        centerYNorm: Float,
        widthNorm: Float
    ): Bitmap {
        val output = pageBitmap.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val sigW = (output.width * widthNorm.coerceIn(0.1f, 0.9f))
        val sigH = sigW * (signatureBitmap.height.toFloat() / signatureBitmap.width.toFloat())
        val left = (output.width * centerXNorm) - sigW / 2f
        val top = (output.height * centerYNorm) - sigH / 2f
        val dst = RectF(left, top, left + sigW, top + sigH)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(signatureBitmap, null, dst, paint)
        return output
    }
}
