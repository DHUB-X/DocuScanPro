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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ScanFilter(val label: String) {
    ORIGINAL("Asli"),
    ULTRA_CLEAR("Jernih Ultra"),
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
        rotationDegrees: Int = 0
    ): Bitmap {
        val working = if (rotationDegrees % 360 != 0) {
            val m = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, m, true)
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }

        // Advanced pixel-level clean-room filters
        when (filter) {
            ScanFilter.ULTRA_CLEAR -> {
                applyUltraClearPipeline(working)
            }
            ScanFilter.SHADOW_REMOVE -> {
                applyShadowRemovalOnly(working)
            }
            else -> Unit
        }

        val out = Bitmap.createBitmap(working.width, working.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val cm = ColorMatrix()
        when (filter) {
            ScanFilter.ORIGINAL, ScanFilter.ULTRA_CLEAR, ScanFilter.SHADOW_REMOVE -> Unit
            ScanFilter.VIVID_COLOR -> {
                val sat = ColorMatrix().apply { setSaturation(1.38f) }
                val c = 1.32f
                val t = (-0.5f * c + 0.5f) * 255f + 18f
                val con = ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                cm.postConcat(sat)
                cm.postConcat(con)
            }
            ScanFilter.LIGHTEN -> {
                val c = 1.12f
                val t = 34f
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            c, 0f, 0f, 0f, t,
                            0f, c, 0f, 0f, t,
                            0f, 0f, c, 0f, t,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            ScanFilter.GRAYSCALE -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
                val c = 1.25f
                val t = (-0.5f * c + 0.5f) * 255f + 12f
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            c, 0f, 0f, 0f, t,
                            0f, c, 0f, 0f, t,
                            0f, 0f, c, 0f, t,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            ScanFilter.BW_DOCS -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0f) })
            }
            ScanFilter.ECO -> {
                cm.postConcat(ColorMatrix().apply { setSaturation(0.35f) })
                val c = 1.20f
                val t = 28f
                cm.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            c, 0f, 0f, 0f, t,
                            0f, c, 0f, 0f, t,
                            0f, 0f, c, 0f, t,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
        }

        // Apply manual slider adjustments
        if (saturation != 1f && filter != ScanFilter.GRAYSCALE && filter != ScanFilter.BW_DOCS) {
            cm.postConcat(ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2f)) })
        }
        if (contrast != 1f || brightness != 0f) {
            val c = contrast.coerceIn(0.4f, 2.2f)
            val b = brightness.coerceIn(-100f, 100f)
            val t = (-0.5f * c + 0.5f) * 255f + b
            cm.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }

        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(working, 0f, 0f, paint)
        working.recycle()

        if (filter == ScanFilter.BW_DOCS) {
            applyAdaptiveDocumentBinarization(out)
        }

        return out
    }

    /**
     * Clean-room "Jernih Ultra" document enhancement pipeline:
     * 1. Estimates local paper illumination / shadows using downsampled morphological dilation + box blur.
     * 2. Performs flat-field division (src * 255 / bg) to neutralize uneven shadows and yellowing paper.
     * 3. Snaps low-saturation paper highlights cleanly to pure white while preserving colored ink,
     *    stamps, signatures, and deep dark text.
     * 4. Applies a lightweight Unsharp Mask (3x3 sharpening) for crisp print-ready text edges.
     */
    private fun applyUltraClearPipeline(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val bgBitmap = estimatePaperBackground(bitmap)
        val pixels = IntArray(w * h)
        val bgPixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        bgBitmap.getPixels(bgPixels, 0, w, 0, 0, w, h)
        bgBitmap.recycle()

        // Pass 1: Flat-field illumination normalization + paper white snap + vibrant ink boost
        for (i in pixels.indices) {
            val p = pixels[i]
            val bg = bgPixels[i]

            val r = Color.red(p)
            val g = Color.green(p)
            val b = Color.blue(p)

            val bgR = Color.red(bg).coerceAtLeast(36)
            val bgG = Color.green(bg).coerceAtLeast(36)
            val bgB = Color.blue(bg).coerceAtLeast(36)

            // Flat-field division removes shadows & yellow cast
            var nr = ((r * 255) / bgR).coerceIn(0, 255)
            var ng = ((g * 255) / bgG).coerceIn(0, 255)
            var nb = ((b * 255) / bgB).coerceIn(0, 255)

            val maxC = max(nr, max(ng, nb))
            val minC = min(nr, min(ng, nb))
            val chroma = maxC - minC
            val luma = (nr * 30 + ng * 59 + nb * 11) / 100

            if (luma > 218 && chroma < 28) {
                // Clean pure white paper background
                nr = 255
                ng = 255
                nb = 255
            } else {
                // S-curve text contrast deepening + gentle color saturation boost for stamps/pens
                nr = applyDocToneCurve(nr)
                ng = applyDocToneCurve(ng)
                nb = applyDocToneCurve(nb)

                if (chroma >= 24) {
                    val avg = (nr + ng + nb) / 3
                    nr = (avg + ((nr - avg) * 1.25f)).roundToInt().coerceIn(0, 255)
                    ng = (avg + ((ng - avg) * 1.25f)).roundToInt().coerceIn(0, 255)
                    nb = (avg + ((nb - avg) * 1.25f)).roundToInt().coerceIn(0, 255)
                }
            }

            pixels[i] = Color.rgb(nr, ng, nb)
        }

        // Pass 2: Lightweight Unsharp Mask for crisp text edges
        val sharpened = IntArray(w * h)
        System.arraycopy(pixels, 0, sharpened, 0, pixels.size)
        val amount = 0.45f
        for (y in 1 until h - 1) {
            val row = y * w
            val up = (y - 1) * w
            val down = (y + 1) * w
            for (x in 1 until w - 1) {
                val c = pixels[row + x]
                val l = pixels[row + x - 1]
                val rt = pixels[row + x + 1]
                val u = pixels[up + x]
                val d = pixels[down + x]

                val blurR = (Color.red(l) + Color.red(rt) + Color.red(u) + Color.red(d)) shr 2
                val blurG = (Color.green(l) + Color.green(rt) + Color.green(u) + Color.green(d)) shr 2
                val blurB = (Color.blue(l) + Color.blue(rt) + Color.blue(u) + Color.blue(d)) shr 2

                val sr = (Color.red(c) + (Color.red(c) - blurR) * amount).roundToInt().coerceIn(0, 255)
                val sg = (Color.green(c) + (Color.green(c) - blurG) * amount).roundToInt().coerceIn(0, 255)
                val sb = (Color.blue(c) + (Color.blue(c) - blurB) * amount).roundToInt().coerceIn(0, 255)
                sharpened[row + x] = Color.rgb(sr, sg, sb)
            }
        }

        bitmap.setPixels(sharpened, 0, w, 0, 0, w, h)
    }

    /**
     * Gentle shadow removal that preserves natural paper/photo tones without aggressive white clipping.
     */
    private fun applyShadowRemovalOnly(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val bgBitmap = estimatePaperBackground(bitmap)
        val pixels = IntArray(w * h)
        val bgPixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        bgBitmap.getPixels(bgPixels, 0, w, 0, 0, w, h)
        bgBitmap.recycle()

        for (i in pixels.indices) {
            val p = pixels[i]
            val bg = bgPixels[i]
            val bgR = Color.red(bg).coerceAtLeast(48)
            val bgG = Color.green(bg).coerceAtLeast(48)
            val bgB = Color.blue(bg).coerceAtLeast(48)

            val nr = ((Color.red(p) * 246) / bgR).coerceIn(0, 255)
            val ng = ((Color.green(p) * 246) / bgG).coerceIn(0, 255)
            val nb = ((Color.blue(p) * 246) / bgB).coerceIn(0, 255)
            pixels[i] = Color.rgb(nr, ng, nb)
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Estimates the smooth paper illumination field by downsampling, applying a max-filter
     * (morphological dilation to erase dark text), smoothing with a box blur, and upsampling back.
     */
    private fun estimatePaperBackground(source: Bitmap): Bitmap {
        val sw = (source.width / 8).coerceIn(48, 220)
        val sh = (source.height / 8).coerceIn(48, 280)
        val small = Bitmap.createScaledBitmap(source, sw, sh, true)
        val srcPx = IntArray(sw * sh)
        small.getPixels(srcPx, 0, sw, 0, 0, sw, sh)

        // Separable morphological dilation (max filter) removes text strokes cleanly
        val dilateRadius = (max(sw, sh) / 28).coerceIn(3, 9)
        val tempPx = IntArray(sw * sh)
        val dilatedPx = IntArray(sw * sh)

        // Horizontal max
        for (y in 0 until sh) {
            val row = y * sw
            for (x in 0 until sw) {
                var maxR = 0
                var maxG = 0
                var maxB = 0
                val x1 = (x - dilateRadius).coerceAtLeast(0)
                val x2 = (x + dilateRadius).coerceAtMost(sw - 1)
                for (kx in x1..x2) {
                    val p = srcPx[row + kx]
                    val r = Color.red(p)
                    val g = Color.green(p)
                    val b = Color.blue(p)
                    if (r > maxR) maxR = r
                    if (g > maxG) maxG = g
                    if (b > maxB) maxB = b
                }
                tempPx[row + x] = Color.rgb(maxR, maxG, maxB)
            }
        }

        // Vertical max
        for (y in 0 until sh) {
            val y1 = (y - dilateRadius).coerceAtLeast(0)
            val y2 = (y + dilateRadius).coerceAtMost(sh - 1)
            val row = y * sw
            for (x in 0 until sw) {
                var maxR = 0
                var maxG = 0
                var maxB = 0
                for (ky in y1..y2) {
                    val p = tempPx[ky * sw + x]
                    val r = Color.red(p)
                    val g = Color.green(p)
                    val b = Color.blue(p)
                    if (r > maxR) maxR = r
                    if (g > maxG) maxG = g
                    if (b > maxB) maxB = b
                }
                dilatedPx[row + x] = Color.rgb(maxR, maxG, maxB)
            }
        }

        // Smooth box blur pass so illumination transitions are seamless
        val blurRadius = (dilateRadius + 2).coerceAtMost(11)
        val blurredPx = IntArray(sw * sh)
        for (y in 0 until sh) {
            val row = y * sw
            for (x in 0 until sw) {
                var sumR = 0
                var sumG = 0
                var sumB = 0
                val x1 = (x - blurRadius).coerceAtLeast(0)
                val x2 = (x + blurRadius).coerceAtMost(sw - 1)
                val cnt = x2 - x1 + 1
                for (kx in x1..x2) {
                    val p = dilatedPx[row + kx]
                    sumR += Color.red(p)
                    sumG += Color.green(p)
                    sumB += Color.blue(p)
                }
                tempPx[row + x] = Color.rgb(sumR / cnt, sumG / cnt, sumB / cnt)
            }
        }
        for (y in 0 until sh) {
            val y1 = (y - blurRadius).coerceAtLeast(0)
            val y2 = (y + blurRadius).coerceAtMost(sh - 1)
            val cnt = y2 - y1 + 1
            val row = y * sw
            for (x in 0 until sw) {
                var sumR = 0
                var sumG = 0
                var sumB = 0
                for (ky in y1..y2) {
                    val p = tempPx[ky * sw + x]
                    sumR += Color.red(p)
                    sumG += Color.green(p)
                    sumB += Color.blue(p)
                }
                blurredPx[row + x] = Color.rgb(sumR / cnt, sumG / cnt, sumB / cnt)
            }
        }

        small.setPixels(blurredPx, 0, sw, 0, 0, sw, sh)
        val upscaled = Bitmap.createScaledBitmap(small, source.width, source.height, true)
        small.recycle()
        return upscaled
    }

    private fun applyDocToneCurve(v: Int): Int {
        // Stretch [28..232] -> [0..255] to deepen ink and brighten paper cleanly
        val mapped = ((v - 28) * 255) / 204
        return mapped.coerceIn(0, 255)
    }

    /**
     * Fast integral-image adaptive threshold for crisp Black & White documents.
     */
    private fun applyAdaptiveDocumentBinarization(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val gray = IntArray(w * h)
        for (i in pixels.indices) {
            val p = pixels[i]
            gray[i] = ((Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100)
        }

        val integral = LongArray((w + 1) * (h + 1))
        val stride = w + 1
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

        val radius = (max(w, h) / 48).coerceIn(8, 28)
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
                    g < localMean - bias -> Color.rgb(22, 22, 26)
                    g < localMean - (bias / 2) -> {
                        val v = ((g - (localMean - bias)) * 255 / (bias / 2).coerceAtLeast(1)).coerceIn(22, 255)
                        Color.rgb(v, v, v)
                    }
                    else -> Color.WHITE
                }
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    /**
     * Splits a wide 2-page open book spread into Left & Right sequential pages (Book Mode).
     */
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

    /**
     * Real 4-corner perspective warp using Android Matrix.setPolyToPoly.
     */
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

        val outW = max(widthTop, widthBottom).roundToInt().coerceIn(200, 2600)
        val outH = max(heightLeft, heightRight).roundToInt().coerceIn(200, 3400)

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

    /**
     * Composes Front & Back sides of an ID Card / KTP neatly centered onto one A4 sheet,
     * with an optional anti-misuse security watermark.
     */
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

    /**
     * Overlays a transparent signature bitmap onto a scanned page at normalized coordinates.
     */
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
