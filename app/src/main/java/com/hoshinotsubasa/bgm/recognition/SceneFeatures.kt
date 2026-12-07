package com.hoshinotsubasa.bgm.recognition

import android.graphics.Rect
import kotlin.math.abs

/**
 * 画面領域ごとの特徴量計算（2026-12-05 実フレーム計測反映版）。
 */
internal object SceneFeatures {

    fun detectActive(px: IntArray, w: Int, h: Int): Rect {
        val m = (w * 0.14f).toInt(); var l = 0; var r = w - 1
        for (x in 0 until m) { if (colL(px, w, h, x) >= 8f) { l = x; break }; l = x }
        for (x in w - 1 downTo (w - m)) { if (colL(px, w, h, x) >= 8f) { r = x; break }; r = x }
        val rBar = w - 1 - r
        val symmetricBars = l >= (w * 0.04f).toInt() && rBar >= (w * 0.04f).toInt() && abs(l - rBar) <= (w * 0.04f).toInt()
        return if (!symmetricBars || r - l < w / 2) Rect(0, 0, w, h) else Rect(l, 0, r + 1, h)
    }

    private fun colL(px: IntArray, w: Int, h: Int, x: Int): Float {
        var s = 0f; var c = 0; var y = h / 5
        while (y < h * 4 / 5) {
            val p = px[y * w + x]
            s += (((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF)) / 3f
            c++; y += 4
        }
        return if (c > 0) s / c else 0f
    }

    fun evalRadar(px: IntArray, w: Int, a: Rect): Float {
        var t = 0; var gr = 0; var dk = 0; var ed = 0
        forEachS(a, 0.80f, 0.96f, 0.04f, 0.34f) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            val l = (r + g + b) / 3
            if (g - r >= 16 && g - b >= 14 && g >= 60) gr++
            if (l < 95) dk++
            if (x + 1 < w) {
                val c2 = px[y * w + x + 1]
                if (abs(l - (((c2 shr 16) and 0xFF) + ((c2 shr 8) and 0xFF) + (c2 and 0xFF)) / 3) >= 24) ed++
            }
            t++
        }
        return if (t == 0) 0f else (
            ((gr.toFloat() / t - 0.02f) / 0.12f).coerceIn(0f, 1f) * 0.50f +
                ((dk.toFloat() / t - 0.12f) / 0.35f).coerceIn(0f, 1f) * 0.25f +
                ((ed.toFloat() / t - 0.06f) / 0.16f).coerceIn(0f, 1f) * 0.25f
            )
    }

