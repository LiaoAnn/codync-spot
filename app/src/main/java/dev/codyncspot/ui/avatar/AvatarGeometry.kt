// Source: leepokai/Codync v2.58.3, Apache-2.0,
// apps/ios/Kit/Sources/CodyncKit/Design/CharacterAvatar.swift (CharacterShape and grid).
// Ported and modified: normalized Canvas paths sampled once, fixed 9x9 at every size.
// SwiftUI continuous corners use Canvas round corners; the 9x9 membership is tested.
@file:Suppress("MagicNumber") // Upstream normalized path coordinates and 9x9 grid constants.

package dev.codyncspot.ui.avatar

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import dev.codyncspot.model.AvatarShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class AvatarGeometry(shape: AvatarShape) {
    val cells = BooleanArray(81)

    init {
        val path = silhouette(shape)
        val region = Region()
        region.setPath(path, Region(-100, -100, 1100, 1100))
        for (row in 0..8) {
            for (col in 0..8) {
                cells[row * 9 + col] = region.contains(((col + 0.5) * 100).toInt(), ((row + 0.5) * 100).toInt())
            }
        }
    }

    fun mask(): String =
        (0..8).joinToString("/") { row ->
            (0..8).joinToString("") { col -> if (cells[row * 9 + col]) "#" else "." }
        }

    private fun silhouette(shape: AvatarShape): Path {
        val p = Path()
        when (shape) {
            AvatarShape.PEBBLE -> p.addOval(0f, 90f, 900f, 810f, Path.Direction.CW)
            AvatarShape.SQUIRCLE -> p.addRoundRect(36f, 36f, 864f, 864f, 270f, 270f, Path.Direction.CW)
            AvatarShape.TABLET -> p.addRoundRect(126f, 0f, 774f, 900f, 198f, 198f, Path.Direction.CW)
            AvatarShape.WEDGE -> {
                p.moveTo(450f, 36f)
                p.quadTo(810f, 360f, 882f, 774f)
                p.quadTo(450f, 936f, 18f, 774f)
                p.quadTo(90f, 360f, 450f, 36f)
                p.close()
            }
            AvatarShape.HEX -> {
                for (i in 0..5) {
                    val a = i * PI / 3 - PI / 2
                    val x = (450 + cos(a) * 441).toFloat()
                    val y = (450 + sin(a) * 441).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                val stroke = Paint().apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 72f
                    strokeJoin = Paint.Join.ROUND
                }
                val edge = Path()
                stroke.getFillPath(p, edge)
                p.op(edge, Path.Op.UNION)
            }
            AvatarShape.CLOUD -> {
                p.addOval(0f, 270f, 495f, 765f, Path.Direction.CW)
                p.addOval(405f, 270f, 900f, 765f, Path.Direction.CW)
                p.addOval(162f, 72f, 738f, 648f, Path.Direction.CW)
                p.addRoundRect(90f, 450f, 810f, 765f, 135f, 135f, Path.Direction.CW)
            }
            AvatarShape.TEARDROP -> {
                p.moveTo(450f, 0f)
                p.cubicTo(558f, 180f, 846f, 342f, 846f, 558f)
                p.arcTo(RectF(54f, 162f, 846f, 954f), 0f, 180f, false)
                p.cubicTo(54f, 342f, 342f, 180f, 450f, 0f)
                p.close()
            }
            AvatarShape.BLOB -> {
                for (i in 0..64) {
                    val a = i.toDouble() / 64 * 2 * PI
                    val r = 0.46 + 0.035 * sin(a * 3 + 0.6)
                    val x = (450 + cos(a) * 900 * r).toFloat()
                    val y = (450 + sin(a) * 900 * r).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
        }
        return p
    }
}
