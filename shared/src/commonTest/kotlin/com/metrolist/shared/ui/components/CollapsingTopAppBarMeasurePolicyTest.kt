package com.metrolist.shared.ui.components

import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CollapsingTopAppBarMeasurePolicyTest {
    private val fractions = listOf(0f, 0.05f, 0.1f, 0.2f, 0.35f, 0.5f, 0.65f, 0.8f, 0.9f, 0.95f, 1f)
    private val collapsedHeight = 64.dp
    private val expandedHeight = 152.dp
    private val navigationWidth = 48
    private val actionsWidth = 96
    private val titleSingleLineWidth = 340
    private val titleSingleLineHeight = 32
    private val titleTwoLineHeight = 64

    @Test
    fun twoLineTitleMeasuresEachChildOnceAndKeepsControlsClear() {
        for (widthDp in listOf(360, 320)) {
            assertLayout(widthDp, measuredHeightDelta = 0)
        }
    }

    @Test
    fun measuredHeightDifferentFromIntrinsicMeasuresEachChildOnceAndKeepsControlsClear() {
        for (widthDp in listOf(360, 320)) {
            assertLayout(widthDp, measuredHeightDelta = 24)
        }
    }

    private fun assertLayout(
        widthDp: Int,
        measuredHeightDelta: Int,
    ) {
        val scope = TestMeasureScope()
        val maxWidth = with(scope) { widthDp.dp.roundToPx() }
        val toolbarHeight = with(scope) { collapsedHeight.roundToPx() }
        val expandedHeightPx = with(scope) { expandedHeight.roundToPx() }
        val inset = with(scope) { 16.dp.roundToPx() }
        val constraints = Constraints.fixed(maxWidth, expandedHeightPx)
        val titleIntrinsicHeight = { width: Int ->
            if (width < titleSingleLineWidth) titleTwoLineHeight else titleSingleLineHeight
        }

        for (fraction in fractions) {
            val navigation =
                SingleMeasureFakeMeasurable(
                    fixedWidth = navigationWidth,
                    fixedHeight = 48,
                    intrinsicHeight = { 48 },
                )
            val title =
                SingleMeasureFakeMeasurable(
                    intrinsicHeight = titleIntrinsicHeight,
                    measuredHeight = { width, _ -> titleIntrinsicHeight(width) + measuredHeightDelta },
                )
            val actions =
                SingleMeasureFakeMeasurable(
                    fixedWidth = actionsWidth,
                    fixedHeight = 48,
                    intrinsicHeight = { 48 },
                )

            val policy = collapsingTopAppBarMeasurePolicy(collapsedHeight, expandedHeight, fraction)
            val result = with(policy) { scope.measure(listOf(navigation, title, actions), constraints) }
            result.placeChildren()

            assertEquals(1, navigation.measureCount, "navigation measured more than once at fraction $fraction")
            assertEquals(1, title.measureCount, "title measured more than once at fraction $fraction")
            assertEquals(1, actions.measureCount, "actions measured more than once at fraction $fraction")

            if (title.placedY < toolbarHeight) {
                assertTrue(
                    title.placedX >= navigationWidth,
                    "title overlaps navigation at fraction $fraction (width $widthDp, title x=${title.placedX})",
                )
                assertTrue(
                    title.placedX + title.width <= maxWidth - actionsWidth,
                    "title overlaps actions at fraction $fraction (width $widthDp, title right=${title.placedX + title.width})",
                )
            }

            if (fraction == 0f) {
                assertEquals(maxWidth - 2 * inset, title.width, "expanded title should use the full width")
                assertTrue(title.height >= titleTwoLineHeight, "expanded title should have room for two lines")
                assertTrue(title.placedY >= toolbarHeight, "expanded title should clear the toolbar controls")
            }
        }
    }
}

private class SingleMeasureFakeMeasurable(
    private val fixedWidth: Int? = null,
    private val fixedHeight: Int? = null,
    private val intrinsicHeight: (width: Int) -> Int,
    private val measuredHeight: ((width: Int, constraints: Constraints) -> Int)? = null,
) : Measurable {
    var measureCount: Int = 0
        private set
    var placedX: Int = 0
        private set
    var placedY: Int = 0
        private set
    var width: Int = 0
        private set
    var height: Int = 0
        private set

    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable {
        measureCount++
        if (measureCount > 1) {
            throw IllegalStateException("measure() may not be called multiple times on the same Measurable")
        }
        val measuredWidth = (fixedWidth ?: constraints.maxWidth).coerceIn(constraints.minWidth, constraints.maxWidth)
        val requestedHeight = measuredHeight?.invoke(measuredWidth, constraints) ?: intrinsicHeight(measuredWidth)
        val measuredHeight = requestedHeight.coerceIn(constraints.minHeight, constraints.maxHeight)
        width = measuredWidth
        height = measuredHeight
        return FakePlaceable(measuredWidth, measuredHeight) { position ->
            placedX = position.x
            placedY = position.y
        }
    }

    override fun minIntrinsicWidth(height: Int): Int = fixedWidth ?: 0

    override fun maxIntrinsicWidth(height: Int): Int = fixedWidth ?: 0

    override fun minIntrinsicHeight(width: Int): Int = intrinsicHeight(width)

    override fun maxIntrinsicHeight(width: Int): Int = intrinsicHeight(width)
}

private class FakePlaceable(
    width: Int,
    height: Int,
    private val onPlaced: (IntOffset) -> Unit,
) : Placeable() {
    init {
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        onPlaced(position)
    }
}

private class TestMeasureScope : MeasureScope {
    override val density: Float = 1f
    override val fontScale: Float = 1f
    override val layoutDirection: LayoutDirection = LayoutDirection.Ltr

    override fun layout(
        width: Int,
        height: Int,
        alignmentLines: Map<AlignmentLine, Int>,
        placementBlock: Placeable.PlacementScope.() -> Unit,
    ): MeasureResult {
        val measuredWidth = width
        val measuredHeight = height
        return object : MeasureResult {
            override val width: Int = measuredWidth
            override val height: Int = measuredHeight
            override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

            override fun placeChildren() {
                TestPlacementScope(measuredWidth).placementBlock()
            }
        }
    }
}

private class TestPlacementScope(
    override val parentWidth: Int,
) : Placeable.PlacementScope() {
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}
