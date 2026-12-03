package app.irisoptic.uitv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.SpaceBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.irisoptic.designsystem.IrisGlassVariant
import app.irisoptic.designsystem.IrisTheme
import app.irisoptic.designsystem.irisGlass

private const val TV_OSK_KEYS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
private val KeyboardPaneShape = RoundedCornerShape(14.dp)

@Composable
internal fun TvSearchKeyboardPane(
    query: String,
    quickTerms: List<String>,
    lanRemoteUrl: String,
    siteCount: Int,
    firstKey: FocusRequester,
    upTarget: FocusRequester,
    rightTarget: FocusRequester?,
    onQueryChange: (String) -> Unit,
    onSearchTerm: (String) -> Unit,
    onSubmit: () -> Unit,
    onShowSiteQueue: () -> Unit,
) {
    val palette = IrisTheme.palette
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstKey.requestFocus() }
    }
    val rightEscape = if (rightTarget != null) Modifier.focusProperties { right = rightTarget } else Modifier
    Column(
        Modifier
            .width(376.dp)
            .fillMaxHeight()
            .irisGlass(IrisGlassVariant.Strong, KeyboardPaneShape)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (siteCount > 0) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("屏幕键盘", color = palette.tx2, style = MaterialTheme.typography.titleSmall)
                TvSearchAction("子站队列 ($siteCount)", onShowSiteQueue, rightEscape.focusProperties { up = upTarget }, icon = Icons.Rounded.Dns)
            }
        }
        TV_OSK_KEYS.chunked(6).forEachIndexed { rowIndex, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEachIndexed { colIndex, letter ->
                    val tile = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .then(if (letter == 'A') Modifier.focusRequester(firstKey) else Modifier)
                        .focusProperties {
                            if (rowIndex == 0 && siteCount == 0) up = upTarget
                            if (colIndex == row.lastIndex && rightTarget != null) right = rightTarget
                        }
                    TvSearchAction(letter.toString(), { onQueryChange(query + letter) }, tile, RoundedCornerShape(10.dp), keyTile = true)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvSearchAction(
                label = "空格",
                onClick = { onQueryChange("$query ") },
                modifier = Modifier.weight(1f).height(44.dp),
                shape = RoundedCornerShape(10.dp),
                icon = Icons.Rounded.SpaceBar,
            )
            TvSearchAction(
                label = "退格",
                onClick = { onQueryChange(query.dropLast(1)) },
                modifier = Modifier.weight(1f).height(44.dp),
                shape = RoundedCornerShape(10.dp),
                icon = Icons.AutoMirrored.Rounded.Backspace,
            )
            TvSearchAction(
                label = "清空",
                onClick = { onQueryChange("") },
                modifier = Modifier.weight(1f).height(44.dp).then(rightEscape),
                shape = RoundedCornerShape(10.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            quickTerms.forEachIndexed { idx, term ->
                TvSearchAction(
                    label = term,
                    onClick = { onSearchTerm(term) },
                    modifier = Modifier.weight(1f).then(if (idx == quickTerms.lastIndex) rightEscape else Modifier),
                    tint = palette.accent,
                )
            }
        }
        TvSearchAction("搜索", onSubmit, Modifier.fillMaxWidth().height(44.dp).then(rightEscape), selected = query.isNotBlank())
        val remoteText = if (lanRemoteUrl.isNotBlank()) "手机遥控输入 · $lanRemoteUrl" else "连接同一 Wi-Fi 后，可在「连接 / 设置」页开启手机遥控输入"
        Text(remoteText, color = palette.tx3, style = MaterialTheme.typography.bodySmall, maxLines = 2)
    }
}
