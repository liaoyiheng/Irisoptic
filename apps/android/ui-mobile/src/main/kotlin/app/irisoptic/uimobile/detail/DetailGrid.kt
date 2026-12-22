package app.irisoptic.uimobile.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun <T> FactGrid(entries: List<T>, minWidth: Dp, gap: Dp, cell: @Composable (T) -> Unit) {
    if (entries.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val count = ((maxWidth + gap) / (minWidth + gap)).toInt().coerceIn(1, entries.size)
        DetailGrid(entries, count, gap, cell)
    }
}

@Composable
internal fun <T> DetailGrid(entries: List<T>, columns: Int, gap: Dp, cell: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        entries.chunked(columns).forEach { row ->
            GridLine(row, columns, gap, cell)
        }
    }
}

@Composable
internal fun <T> GridLine(entries: List<T>, columns: Int, gap: Dp, cell: @Composable (T) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        entries.forEach { entry ->
            Box(Modifier.weight(1f)) { cell(entry) }
        }
        repeat(columns - entries.size) { Spacer(Modifier.weight(1f)) }
    }
}