    fun evalGaugeDetail(px: IntArray, w: Int, a: Rect): List<Float> {
        var tc = 0; var tg = 0; var td = 0
        forEachS(a, 0.04f, 0.22f, 0.015f, 0.050f) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (g - r >= 20 && g - b >= 10 && g >= 80) tg++
            if ((r + g + b) / 3 < 75) td++
            tc++
        }
        var ec = 0; var er = 0; var ed = 0
        forEachS(a, 0.04f, 0.22f, 0.052f, 0.092f) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (r - g >= 28 && r - b >= 18 && r >= 100) er++
            if ((r + g + b) / 3 < 75) ed++
            ec++
        }
        var hc = 0; var hw = 0
        forEachS(a, 0.07f, 0.22f, 0.07f, 0.165f) { x, y ->
            val c = px[y * w + x]
            if ((((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)) / 3 >= 200) hw++
            hc++
        }
        if (tc == 0 || ec == 0) return listOf(0f, 0f, 0f, 0f)
        val gp = ((tg.toFloat() / tc) / 0.11f).coerceIn(0f, 1f)
        val rp = ((er.toFloat() / ec) / 0.10f).coerceIn(0f, 1f)
        val fp = (((td + ed).toFloat() / (tc + ec) - 0.18f) / 0.35f).coerceIn(0f, 1f)
        val hp = if (hc > 0) ((hw.toFloat() / hc) / 0.18f).coerceIn(0f, 1f) else 0f
        val score = ((if (gp > 0.20f && rp > 0.20f) (gp + rp) / 2f else maxOf(gp, rp) * 0.65f) * 0.72f + fp * 0.15f + hp * 0.13f).coerceIn(0f, 1f)
        return listOf(score, gp, rp, hp)
    }

    fun evalTimer(px: IntArray, w: Int, a: Rect): Float {
        var t = 0; var br = 0; var ed = 0
        forEachS(a, 0.45f, 0.55f, 0.01f, 0.09f) { x, y ->
            val c = px[y * w + x]
            val l = (((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)) / 3
            if (l >= 180) br++
            if (x + 1 < w) {
                val c2 = px[y * w + x + 1]
                if (abs(l - (((c2 shr 16) and 0xFF) + ((c2 shr 8) and 0xFF) + (c2 and 0xFF)) / 3) >= 35) ed++
            }
            t++
        }
        return if (t == 0) 0f else (((br.toFloat() / t) / 0.18f).coerceIn(0f, 1f) * 0.45f + ((ed.toFloat() / t) / 0.18f).coerceIn(0f, 1f) * 0.55f)
    }

    fun evalBoost(px: IntArray, w: Int, a: Rect): Float {
        var t = 0; var cw = 0; var dk = 0
        forEachS(a, 0.38f, 0.62f, 0.91f, 0.97f) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            val l = (r + g + b) / 3
            if ((b >= 170 && g >= 160) || l >= 200) cw++
            if (l < 80) dk++
            t++
        }
        return if (t == 0) 0f else (((cw.toFloat() / t) / 0.18f).coerceIn(0f, 1f) * 0.6f + ((dk.toFloat() / t) / 0.25f).coerceIn(0f, 1f) * 0.4f)
    }

    fun evalTraining(px: IntArray, w: Int, a: Rect, boost: Float, hpWhite: Float): Float {
        if (boost < 0.15f || hpWhite < 0.32f) return 0f
        val panelDark = darkRatio(px, w, a, 0.77f, 0.96f, 0.09f, 0.27f, 95)
        val panelText = brightRatio(px, w, a, 0.77f, 0.96f, 0.09f, 0.27f, 155)
        if (panelDark < 0.35f || panelText < 0.025f) return 0f
        return (boost * 0.35f + hpWhite * 0.25f + ((panelDark - 0.25f) / 0.45f).coerceIn(0f, 1f) * 0.25f + ((panelText - 0.02f) / 0.12f).coerceIn(0f, 1f) * 0.15f).coerceIn(0f, 1f)
    }

    fun evalGuideVideo(px: IntArray, w: Int, a: Rect): Float {
        val topSearch = brightRatio(px, w, a, 0.36f, 0.60f, 0.045f, 0.115f, 215)
        if (topSearch < 0.58f) return 0f
        val topBlue = blueRatio(px, w, a, 0.615f, 0.69f, 0.045f, 0.115f, 50, 155)
        val leftBlue = blueRatio(px, w, a, 0.04f, 0.235f, 0.17f, 0.25f, 50, 155)
        if (topBlue < 0.20f || leftBlue < 0.32f) return 0f
        val topRightDark = darkRatio(px, w, a, 0.855f, 0.96f, 0.045f, 0.115f, 80)
        val leftDark = darkRatio(px, w, a, 0.04f, 0.235f, 0.28f, 0.92f, 95)
        val gutterLuma = 0.5f * (meanLuma(px, w, a, 0.24f, 0.35f, 0.16f, 0.88f) + meanLuma(px, w, a, 0.87f, 0.98f, 0.16f, 0.88f))
        if (topRightDark < 0.40f || leftDark < 0.45f || gutterLuma < 170f) return 0f
        return (0.65f + (topSearch - 0.55f) * 0.35f + (leftBlue - 0.30f) * 0.25f).coerceIn(0f, 1f)
    }

    fun evalLoading(hasTipBar: Boolean, tipBlack: Float, botRightSpinner: Float): Float {
        if (!hasTipBar || botRightSpinner < 0.045f) return 0f
        return (0.60f + ((tipBlack - 0.65f) / 0.30f).coerceIn(0f, 1f) * 0.20f + (botRightSpinner / 0.16f).coerceIn(0f, 1f) * 0.20f).coerceIn(0f, 1f)
    }

    fun evalCustomDetail(px: IntArray, w: Int, a: Rect, avgLuma: Float): Pair<Float, String> {
        val topD = darkRatio(px, w, a, 0.05f, 0.95f, 0.005f, 0.088f, 88)
        val bs = darkRatio(px, w, a, 0.05f, 0.65f, 0.87f, 0.985f, 85)
        val prepBtn = maxOf(
            evalLemon(px, w, a, 0.80f, 0.97f, 0.88f, 0.97f),
            evalDullYellow(px, w, a, 0.80f, 0.97f, 0.88f, 0.97f)
        )
        val gapL = 0.5f * (meanLuma(px, w, a, 0.24f, 0.35f, 0.005f, 0.07f) + meanLuma(px, w, a, 0.65f, 0.76f, 0.005f, 0.07f))
        val midModeD = darkRatio(px, w, a, 0.36f, 0.64f, 0.225f, 0.295f, 92)
        val midBright = meanLuma(px, w, a, 0.36f, 0.64f, 0.35f, 0.75f)
        val dbg = "avg=${avgLuma.toInt()} top=${pct(topD)} bs=${pct(bs)} btn=${pct(prepBtn)} gap=${gapL.toInt()} mM=${pct(midModeD)} mid=${midBright.toInt()}"
        if (avgLuma < 100f || topD < 0.55f || bs < 0.55f || prepBtn < 0.50f || gapL >= 90f || midModeD < 0.68f || midBright < 115f) return 0f to dbg
        val score = (0.62f + ((midModeD - 0.68f) / 0.28f).coerceIn(0f, 1f) * 0.18f + ((midBright - 115f) / 45f).coerceIn(0f, 1f) * 0.20f).coerceIn(0f, 1f)
        return score to dbg
    }

    fun evalMatching(px: IntArray, w: Int, a: Rect, topY: Float, brY: Float): Float {
        val brD = darkRatio(px, w, a, 0.74f, 0.96f, 0.74f, 0.89f, 65)
        val tmD = darkRatio(px, w, a, 0.42f, 0.58f, 0.01f, 0.08f, 60)
        val mA = if (topY >= 0.45f && brY < 0.15f && brD >= 0.45f) (topY * 0.45f + ((brD - 0.35f) / 0.45f).coerceIn(0f, 1f) * 0.55f) else 0f
        val mB = if (tmD >= 0.55f && brY < 0.15f && evalLemon(px, w, a, 0.14f, 0.30f, 0.01f, 0.08f) >= 0.35f) 0.65f else 0f
        return maxOf(mA, mB)
    }

    fun evalMatchSuccess(px: IntArray, w: Int, a: Rect): Float {
        val bs = minOf(
            ((darkRatio(px, w, a, 0.05f, 0.22f, 0.25f, 0.68f, 80) - 0.35f) / 0.45f).coerceIn(0f, 1f),
            ((darkRatio(px, w, a, 0.78f, 0.95f, 0.25f, 0.68f, 80) - 0.35f) / 0.45f).coerceIn(0f, 1f)
        )
        val btn = evalLemon(px, w, a, 0.33f, 0.76f, 0.69f, 0.79f)
        return if (bs >= 0.35f && btn >= 0.35f && darkRatio(px, w, a, 0.72f, 0.96f, 0.86f, 0.98f, 95) >= 0.25f) (bs * 0.45f + btn * 0.55f) else 0f
    }

    fun evalBanPick(px: IntArray, w: Int, a: Rect, avgLuma: Float): Float {
        val gapL = 0.5f * (meanLuma(px, w, a, 0.24f, 0.35f, 0.005f, 0.07f) + meanLuma(px, w, a, 0.65f, 0.76f, 0.005f, 0.07f))
        if (gapL < 135f || avgLuma < 100f) return 0f
        val botD = darkRatio(px, w, a, 0.25f, 0.70f, 0.89f, 0.99f, 85)
        if (botD < 0.48f) return 0f
        val sideDark = minOf(darkRatio(px, w, a, 0.08f, 0.24f, 0.26f, 0.78f, 105), darkRatio(px, w, a, 0.76f, 0.92f, 0.26f, 0.78f, 105))
        if (sideDark < 0.35f) return 0f
        val chatS = ((brightRatio(px, w, a, 0.02f, 0.24f, 0.89f, 0.97f, 180) - 0.08f) / 0.30f).coerceIn(0f, 1f)
        val confirmBtn = evalOliveOrYellow(px, w, a, 0.74f, 0.97f, 0.90f, 0.97f)
        if (chatS < 0.12f || confirmBtn < 0.18f) return 0f
        return (
            ((gapL - 130f) / 45f).coerceIn(0f, 1f) * 0.28f +
                ((botD - 0.42f) / 0.45f).coerceIn(0f, 1f) * 0.22f +
                ((sideDark - 0.30f) / 0.45f).coerceIn(0f, 1f) * 0.22f +
                chatS * 0.14f + confirmBtn * 0.14f
            ).coerceIn(0f, 1f)
    }

    fun evalVsAndId(px: IntArray, w: Int, a: Rect, hasTipBar: Boolean, tipBlack: Float, botRightSpinner: Float): Float {
        if (!hasTipBar || botRightSpinner >= 0.045f) return 0f
        val tipS = ((tipBlack - 0.55f) / 0.35f).coerceIn(0f, 1f)
        val lw = maxOf(meanRB(px, w, a, 0.35f, 0.47f, 0.14f, 0.82f), meanRB(px, w, a, 0.12f, 0.44f, 0.15f, 0.82f))
        val rc = maxOf(-meanRB(px, w, a, 0.53f, 0.65f, 0.14f, 0.82f), -meanRB(px, w, a, 0.56f, 0.88f, 0.15f, 0.82f))
        val sp = minOf(((lw - 12f) / 30f).coerceIn(0f, 1f), ((rc - 12f) / 30f).coerceIn(0f, 1f))
        val vsW = ((brightRatio(px, w, a, 0.43f, 0.57f, 0.34f, 0.58f, 200) - 0.10f) / 0.25f).coerceIn(0f, 1f)
        val vsMode = if (sp >= 0.25f || (sp >= 0.10f && vsW >= 0.32f)) (sp * 0.55f + tipS * 0.30f + vsW * 0.15f) else 0f

        val midGapD = darkRatio(px, w, a, 0.475f, 0.525f, 0.12f, 0.85f, 95)
        val cardHdr = darkRatio(px, w, a, 0.28f, 0.44f, 0.26f, 0.50f, 75)
        val lrDiff = meanRB(px, w, a, 0.14f, 0.46f, 0.12f, 0.86f) - meanRB(px, w, a, 0.54f, 0.86f, 0.12f, 0.86f)
        val badge2v2 = maxOf(
            evalLemon(px, w, a, 0.33f, 0.48f, 0.055f, 0.105f),
            evalDullYellow(px, w, a, 0.33f, 0.48f, 0.055f, 0.105f),
            evalOliveOrYellow(px, w, a, 0.33f, 0.48f, 0.055f, 0.105f)
        )
        val badge1v1 = maxOf(
            evalLemon(px, w, a, 0.33f, 0.48f, 0.240f, 0.295f),
            evalDullYellow(px, w, a, 0.33f, 0.48f, 0.240f, 0.295f),
            evalOliveOrYellow(px, w, a, 0.33f, 0.48f, 0.240f, 0.295f)
        )
        val badgePill = maxOf(badge2v2, badge1v1)
        val idS = if (midGapD >= 0.32f && cardHdr >= 0.18f && (badgePill >= 0.08f || lrDiff >= 10f)) {
            val splitS = ((lrDiff - 6f) / 22f).coerceIn(0f, 1f)
            val badgeS = (badgePill / 0.25f).coerceIn(0f, 1f)
            (tipS * 0.35f + ((midGapD - 0.25f) / 0.45f).coerceIn(0f, 1f) * 0.25f + maxOf(splitS, badgeS) * 0.40f).coerceIn(0f, 1f)
        } else 0f
        return maxOf(vsMode, idS)
    }

    fun evalStandby(px: IntArray, w: Int, a: Rect): Float {
        val topLine = maxHorizOrangeRow(px, w, a, 0.456f, 0.478f)
        val botLine = maxHorizOrangeRow(px, w, a, 0.522f, 0.544f)
        val lineScore = minOf(topLine, botLine)
        if (lineScore < 0.22f) return 0f

        val bandL = 0.5f * (meanLuma(px, w, a, 0.08f, 0.35f, 0.478f, 0.522f) + meanLuma(px, w, a, 0.65f, 0.92f, 0.478f, 0.522f))
        val aboveL = 0.5f * (meanLuma(px, w, a, 0.08f, 0.35f, 0.38f, 0.44f) + meanLuma(px, w, a, 0.65f, 0.92f, 0.38f, 0.44f))
        val belowL = 0.5f * (meanLuma(px, w, a, 0.08f, 0.35f, 0.56f, 0.62f) + meanLuma(px, w, a, 0.65f, 0.92f, 0.56f, 0.62f))
        val contrastS = (((0.5f * (aboveL + belowL) - bandL) - 8f) / 35f).coerceIn(0f, 1f)
        val darkFallback = ((105f - bandL) / 40f).coerceIn(0f, 1f)
        val bandScore = maxOf(contrastS, darkFallback)
        if (bandScore < 0.22f) return 0f

        val cs = ((brightRatio(px, w, a, 0.43f, 0.57f, 0.39f, 0.61f, 175) - 0.03f) / 0.18f).coerceIn(0f, 1f)
        if (cs < 0.12f) return 0f

        return ((lineScore / 0.70f).coerceIn(0f, 1f) * 0.45f + bandScore * 0.35f + cs * 0.20f).coerceIn(0f, 1f)
    }

    fun evalResult(px: IntArray, w: Int, a: Rect): List<Float> {
        val wd = meanRB(px, w, a, 0.26f, 0.74f, 0.41f, 0.59f) - 0.5f * (
            meanRB(px, w, a, 0.26f, 0.74f, 0.16f, 0.28f) + meanRB(px, w, a, 0.26f, 0.74f, 0.72f, 0.84f)
            )
        val centerL = meanLuma(px, w, a, 0.28f, 0.72f, 0.43f, 0.57f)
        if (centerL < 75f) return listOf(0f, 0f, wd)

        var ct = 0; var wt = 0; var ce = 0
        forEachS(a, 0.39f, 0.61f, 0.44f, 0.56f) { x, y ->
            val c = px[y * w + x]
            val l = (((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)) / 3
            if (l >= 200) wt++
            if (x + 1 < w) {
                val c2 = px[y * w + x + 1]
                if (abs(l - (((c2 shr 16) and 0xFF) + ((c2 shr 8) and 0xFF) + (c2 and 0xFF)) / 3) >= 42) ce++
            }
            ct++
        }
        val csh = (if (ct > 0) ((wt.toFloat() / ct) / 0.20f).coerceIn(0f, 1f) else 0f) * 0.55f +
            (if (ct > 0) ((ce.toFloat() / ct) / 0.13f).coerceIn(0f, 1f) else 0f) * 0.45f
        if (csh < 0.38f) return listOf(0f, 0f, wd)

        val (topG, topB) = evalDiamondColors(px, w, a, 0.25f, 0.40f)
        val (botG, botB) = evalDiamondColors(px, w, a, 0.60f, 0.75f)
        val gs = minOf(topG, botG) * 0.45f + maxOf(topG, botG) * 0.55f
        val bs = minOf(topB, botB) * 0.45f + maxOf(topB, botB) * 0.55f

        val vic = if ((wd >= 10f && gs >= 0.45f) || (wd >= 4f && gs >= 0.68f)) {
            (csh * 0.35f + ((wd - 6f) / 22f).coerceIn(0f, 1f) * 0.30f + gs * 0.35f).coerceIn(0f, 1f)
        } else 0f
        val def = if ((wd <= -10f && bs >= 0.45f) || (wd <= -4f && bs >= 0.68f)) {
            (csh * 0.35f + ((-wd - 6f) / 22f).coerceIn(0f, 1f) * 0.30f + bs * 0.35f).coerceIn(0f, 1f)
        } else 0f
        return listOf(vic, def, wd)
    }

    private fun evalDiamondColors(px: IntArray, w: Int, a: Rect, y0: Float, y1: Float): Pair<Float, Float> {
        var dt = 0; var gc = 0; var bc = 0
        forEachS(a, 0.42f, 0.58f, y0, y1) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (r >= 165 && g >= 115 && b <= 115 && (r - b) >= 60) gc++
            if (b >= 145 && (b - r) >= 18) bc++
            dt++
        }
        return if (dt == 0) 0f to 0f else ((gc.toFloat() / dt) / 0.16f).coerceIn(0f, 1f) to ((bc.toFloat() / dt) / 0.16f).coerceIn(0f, 1f)
    }

    private fun maxHorizOrangeRow(px: IntArray, w: Int, a: Rect, ry0: Float, ry1: Float): Float {
        val y0 = (a.top + (a.height() * ry0).toInt()).coerceIn(a.top, a.bottom - 1)
        val y1 = (a.top + (a.height() * ry1).toInt()).coerceIn(y0 + 1, a.bottom)
        val lx0 = (a.left + (a.width() * 0.05f).toInt()).coerceIn(a.left, a.right - 1)
        val lx1 = (a.left + (a.width() * 0.36f).toInt()).coerceIn(lx0 + 1, a.right)
        val rx0 = (a.left + (a.width() * 0.64f).toInt()).coerceIn(a.left, a.right - 1)
        val rx1 = (a.left + (a.width() * 0.95f).toInt()).coerceIn(rx0 + 1, a.right)
        var best = 0f
        var y = y0
        while (y < y1) {
            var t = 0; var oc = 0
            var x = lx0; while (x < lx1) { val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF; if (r >= 130 && (r - b) >= 38 && (r - g) >= 12) oc++; t++; x += 2 }
            x = rx0; while (x < rx1) { val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF; if (r >= 130 && (r - b) >= 38 && (r - g) >= 12) oc++; t++; x += 2 }
            if (t > 0) { val ratio = oc.toFloat() / t; if (ratio > best) best = ratio }
            y++
        }
        return best
    }

    fun hasOrangeTip(px: IntArray, w: Int, a: Rect): Boolean {
        var t = 0; var oc = 0
        forEachS(a, 0.01f, 0.34f, 0.946f, 0.994f) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (r >= 125 && (r - b) >= 40 && (r - g) >= 10) oc++
            t++
        }
        return t > 0 && oc.toFloat() / t >= 0.006f
    }

    fun evalLemon(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float): Float {
        var t = 0; var yc = 0
        forEachS(a, x0, x1, y0, y1) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (r >= 175 && g >= 165 && b <= 95 && (r - b) >= 80 && abs(r - g) <= 45) yc++; t++
        }
        return if (t == 0) 0f else ((yc.toFloat() / t) / 0.22f).coerceIn(0f, 1f)
    }

    fun evalDullYellow(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float): Float {
        var t = 0; var yc = 0
        forEachS(a, x0, x1, y0, y1) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (r >= 100 && g >= 95 && b <= 60 && (r - b) >= 70 && abs(r - g) <= 30) yc++
            t++
        }
        return if (t == 0) 0f else ((yc.toFloat() / t) / 0.22f).coerceIn(0f, 1f)
    }

    fun evalOliveOrYellow(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float): Float {
        var t = 0; var oc = 0
        forEachS(a, x0, x1, y0, y1) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (r >= 105 && g >= 100 && (r + g) / 2 - b >= 40 && abs(r - g) <= 45) oc++; t++
        }
        return if (t == 0) 0f else ((oc.toFloat() / t) / 0.35f).coerceIn(0f, 1f)
    }

    fun evalSoftYellow(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float): Float {
        var t = 0; var yc = 0
        forEachS(a, x0, x1, y0, y1) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (r >= 150 && g >= 140 && b <= 135 && (r - b) >= 32 && abs(r - g) <= 45) yc++; t++
        }
        return if (t == 0) 0f else ((yc.toFloat() / t) / 0.12f).coerceIn(0f, 1f)
    }

    fun evalOrangePill(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float): Float {
        var t = 0; var oc = 0
        forEachS(a, x0, x1, y0, y1) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (r >= 160 && (r - b) >= 60 && (r - g) >= 18) oc++; t++
        }
        return if (t == 0) 0f else ((oc.toFloat() / t) / 0.08f).coerceIn(0f, 1f)
    }

    private fun blueRatio(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float, minDiff: Int, minB: Int): Float {
        var t = 0; var bc = 0
        forEachS(a, x0, x1, y0, y1) { x, y ->
            val c = px[y * w + x]; val r = (c shr 16) and 0xFF; val b = c and 0xFF
            if (b >= minB && (b - r) >= minDiff) bc++; t++
        }
        return if (t > 0) bc.toFloat() / t else 0f
    }

    fun evalBotMenu(px: IntArray, w: Int, a: Rect): Float {
        var t = 0; var br = 0; var dk = 0
        forEachS(a, 0.52f, 0.96f, 0.89f, 0.985f) { x, y ->
            val c = px[y * w + x]
            val l = (((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)) / 3
            if (l >= 180) br++ else if (l < 85) dk++
            t++
        }
        return if (t == 0) 0f else (((br.toFloat() / t) / 0.16f).coerceIn(0f, 1f) * 0.5f + ((dk.toFloat() / t) / 0.25f).coerceIn(0f, 1f) * 0.5f)
    }

    fun meanRB(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float): Float {
        var s = 0f; var c = 0
        forEachS(a, x0, x1, y0, y1) { x, y -> val p = px[y * w + x]; s += ((p shr 16) and 0xFF) - (p and 0xFF); c++ }
        return if (c > 0) s / c else 0f
    }

    fun meanLuma(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float): Float {
        var s = 0f; var c = 0
        forEachS(a, x0, x1, y0, y1) { x, y -> val p = px[y * w + x]; s += (((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF)) / 3f; c++ }
        return if (c > 0) s / c else 0f
    }

    fun darkRatio(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float, thr: Int): Float {
        var t = 0; var d = 0
        forEachS(a, x0, x1, y0, y1) { x, y -> val p = px[y * w + x]; if ((((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF)) / 3 < thr) d++; t++ }
        return if (t > 0) d.toFloat() / t else 0f
    }

    fun brightRatio(px: IntArray, w: Int, a: Rect, x0: Float, x1: Float, y0: Float, y1: Float, thr: Int): Float {
        var t = 0; var b = 0
        forEachS(a, x0, x1, y0, y1) { x, y -> val p = px[y * w + x]; if ((((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF)) / 3 >= thr) b++; t++ }
        return if (t > 0) b.toFloat() / t else 0f
    }

    private inline fun forEachS(a: Rect, rx0: Float, rx1: Float, ry0: Float, ry1: Float, block: (Int, Int) -> Unit) {
        val x0 = (a.left + (a.width() * rx0).toInt()).coerceIn(a.left, a.right - 1)
        val x1 = (a.left + (a.width() * rx1).toInt()).coerceIn(x0 + 1, a.right)
        val y0 = (a.top + (a.height() * ry0).toInt()).coerceIn(a.top, a.bottom - 1)
        val y1 = (a.top + (a.height() * ry1).toInt()).coerceIn(y0 + 1, a.bottom)
        var y = y0; while (y < y1) { var x = x0; while (x < x1) { block(x, y); x += 2 }; y += 2 }
    }

    fun pct(v: Float): Int = (v * 100).toInt().coerceIn(0, 100)
}
// === END_OF_FILE ===
