package app.irisoptic.uimobile.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.irisoptic.designsystem.liquid.components.feedback.LiquidEmptyState
import app.irisoptic.designsystem.liquid.icons.LiquidIcons
import app.irisoptic.designsystem.liquid.motion.TactilePressScale
import app.irisoptic.designsystem.liquid.motion.tactilePress
import app.irisoptic.designsystem.liquid.theme.DarkLiquidColors
import app.irisoptic.uimobile.player.CinemaDarkTheme

/**
 * Floating/fullscreen quick room switcher dialog aligned with `live-room.mjs` `.ir-live-picker`.
 */
@Composable
internal fun LiveRoomPickerDialog(
    visible: Boolean,
    candidates: List<LiveRoomUi>,
    onSwitchRoom: (LiveRoomUi) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(candidates, query) {
        val needle = query.trim()
        if (needle.isEmpty()) candidates
        else candidates.filter {
            it.title.contains(needle, ignoreCase = true) ||
                it.anchorName.contains(needle, ignoreCase = true) ||
                it.categoryName.contains(needle, ignoreCase = true)
        }
    }

    CinemaDarkTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = onDismiss,
                )
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .navigationBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 490.dp)
                    .fillMaxWidth()
                    .heightIn(max = 600.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xE016161A))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    ) {},
            ) {
                LiveRoomPickerHeader(onDismiss = onDismiss)
                LiveSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "搜索房间、主播或分区…",
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
                if (filtered.isEmpty()) {
                    LiquidEmptyState(
                        title = "未找到可切换直播间",
                        description = "换个关键词或返回直播广场浏览。",
                        icon = LiquidIcons.Live,
                        useCardContainer = false,
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(items = filtered, key = { "picker-${it.key}" }, contentType = { "picker_room" }) { room ->
                            SwitchRoomRow(room) {
                                onDismiss()
                                onSwitchRoom(it)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveRoomPickerHeader(onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("换房", color = Color(0xFFF5F5F7), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("选择房间或搜索在播主播", color = DarkLiquidColors.muted, fontSize = 12.sp)
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.11f))
                .tactilePress(TactilePressScale.Icon, role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(LiquidIcons.Close, contentDescription = "关闭换房", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}
