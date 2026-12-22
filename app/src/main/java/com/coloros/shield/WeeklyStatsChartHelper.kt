package com.coloros.shield

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/**
 * Vẽ biểu đồ cột 7 ngày gần nhất (lần tự chủ / phút đã mở) theo phong cách thẻ bo tròn của ColorOS Shield.
 */
object WeeklyStatsChartHelper {

    fun render(
        context: Context,
        chartContainer: LinearLayout,
        summaryTextView: TextView,
        points: List<DailyStatPoint>,
        showTurnBacks: Boolean
    ) {
        chartContainer.removeAllViews()
        if (points.isEmpty()) return

        val totalTurnBacks = points.sumOf { it.turnBacks }
        val totalMinutes = points.sumOf { it.minutesUsed }
        val totalBlocks = points.sumOf { it.blocks }
        summaryTextView.text = context.getString(
            R.string.weekly_stats_summary,
            totalTurnBacks,
            totalMinutes,
            totalBlocks
        )

        val maxValue = points.maxOf { if (showTurnBacks) it.turnBacks else it.minutesUsed }.coerceAtLeast(1)
        val density = context.resources.displayMetrics.density
        val maxBarPx = (78 * density).toInt()
        val minBarPx = (6 * density).toInt()
        val barWidthPx = (18 * density).toInt()
        val barRadiusPx = 6 * density

        val accentColor = ContextCompat.getColor(
            context,
            if (showTurnBacks) R.color.accent_primary else R.color.group_amber
        )
        val emptyColor = ContextCompat.getColor(context, R.color.divider_soft)
        val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
        val textSecondary = ContextCompat.getColor(context, R.color.text_secondary)

        for (point in points) {
            val value = if (showTurnBacks) point.turnBacks else point.minutesUsed
            val isToday = point.label == "Nay"

            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }

            val valueTv = TextView(context).apply {
                text = if (showTurnBacks) value.toString() else "${value}p"
                textSize = 10.5f
                setTextColor(if (value > 0) textPrimary else textSecondary)
                setTypeface(null, if (isToday) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
            }

            val barHeightPx = if (value <= 0) {
                minBarPx
            } else {
                ((value.toFloat() / maxValue.toFloat()) * maxBarPx).toInt().coerceIn(minBarPx, maxBarPx)
            }

            val barView = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(barWidthPx, barHeightPx).apply {
                    topMargin = (4 * density).toInt()
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = barRadiusPx
                    setColor(if (value > 0) accentColor else emptyColor)
                }
            }

            val dayTv = TextView(context).apply {
                text = point.label
                textSize = 10f
                setTextColor(if (isToday) accentColor else textSecondary)
                setTypeface(null, if (isToday) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (4 * density).toInt()
                }
            }

            column.addView(valueTv)
            column.addView(barView)
            column.addView(dayTv)
            chartContainer.addView(column)
        }
    }
}
