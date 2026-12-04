package com.example.schedule

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Те же 6 палитр, что и у виджетов (widget_bg_0..5). */
val Palettes = listOf(
    Color(0xFFD8962F) to Color(0xFF8A5412),
    Color(0xFF4C7DFF) to Color(0xFF25409E),
    Color(0xFF3DBE7A) to Color(0xFF17704A),
    Color(0xFFA15CFF) to Color(0xFF5B2BA8),
    Color(0xFFFF6B7E) to Color(0xFFA62A45),
    Color(0xFF2EC4D6) to Color(0xFF0F6A7A)
)

private val glassEdge = Brush.linearGradient(
    listOf(Color.White.copy(alpha = 0.65f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.30f))
)

/** Тёмный фон с медленно «плывущими» цветными пятнами — под стеклом они создают эффект преломления. */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "bg")
    val a by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Reverse),
        label = "a"
    )
    Box(
        modifier
            .background(Brush.verticalGradient(listOf(Color(0xFF0B1020), Color(0xFF1A1038), Color(0xFF0E1A33))))
            .drawBehind {
                val w = size.width
                val h = size.height
                fun blob(cx: Float, cy: Float, r: Float, c: Color) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(c, c.copy(alpha = 0f)),
                            center = Offset(cx, cy),
                            radius = r
                        ),
                        radius = r,
                        center = Offset(cx, cy)
                    )
                }
                blob(w * (0.15f + 0.35f * a), h * 0.16f, w * 0.75f, Color(0x886A5CFF))
                blob(w * (0.95f - 0.35f * a), h * 0.50f, w * 0.70f, Color(0x77FF7A59))
                blob(w * (0.25f + 0.25f * a), h * (0.88f - 0.10f * a), w * 0.80f, Color(0x6633D1C6))
            }
    )
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Int = 24,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner.dp)
    Column(
        modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.07f))))
            .border(1.dp, glassEdge, shape)
            .padding(16.dp),
        content = content
    )
}

@Composable
fun GlassButton(text: String, modifier: Modifier = Modifier, accent: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val fill = if (accent)
        Brush.linearGradient(listOf(Color(0xCC7C6CFF), Color(0x99FF7A9C)))
    else
        Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x14FFFFFF)))
    Box(
        modifier
            .clip(shape)
            .background(fill)
            .border(1.dp, glassEdge, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Плавающая стеклянная панель вкладок с «капсулой» под выбранной вкладкой. */
@Composable
fun GlassBar(
    items: List<Pair<String, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(32.dp)
    Row(
        modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x1AFFFFFF))))
            .border(1.dp, glassEdge, shape)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEachIndexed { i, item ->
            val sel = i == selected
            val bg by animateColorAsState(
                if (sel) Color(0x40FFFFFF) else Color.Transparent,
                label = "tab"
            )
            val itemShape = RoundedCornerShape(26.dp)
            Column(
                Modifier
                    .weight(1f)
                    .clip(itemShape)
                    .background(bg)
                    .border(1.dp, if (sel) Color(0x55FFFFFF) else Color.Transparent, itemShape)
                    .clickable { onSelect(i) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(item.first, fontSize = 20.sp)
                Text(
                    item.second,
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = if (sel) 1f else 0.7f),
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
fun EmojiTile(emoji: String, size: Int = 56) {
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0x33FFFFFF))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(emoji, fontSize = (size * 0.52f).sp)
    }
}

@Composable
fun RoomPill(room: String) {
    Text(
        "каб. $room",
        fontSize = 12.sp,
        color = Color.White,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x55000000))
            .padding(horizontal = 10.dp, vertical = 3.dp)
    )
}
