package com.coloros.shield

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import java.util.Calendar

/**
 * Thanh timeline 24 giờ trực quan (00:00 → 24:00) hiển thị từng đoạn:
 * - Xanh ngọc (#10B981): Mở tự do (Nghỉ)
 * - Xanh chàm (#4F46E5): Nhắc nhở
 * - Đỏ hồng (#E11D48): Chặn cứng
 * Kèm vạch đánh dấu thời điểm hiện tại.
 */
class ScheduleTimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var dayActions: IntArray = IntArray(1440) { WindowAction.MINDFUL.severity }

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val markerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        style = Paint.Style.STROKE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textAlign = Paint.Align.CENTER
    }
    private val clipPath = Path()
    private val barRect = RectF()

    private val colorAllow = Color.parseColor("#10B981")
    private val colorMindful = Color.parseColor("#4F46E5")
    private val colorStrict = Color.parseColor("#E11D48")

    fun setDayActions(actions: IntArray) {
        if (actions.size == 1440) {
            dayActions = actions
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val dp = resources.displayMetrics.density
        val padH = 8f * dp
        val barTop = 6f * dp
        val barHeight = 16f * dp
        val barLeft = padH
        val barRight = width - padH
        val barWidth = (barRight - barLeft).coerceAtLeast(1f)
        val radius = barHeight / 2f

        barRect.set(barLeft, barTop, barRight, barTop + barHeight)

        clipPath.reset()
        clipPath.addRoundRect(barRect, radius, radius, Path.Direction.CW)

        canvas.save()
        canvas.clipPath(clipPath)

        var runStart = 0
        while (runStart < 1440) {
            val sev = dayActions[runStart]
            var runEnd = runStart + 1
            while (runEnd < 1440 && dayActions[runEnd] == sev) {
                runEnd++
            }
            barPaint.color = when (sev) {
                WindowAction.ALLOW.severity -> colorAllow
                WindowAction.STRICT.severity -> colorStrict
                else -> colorMindful
            }
            val x1 = barLeft + (runStart / 1440f) * barWidth
            val x2 = barLeft + (runEnd / 1440f) * barWidth
            canvas.drawRect(x1, barTop, x2 + 0.5f, barTop + barHeight, barPaint)
            runStart = runEnd
        }
        canvas.restore()

        // Vạch chỉ thời điểm hiện tại
        val nowCal = Calendar.getInstance()
        val nowMin = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        val nowX = barLeft + (nowMin / 1440f) * barWidth
        val nowCy = barTop + barHeight / 2f
        markerStrokePaint.strokeWidth = 2f * dp
        canvas.drawCircle(nowX, nowCy, 6f * dp, markerStrokePaint)
        canvas.drawCircle(nowX, nowCy, 5f * dp, markerPaint)

        // Mốc giờ 00h, 06h, 12h, 18h, 24h
        labelPaint.textSize = 10f * resources.displayMetrics.scaledDensity
        val labelY = barTop + barHeight + 15f * dp
        val ticks = listOf(0 to "00h", 360 to "06h", 720 to "12h", 1080 to "18h", 1440 to "24h")
        for ((min, text) in ticks) {
            val tx = barLeft + (min / 1440f) * barWidth
            labelPaint.textAlign = when (min) {
                0 -> Paint.Align.LEFT
                1440 -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            canvas.drawText(text, tx, labelY, labelPaint)
        }
    }
}
