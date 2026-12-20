/*
 *  Copyright (C) 2004-2025 Savoir-faire Linux Inc.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cx.ring.views

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.min

/**
 * Lays the call buttons out in rows of equal-width cells, at most [columnCount] per row,
 * skipping hidden buttons. Every cell always fits the screen width, whatever appears
 * or disappears during the call.
 */
class CustomGridLayout(context: Context?, attrs: AttributeSet?, defStyle: Int) :
    ViewGroup(context, attrs, defStyle) {

    constructor(context: Context?, attrs: AttributeSet?) : this(context, attrs, 0)
    constructor(context: Context?) : this(context, null)

    var columnCount: Int = attrs?.getAttributeIntValue("http://schemas.android.com/apk/res/android", "columnCount", 5)
        ?.takeIf { it > 0 } ?: 5
        set(value) { field = max(1, value); requestLayout() }

    private fun visibleChildren(): List<View> =
        (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }

    private fun columns(count: Int) = max(1, min(columnCount, count))

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val children = visibleChildren()
        val cols = columns(children.size)
        val inner = max(0, width - paddingLeft - paddingRight)
        val cell = inner / cols
        var height = paddingTop + paddingBottom
        children.chunked(cols).forEach { row ->
            var rowHeight = 0
            for (child in row) {
                child.measure(
                    MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                rowHeight = max(rowHeight, child.measuredHeight)
            }
            height += rowHeight
        }
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val children = visibleChildren()
        val cols = columns(children.size)
        val inner = max(0, right - left - paddingLeft - paddingRight)
        val cell = inner / cols
        var y = paddingTop
        children.chunked(cols).forEach { row ->
            // Centre a short last row.
            var x = paddingLeft + (inner - cell * row.size) / 2
            var rowHeight = 0
            for (child in row) {
                child.layout(x, y, x + cell, y + child.measuredHeight)
                x += cell
                rowHeight = max(rowHeight, child.measuredHeight)
            }
            y += rowHeight
        }
    }

    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams = MarginLayoutParams(context, attrs)
    override fun generateDefaultLayoutParams(): LayoutParams =
        MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(p: LayoutParams?): LayoutParams = MarginLayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams?) = p is MarginLayoutParams
}
