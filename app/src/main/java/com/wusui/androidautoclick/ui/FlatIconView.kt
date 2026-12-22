package com.wusui.androidautoclick.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Redrawn precision 2D geometric icons for the floating control bar.
 * Uniform optical weight, crisp rounded joints, zero emoji, zero shadows.
 */
class FlatIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Kind {
        PLAY, STOP, STEP, PAUSE, PLUS, UNDO, DRAG, DELETE, RECORD, RECORD_ON,
        COLLAPSE, EXPAND, SAVE, SCHEME, PARAMS, CLOSE,
        LOCK, LOCK_ON
    }

    var kind: Kind = Kind.PLAY
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var ink: Int = 0xFF1D1D1F.toInt()
        set(value) {
            if (field != value) {
                field = value
                paint.color = value
                fill.color = value
                invalidate()
            }
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = ink
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ink
    }
    private val roundedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ink
    }
    private val path = Path()
    private val tmp = RectF()
    private val tmp2 = RectF()
    private var lastCornerRadius = -1f

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val s = minOf(w, h)
        if (s <= 0f) return

        val pad = s * 0.17f
        val l = (w - s) / 2f + pad
        val t = (h - s) / 2f + pad
        val r = l + s - 2f * pad
        val b = t + s - 2f * pad
        val box = r - l
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val stroke = (s * 0.088f).coerceAtLeast(1.8f)

        paint.strokeWidth = stroke
        paint.color = ink
        paint.style = Paint.Style.STROKE
        fill.color = ink
        roundedFill.color = ink
        val cr = (s * 0.07f).coerceAtLeast(1.5f)
        if (cr != lastCornerRadius) {
            lastCornerRadius = cr
            roundedFill.pathEffect = CornerPathEffect(cr)
        }
        path.reset()

        when (kind) {
            Kind.PLAY -> {
                // Optically centered rounded play triangle
                val leftX = l + box * 0.22f
                val rightX = r - box * 0.10f
                val topY = t + box * 0.10f
                val botY = b - box * 0.10f
                path.moveTo(leftX, topY)
                path.lineTo(rightX, cy)
                path.lineTo(leftX, botY)
                path.close()
                canvas.drawPath(path, roundedFill)
            }

            Kind.STOP -> {
                // Clean rounded square
                val m = box * 0.14f
                tmp.set(l + m, t + m, r - m, b - m)
                val rad = box * 0.18f
                canvas.drawRoundRect(tmp, rad, rad, fill)
            }

            Kind.STEP -> {
                // Rounded play triangle + vertical stop bar
                val leftX = l + box * 0.10f
                val tipX = r - box * 0.30f
                val topY = t + box * 0.14f
                val botY = b - box * 0.14f
                path.moveTo(leftX, topY)
                path.lineTo(tipX, cy)
                path.lineTo(leftX, botY)
                path.close()
                canvas.drawPath(path, roundedFill)
                val barX = r - box * 0.14f
                canvas.drawLine(barX, topY + stroke * 0.3f, barX, botY - stroke * 0.3f, paint)
            }

            Kind.PAUSE -> {
                // Two rounded vertical pills
                val barW = box * 0.22f
                val gap = box * 0.14f
                val topY = t + box * 0.12f
                val botY = b - box * 0.12f
                val rad = barW * 0.45f
                tmp.set(cx - gap - barW, topY, cx - gap, botY)
                canvas.drawRoundRect(tmp, rad, rad, fill)
                tmp.set(cx + gap, topY, cx + gap + barW, botY)
                canvas.drawRoundRect(tmp, rad, rad, fill)
            }

            Kind.PLUS -> {
                val m = box * 0.12f
                canvas.drawLine(cx, t + m, cx, b - m, paint)
                canvas.drawLine(l + m, cy, r - m, cy, paint)
            }

            Kind.UNDO -> {
                // Smooth curved counter-clockwise return arrow
                val arcM = box * 0.14f
                tmp.set(l + arcM, t + arcM, r - arcM, b - arcM)
                canvas.drawArc(tmp, -150f, 260f, false, paint)
                val headX = l + arcM + (r - l - 2f * arcM) * 0.08f
                val headY = t + arcM + (b - t - 2f * arcM) * 0.26f
                val arm = box * 0.24f
                path.moveTo(headX - arm * 0.15f, headY - arm * 0.92f)
                path.lineTo(headX, headY)
                path.lineTo(headX + arm * 0.95f, headY - arm * 0.10f)
                canvas.drawPath(path, paint)
            }

            Kind.DRAG -> {
                // Precision horizontal drag gesture: two nodes connected by arrow path
                val leftX = l + box * 0.14f
                val rightX = r - box * 0.14f
                val arrow = box * 0.20f
                canvas.drawLine(leftX + box * 0.12f, cy, rightX - box * 0.04f, cy, paint)
                canvas.drawCircle(leftX + box * 0.08f, cy, stroke * 1.15f, fill)
                path.moveTo(rightX - arrow, cy - arrow * 0.85f)
                path.lineTo(rightX, cy)
                path.lineTo(rightX - arrow, cy + arrow * 0.85f)
                canvas.drawPath(path, paint)
            }

            Kind.DELETE -> {
                // Clean minimalist trash can icon
                val topY = t + box * 0.24f
                val botY = b - box * 0.10f
                canvas.drawLine(l + box * 0.12f, topY, r - box * 0.12f, topY, paint)
                // Handle
                tmp.set(cx - box * 0.16f, t + box * 0.10f, cx + box * 0.16f, topY)
                canvas.drawRoundRect(tmp, stroke * 0.6f, stroke * 0.6f, paint)
                // Bin body
                path.moveTo(l + box * 0.22f, topY)
                path.lineTo(l + box * 0.27f, botY)
                path.lineTo(r - box * 0.27f, botY)
                path.lineTo(r - box * 0.22f, topY)
                canvas.drawPath(path, paint)
                // Inner rib
                canvas.drawLine(cx, topY + box * 0.18f, cx, botY - box * 0.14f, paint)
            }

            Kind.RECORD, Kind.RECORD_ON -> {
                val outerR = box * 0.40f
                canvas.drawCircle(cx, cy, outerR, paint)
                if (kind == Kind.RECORD_ON) {
                    canvas.drawCircle(cx, cy, outerR * 0.56f, fill)
                } else {
                    canvas.drawCircle(cx, cy, outerR * 0.30f, fill)
                }
            }

            Kind.COLLAPSE -> {
                val m = box * 0.16f
                val lift = box * 0.14f
                path.moveTo(l + m, cy + lift)
                path.lineTo(cx, cy - lift)
                path.lineTo(r - m, cy + lift)
                canvas.drawPath(path, paint)
            }

            Kind.EXPAND -> {
                val m = box * 0.16f
                val lift = box * 0.14f
                path.moveTo(l + m, cy - lift)
                path.lineTo(cx, cy + lift)
                path.lineTo(r - m, cy - lift)
                canvas.drawPath(path, paint)
            }

            Kind.SAVE -> {
                // Crisp modern save disk with chamfered corner & shutter
                val m = box * 0.10f
                val x0 = l + m
                val y0 = t + m
                val x1 = r - m
                val y1 = b - m
                val cut = box * 0.22f
                path.moveTo(x0, y0)
                path.lineTo(x1 - cut, y0)
                path.lineTo(x1, y0 + cut)
                path.lineTo(x1, y1)
                path.lineTo(x0, y1)
                path.close()
                canvas.drawPath(path, paint)
                // Top label slot
                tmp.set(x0 + box * 0.18f, y0, x1 - box * 0.26f, y0 + box * 0.26f)
                canvas.drawRect(tmp, paint)
                // Bottom write area
                tmp2.set(x0 + box * 0.18f, cy + box * 0.06f, x1 - box * 0.18f, y1)
                canvas.drawRect(tmp2, paint)
            }

            Kind.SCHEME -> {
                // Layered cards / schemes list icon
                val m = box * 0.12f
                val dotR = stroke * 0.65f
                val lineStart = l + m + box * 0.22f
                val ys = floatArrayOf(t + box * 0.24f, cy, b - box * 0.24f)
                for (y in ys) {
                    canvas.drawCircle(l + m + dotR, y, dotR, fill)
                    canvas.drawLine(lineStart, y, r - m, y, paint)
                }
            }

            Kind.PARAMS -> {
                // 8-tooth precision gear
                val innerR = box * 0.17f
                val ringR = box * 0.30f
                val toothOut = box * 0.42f
                canvas.drawCircle(cx, cy, innerR, paint)
                canvas.drawCircle(cx, cy, ringR, paint)
                for (i in 0 until 8) {
                    val rad = Math.toRadians(i * 45.0)
                    val c = cos(rad).toFloat()
                    val sn = sin(rad).toFloat()
                    canvas.drawLine(
                        cx + c * ringR, cy + sn * ringR,
                        cx + c * toothOut, cy + sn * toothOut,
                        paint
                    )
                }
            }

            Kind.CLOSE -> {
                val m = box * 0.18f
                canvas.drawLine(l + m, t + m, r - m, b - m, paint)
                canvas.drawLine(r - m, t + m, l + m, b - m, paint)
            }

            Kind.LOCK, Kind.LOCK_ON -> {
                val bodyTop = t + box * 0.44f
                val bodyBot = b - box * 0.10f
                val bodyL = l + box * 0.16f
                val bodyR = r - box * 0.16f
                tmp.set(bodyL, bodyTop, bodyR, bodyBot)
                val bodyRad = box * 0.12f
                canvas.drawRoundRect(tmp, bodyRad, bodyRad, paint)

                val shL = l + box * 0.29f
                val shR = r - box * 0.29f
                val shTop = t + box * 0.10f
                val shArcH = (shR - shL)
                tmp2.set(shL, shTop, shR, shTop + shArcH)
                if (kind == Kind.LOCK_ON) {
                    canvas.drawArc(tmp2, 180f, 180f, false, paint)
                    canvas.drawLine(shL, shTop + shArcH / 2f, shL, bodyTop, paint)
                    canvas.drawLine(shR, shTop + shArcH / 2f, shR, bodyTop, paint)
                    canvas.drawCircle(cx, (bodyTop + bodyBot) / 2f, stroke * 0.85f, fill)
                } else {
                    canvas.drawArc(tmp2, 200f, 160f, false, paint)
                    canvas.drawLine(shL, shTop + shArcH / 2f, shL, bodyTop, paint)
                }
            }
        }
    }
}
