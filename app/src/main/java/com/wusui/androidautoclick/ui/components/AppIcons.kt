package com.wusui.androidautoclick.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wusui.androidautoclick.ui.AppColors
import kotlin.math.cos
import kotlin.math.sin

/**
 * Custom redrawn geometric vector icons for all in-app UI, menu items, and controls.
 */
enum class AppIconKind {
    MENU,
    CLOSE,
    BACK,
    CHEVRON_RIGHT,
    CHECK,
    HELP,
    PLAY,
    STOP,
    PERMISSIONS,
    CLICK_METHOD,
    RECIPES,
    LIBRARY,
    TIMER,
    RADAR,
    RHYTHM,
    CONTROL_BAR,
    LOG,
    LANGUAGE,
    TROUBLE,
    ABOUT,
    PLUS,
    MINUS,
    IMPORT,
    EXPORT
}

@Composable
fun AppIcon(
    kind: AppIconKind,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    tint: Color = AppColors.text()
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val s = minOf(w, h)
        if (s <= 0f) return@Canvas
        val pad = s * 0.14f
        val l = (w - s) / 2f + pad
        val t = (h - s) / 2f + pad
        val r = l + s - 2f * pad
        val b = t + s - 2f * pad
        val box = r - l
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val sw = (s * 0.095f).coerceAtLeast(1.6f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (kind) {
            AppIconKind.MENU -> {
                val inset = box * 0.06f
                val y1 = t + box * 0.22f
                val y2 = cy
                val y3 = b - box * 0.22f
                drawLine(tint, Offset(l + inset, y1), Offset(r - inset, y1), sw, StrokeCap.Round)
                drawLine(tint, Offset(l + inset, y2), Offset(r - inset - box * 0.14f, y2), sw, StrokeCap.Round)
                drawLine(tint, Offset(l + inset, y3), Offset(r - inset, y3), sw, StrokeCap.Round)
            }

            AppIconKind.CLOSE -> {
                val m = box * 0.18f
                drawLine(tint, Offset(l + m, t + m), Offset(r - m, b - m), sw, StrokeCap.Round)
                drawLine(tint, Offset(r - m, t + m), Offset(l + m, b - m), sw, StrokeCap.Round)
            }

            AppIconKind.BACK -> {
                val p = Path().apply {
                    moveTo(cx + box * 0.16f, t + box * 0.16f)
                    lineTo(cx - box * 0.18f, cy)
                    lineTo(cx + box * 0.16f, b - box * 0.16f)
                }
                drawPath(p, tint, style = stroke)
            }

            AppIconKind.CHEVRON_RIGHT -> {
                val p = Path().apply {
                    moveTo(cx - box * 0.12f, t + box * 0.20f)
                    lineTo(cx + box * 0.16f, cy)
                    lineTo(cx - box * 0.12f, b - box * 0.20f)
                }
                drawPath(p, tint, style = stroke)
            }

            AppIconKind.CHECK -> {
                val p = Path().apply {
                    moveTo(l + box * 0.14f, cy + box * 0.02f)
                    lineTo(cx - box * 0.06f, b - box * 0.22f)
                    lineTo(r - box * 0.12f, t + box * 0.22f)
                }
                drawPath(p, tint, style = stroke)
            }

            AppIconKind.HELP -> {
                // Clean question mark "?"
                val arcR = box * 0.22f
                val arcTop = t + box * 0.12f
                val p = Path().apply {
                    moveTo(cx - arcR * 0.88f, arcTop + arcR * 0.72f)
                    cubicTo(
                        cx - arcR * 0.90f, arcTop - arcR * 0.10f,
                        cx + arcR * 0.98f, arcTop - arcR * 0.10f,
                        cx + arcR * 0.92f, arcTop + arcR * 0.72f
                    )
                    cubicTo(
                        cx + arcR * 0.88f, arcTop + arcR * 1.32f,
                        cx, arcTop + arcR * 1.38f,
                        cx, cy + box * 0.13f
                    )
                }
                drawPath(p, tint, style = stroke)
                drawCircle(tint, radius = sw * 0.68f, center = Offset(cx, b - box * 0.14f))
            }

            AppIconKind.PLAY -> {
                val p = Path().apply {
                    moveTo(l + box * 0.22f, t + box * 0.12f)
                    lineTo(r - box * 0.10f, cy)
                    lineTo(l + box * 0.22f, b - box * 0.12f)
                    close()
                }
                drawPath(p, tint)
            }

            AppIconKind.STOP -> {
                val m = box * 0.16f
                val sz = box - 2f * m
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(l + m, t + m),
                    size = Size(sz, sz),
                    cornerRadius = CornerRadius(sz * 0.22f, sz * 0.22f)
                )
            }

            AppIconKind.PERMISSIONS -> {
                // Precision shield with check
                val p = Path().apply {
                    moveTo(cx, t + box * 0.06f)
                    lineTo(r - box * 0.12f, t + box * 0.22f)
                    lineTo(r - box * 0.12f, cy + box * 0.08f)
                    cubicTo(
                        r - box * 0.12f, b - box * 0.14f,
                        cx + box * 0.14f, b - box * 0.06f,
                        cx, b - box * 0.04f
                    )
                    cubicTo(
                        cx - box * 0.14f, b - box * 0.06f,
                        l + box * 0.12f, b - box * 0.14f,
                        l + box * 0.12f, cy + box * 0.08f
                    )
                    lineTo(l + box * 0.12f, t + box * 0.22f)
                    close()
                }
                drawPath(p, tint, style = stroke)
                val ck = Path().apply {
                    moveTo(cx - box * 0.14f, cy + box * 0.02f)
                    lineTo(cx - box * 0.02f, cy + box * 0.14f)
                    lineTo(cx + box * 0.16f, cy - box * 0.08f)
                }
                drawPath(ck, tint, style = stroke)
            }

            AppIconKind.CLICK_METHOD -> {
                // Concentric tap ripple + precision dot
                drawCircle(tint, radius = box * 0.42f, center = Offset(cx, cy), style = stroke)
                drawCircle(tint, radius = box * 0.21f, center = Offset(cx, cy), style = stroke)
                drawCircle(tint, radius = sw * 0.72f, center = Offset(cx, cy))
            }

            AppIconKind.RECIPES -> {
                // 4-point spark star
                val outer = box * 0.44f
                val inner = box * 0.14f
                val p = Path().apply {
                    moveTo(cx, cy - outer)
                    quadraticTo(cx + inner * 0.4f, cy - inner * 0.4f, cx + outer, cy)
                    quadraticTo(cx + inner * 0.4f, cy + inner * 0.4f, cx, cy + outer)
                    quadraticTo(cx - inner * 0.4f, cy + inner * 0.4f, cx - outer, cy)
                    quadraticTo(cx - inner * 0.4f, cy - inner * 0.4f, cx, cy - outer)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            AppIconKind.LIBRARY -> {
                // Clean folder icon
                val p = Path().apply {
                    moveTo(l + box * 0.08f, t + box * 0.22f)
                    lineTo(l + box * 0.38f, t + box * 0.22f)
                    lineTo(l + box * 0.48f, t + box * 0.34f)
                    lineTo(r - box * 0.08f, t + box * 0.34f)
                    lineTo(r - box * 0.08f, b - box * 0.14f)
                    lineTo(l + box * 0.08f, b - box * 0.14f)
                    close()
                }
                drawPath(p, tint, style = stroke)
            }

            AppIconKind.TIMER -> {
                // Stopwatch
                val rad = box * 0.36f
                val centerY = cy + box * 0.06f
                drawCircle(tint, radius = rad, center = Offset(cx, centerY), style = stroke)
                drawLine(tint, Offset(cx - box * 0.12f, t + box * 0.08f), Offset(cx + box * 0.12f, t + box * 0.08f), sw, StrokeCap.Round)
                drawLine(tint, Offset(cx, centerY), Offset(cx, centerY - rad * 0.56f), sw, StrokeCap.Round)
                drawLine(tint, Offset(cx, centerY), Offset(cx + rad * 0.42f, centerY + rad * 0.12f), sw, StrokeCap.Round)
            }

            AppIconKind.RADAR -> {
                // Precision crosshair radar
                val rad = box * 0.32f
                drawCircle(tint, radius = rad, center = Offset(cx, cy), style = stroke)
                drawLine(tint, Offset(cx, t + box * 0.06f), Offset(cx, cy - rad * 0.52f), sw, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy + rad * 0.52f), Offset(cx, b - box * 0.06f), sw, StrokeCap.Round)
                drawLine(tint, Offset(l + box * 0.06f, cy), Offset(cx - rad * 0.52f, cy), sw, StrokeCap.Round)
                drawLine(tint, Offset(cx + rad * 0.52f, cy), Offset(r - box * 0.06f, cy), sw, StrokeCap.Round)
                drawCircle(tint, radius = sw * 0.65f, center = Offset(cx, cy))
            }

            AppIconKind.RHYTHM -> {
                // Pulse rhythm wave
                val p = Path().apply {
                    moveTo(l + box * 0.06f, cy)
                    lineTo(l + box * 0.24f, cy)
                    lineTo(l + box * 0.38f, t + box * 0.16f)
                    lineTo(cx + box * 0.06f, b - box * 0.16f)
                    lineTo(r - box * 0.24f, cy - box * 0.12f)
                    lineTo(r - box * 0.06f, cy)
                }
                drawPath(p, tint, style = stroke)
            }

            AppIconKind.CONTROL_BAR -> {
                // Horizontal sliders
                val x0 = l + box * 0.10f
                val x1 = r - box * 0.10f
                val yTop = t + box * 0.28f
                val yBot = b - box * 0.28f
                val knobR = box * 0.10f
                val k1 = l + box * 0.36f
                val k2 = r - box * 0.34f
                drawLine(tint, Offset(x0, yTop), Offset(k1 - knobR, yTop), sw, StrokeCap.Round)
                drawLine(tint, Offset(k1 + knobR, yTop), Offset(x1, yTop), sw, StrokeCap.Round)
                drawCircle(tint, radius = knobR, center = Offset(k1, yTop), style = stroke)
                drawLine(tint, Offset(x0, yBot), Offset(k2 - knobR, yBot), sw, StrokeCap.Round)
                drawLine(tint, Offset(k2 + knobR, yBot), Offset(x1, yBot), sw, StrokeCap.Round)
                drawCircle(tint, radius = knobR, center = Offset(k2, yBot), style = stroke)
            }

            AppIconKind.LOG -> {
                // Document / run history lines
                val m = box * 0.14f
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(l + m, t + box * 0.08f),
                    size = Size(box - 2f * m, box - box * 0.16f),
                    cornerRadius = CornerRadius(box * 0.12f, box * 0.12f),
                    style = stroke
                )
                drawLine(tint, Offset(l + box * 0.28f, cy - box * 0.14f), Offset(r - box * 0.28f, cy - box * 0.14f), sw, StrokeCap.Round)
                drawLine(tint, Offset(l + box * 0.28f, cy + box * 0.04f), Offset(r - box * 0.28f, cy + box * 0.04f), sw, StrokeCap.Round)
                drawLine(tint, Offset(l + box * 0.28f, cy + box * 0.22f), Offset(cx + box * 0.06f, cy + box * 0.22f), sw, StrokeCap.Round)
            }

            AppIconKind.LANGUAGE -> {
                // Globe
                val rad = box * 0.40f
                drawCircle(tint, radius = rad, center = Offset(cx, cy), style = stroke)
                drawLine(tint, Offset(cx - rad, cy), Offset(cx + rad, cy), sw * 0.85f, StrokeCap.Round)
                drawOval(
                    color = tint,
                    topLeft = Offset(cx - rad * 0.48f, cy - rad),
                    size = Size(rad * 0.96f, rad * 2f),
                    style = Stroke(width = sw * 0.85f)
                )
            }

            AppIconKind.TROUBLE -> {
                // Precision gear / diagnostics
                val innerR = box * 0.15f
                val ringR = box * 0.28f
                val outR = box * 0.41f
                drawCircle(tint, radius = innerR, center = Offset(cx, cy), style = stroke)
                drawCircle(tint, radius = ringR, center = Offset(cx, cy), style = stroke)
                for (i in 0 until 6) {
                    val a = Math.toRadians(i * 60.0)
                    val c = cos(a).toFloat()
                    val sn = sin(a).toFloat()
                    drawLine(
                        tint,
                        Offset(cx + c * ringR, cy + sn * ringR),
                        Offset(cx + c * outR, cy + sn * outR),
                        sw,
                        StrokeCap.Round
                    )
                }
            }

            AppIconKind.ABOUT -> {
                val rad = box * 0.40f
                drawCircle(tint, radius = rad, center = Offset(cx, cy), style = stroke)
                drawCircle(tint, radius = sw * 0.65f, center = Offset(cx, cy - box * 0.15f))
                drawLine(tint, Offset(cx, cy - box * 0.01f), Offset(cx, cy + box * 0.22f), sw, StrokeCap.Round)
            }

            AppIconKind.PLUS -> {
                val m = box * 0.16f
                drawLine(tint, Offset(cx, t + m), Offset(cx, b - m), sw, StrokeCap.Round)
                drawLine(tint, Offset(l + m, cy), Offset(r - m, cy), sw, StrokeCap.Round)
            }

            AppIconKind.MINUS -> {
                val m = box * 0.16f
                drawLine(tint, Offset(l + m, cy), Offset(r - m, cy), sw, StrokeCap.Round)
            }

            AppIconKind.IMPORT -> {
                val m = box * 0.14f
                drawLine(tint, Offset(cx, t + m), Offset(cx, cy + box * 0.12f), sw, StrokeCap.Round)
                val arrow = Path().apply {
                    moveTo(cx - box * 0.18f, cy - box * 0.04f)
                    lineTo(cx, cy + box * 0.14f)
                    lineTo(cx + box * 0.18f, cy - box * 0.04f)
                }
                drawPath(arrow, tint, style = stroke)
                val tray = Path().apply {
                    moveTo(l + m, cy + box * 0.14f)
                    lineTo(l + m, b - m)
                    lineTo(r - m, b - m)
                    lineTo(r - m, cy + box * 0.14f)
                }
                drawPath(tray, tint, style = stroke)
            }

            AppIconKind.EXPORT -> {
                val m = box * 0.14f
                drawLine(tint, Offset(cx, cy + box * 0.12f), Offset(cx, t + m), sw, StrokeCap.Round)
                val arrow = Path().apply {
                    moveTo(cx - box * 0.18f, t + m + box * 0.18f)
                    lineTo(cx, t + m)
                    lineTo(cx + box * 0.18f, t + m + box * 0.18f)
                }
                drawPath(arrow, tint, style = stroke)
                val tray = Path().apply {
                    moveTo(l + m, cy + box * 0.14f)
                    lineTo(l + m, b - m)
                    lineTo(r - m, b - m)
                    lineTo(r - m, cy + box * 0.14f)
                }
                drawPath(tray, tint, style = stroke)
            }
        }
    }
}
