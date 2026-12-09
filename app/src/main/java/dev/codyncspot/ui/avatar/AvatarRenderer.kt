// Source: leepokai/Codync v2.58.3, Apache-2.0,
// apps/ios/Kit/Sources/CodyncKit/Design/CharacterAvatar.swift (DottedBody, GroupAvatar, AvatarWithStatus).
// Ported and modified: cached Canvas drawing with reused paints/ink and Spot resource colors.
@file:Suppress("MagicNumber") // Upstream pose, composition and badge proportions.

package dev.codyncspot.ui.avatar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import dev.codyncspot.R
import dev.codyncspot.model.BotStatus
import dev.codyncspot.model.BotSummary
import kotlin.math.PI
import kotlin.math.round
import kotlin.math.sin

internal class AvatarRenderer(private val context: Context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = AvatarInk()
    private var bot: BotSummary? = null
    private var geometry: AvatarGeometry? = null
    private var members = emptyList<AvatarRenderer>()
    private var memberCount = 0
    private var more = ""
    private var cachedSize = -1f
    private val centers = FloatArray(9)
    private val textColor = context.getColor(R.color.spot_text)
    private val background = context.getColor(R.color.spot_background)
    private val warning = context.getColor(R.color.spot_dot_needs_you)
    private val onWarning = context.getColor(R.color.spot_on_warning)

    // Shell-only pose; status and badges retain their normal meaning.
    internal var waiting = false
    val moving: Boolean
        get() {
            if (waiting) return true
            if (AvatarMood.of(bot?.status ?: BotStatus.IDLE) != AvatarMood.IDLE) return true
            for (member in members) if (member.moving) return true
            return false
        }

    fun bind(value: BotSummary, roster: List<BotSummary> = emptyList()) {
        val changed = bot?.shape != value.shape
        bot = value
        if (changed || geometry == null) geometry = AvatarGeometry(value.shape)
        memberCount = roster.size
        more = context.getString(R.string.avatar_group_more, memberCount - 3)
        members = roster.take(if (memberCount > 4) 3 else 4).map { member ->
            AvatarRenderer(context).apply { bind(member.copy(isGroup = false)) }
        }
    }

    fun draw(canvas: Canvas, size: Float, seconds: Double, animate: Boolean, badge: Boolean = true) {
        val value = bot ?: return
        if (members.isEmpty()) {
            drawCharacter(canvas, size, seconds, animate, value)
        } else {
            for (slot in members.indices) {
                val index = if (memberCount == 2) 1 - slot else slot
                val scale = when (memberCount) { 1 -> 1f
                    2 -> .66f
                    3 -> .55f
                    else -> .5f }
                val side = size * scale
                val right = size - side
                val x = groupX(index, right)
                val y = groupY(index, right)
                val save = canvas.save()
                canvas.translate(x, y)
                members[index].draw(canvas, side, seconds, animate, false)
                canvas.restoreToCount(save)
            }
            if (memberCount > 4) {
                paint.color = textColor
                paint.alpha = 255
                paint.textSize = size * .24f
                paint.textAlign = Paint.Align.CENTER
                paint.isFakeBoldText = true
                canvas.drawText(more, size * .75f, size * .75f - (paint.ascent() + paint.descent()) / 2, paint)
                paint.isFakeBoldText = false
            }
        }
        if (badge && value.status == BotStatus.NEEDS_YOU) drawBadge(canvas, size, value.lead)
    }

    private fun groupX(index: Int, right: Float): Float =
        when {
            memberCount == 1 -> 0f
            memberCount == 2 -> if (index == 1) right else 0f
            memberCount == 3 && index == 0 -> right / 2
            memberCount == 3 -> if (index == 2) right else 0f
            else -> if (index % 2 == 1) right else 0f
        }

    private fun groupY(index: Int, right: Float): Float =
        when (memberCount) {
            1 -> 0f
            2 -> if (index == 1) 0f else right
            3 -> if (index == 0) 0f else right
            else -> if (index < 2) 0f else right
        }

    private fun drawCharacter(canvas: Canvas, size: Float, seconds: Double, animate: Boolean, value: BotSummary) {
        val mood = AvatarMood.of(value.status)
        val t = if (animate) seconds else 0.0
        val yaw = if (waiting) -.7 + .18 * sin(t * 2 * PI / 8) else if (mood == AvatarMood.WORKING) t * 1.4 else -.7
        val glance = glance(mood, t)
        val blink = animate && blinking(mood, t)
        val phase = if (mood == AvatarMood.NEEDS_YOU) t * 5 else Double.NaN
        val cells = geometry?.cells ?: return
        if (cachedSize != size) {
            cachedSize = size
            for (i in centers.indices) centers[i] = (i + .5f) * size / 9
        }
        for (index in cells.indices) {
            if (cells[index]) {
                val row = index / 9
                val col = index % 9
                ink.update(row, col, size, yaw, glance, blink, phase)
                if (!ink.eye) drawInk(canvas, centers[col], centers[row], value)
            }
        }
    }

    private fun glance(mood: AvatarMood, t: Double): Int =
        when {
            waiting -> round(sin(t * 2 * PI / 8)).toInt()
            mood == AvatarMood.WORKING -> round(sin(t * 2 * PI / 3.2) * 1.4).toInt()
            else -> 0
        }

    private fun blinking(mood: AvatarMood, t: Double): Boolean {
        val phase = t % 4.7
        return if (waiting) phase >= 3.5 && phase <= 3.65 else mood != AvatarMood.IDLE && (t / 4.7) % 1 < .035
    }

    private fun drawInk(canvas: Canvas, x: Float, y: Float, value: BotSummary) {
        paint.color = textColor
        paint.alpha = (ink.ink * 255).toInt()
        canvas.drawCircle(x, y, ink.radius, paint)
        if (ink.tint > 0) {
            paint.color = AvatarPalette.color(value.color)
            paint.alpha = (ink.tint * 255).toInt()
            canvas.drawCircle(x, y, ink.radius, paint)
        }
    }

    private fun drawBadge(canvas: Canvas, size: Float, lead: Boolean) {
        val radius = size * .09f
        val x = size - radius
        val y = if (lead) radius else size - radius
        paint.color = background
        paint.alpha = 255
        canvas.drawCircle(x, y, radius + 1, paint)
        paint.color = warning
        canvas.drawCircle(x, y, radius, paint)
        paint.color = onWarning
        paint.textSize = size * .1f
        paint.textAlign = Paint.Align.CENTER
        paint.isFakeBoldText = true
        canvas.drawText("!", x, y - (paint.ascent() + paint.descent()) / 2, paint)
        paint.isFakeBoldText = false
    }
}
