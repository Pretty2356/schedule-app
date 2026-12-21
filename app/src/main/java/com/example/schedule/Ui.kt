package com.example.schedule

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import kotlin.math.sin
import kotlin.random.Random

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

/** Фон выбранной темы с медленно «плывущими» цветными пятнами. */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    val th = Settings.themeDef()
    val t = rememberInfiniteTransition(label = "bg")
    val a by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Reverse),
        label = "a"
    )
    Box(
        modifier
            .background(Brush.verticalGradient(listOf(th.top, th.mid, th.bot)))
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
                blob(w * (0.15f + 0.35f * a), h * 0.16f, w * 0.75f, th.b1)
                blob(w * (0.95f - 0.35f * a), h * 0.50f, w * 0.70f, th.b2)
                blob(w * (0.25f + 0.25f * a), h * (0.88f - 0.10f * a), w * 0.80f, th.b3)
            }
    )
}

private class Flake(val x: Float, val y: Float, val r: Float, val v: Float, val ph: Float)

/** Падающий снег. Не перехватывает нажатия. */
@Composable
fun Snowfall(count: Int, modifier: Modifier = Modifier) {
    val flakes = remember(count) {
        List(count) {
            Flake(
                Random.nextFloat(), Random.nextFloat(),
                1.2f + Random.nextFloat() * 2.8f,
                0.03f + Random.nextFloat() * 0.07f,
                Random.nextFloat() * 6.28f
            )
        }
    }
    var nanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { nanos = it }
        }
    }
    Canvas(modifier) {
        val t = nanos / 1_000_000_000f
        for (f in flakes) {
            val y = ((f.y + t * f.v) % 1f) * size.height
            val x = ((f.x + sin(t * 0.6f + f.ph) * 0.02f + 1f) % 1f) * size.width
            drawCircle(
                color = Color.White.copy(alpha = 0.35f + f.r / 6f),
                radius = f.r.dp.toPx(),
                center = Offset(x, y)
            )
        }
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Int = 24,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner.dp)
    val g = Settings.glass
    Column(
        modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = g), Color.White.copy(alpha = g * 0.35f))))
            .border(1.dp, glassEdge, shape)
            .padding(16.dp),
        content = content
    )
}

@Composable
fun GlassButton(text: String, modifier: Modifier = Modifier, accent: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val p = Settings.accentPair()
    val fill = if (accent)
        Brush.linearGradient(listOf(p.a.copy(alpha = 0.85f), p.b.copy(alpha = 0.65f)))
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

/** Выбираемая «таблетка» (тема, интервалы и т. п.). */
@Composable
fun GlassChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val p = Settings.accentPair()
    Box(
        Modifier
            .clip(shape)
            .background(
                if (selected) Brush.linearGradient(listOf(p.a.copy(alpha = 0.75f), p.b.copy(alpha = 0.55f)))
                else Brush.linearGradient(listOf(Color(0x26FFFFFF), Color(0x10FFFFFF)))
            )
            .border(1.dp, if (selected) Color(0x99FFFFFF) else Color(0x33FFFFFF), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

/** Плавающая стеклянная панель вкладок с «капсулой» под выбранной вкладкой. */
@Composable
fun GlassBar(
    items: List<Pair<String, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    badges: Map<Int, Int> = emptyMap()
) {
    val shape = RoundedCornerShape(32.dp)
    val tint = Settings.accentPair().a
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
                if (sel) tint.copy(alpha = 0.40f) else Color.Transparent,
                label = "tab"
            )
            val itemShape = RoundedCornerShape(26.dp)
            Column(
                Modifier
                    .weight(1f)
                    .clip(itemShape)
                    .background(bg)
                    .border(1.dp, if (sel) Color(0x66FFFFFF) else Color.Transparent, itemShape)
                    .clickable { onSelect(i) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box {
                    Text(item.first, fontSize = 19.sp)
                    val b = badges[i] ?: 0
                    if (b > 0) {
                        CountBadge(b, Modifier.align(Alignment.TopEnd).offset(x = 12.dp, y = (-4).dp))
                    }
                }
                Text(
                    item.second,
                    fontSize = 10.sp,
                    maxLines = 1,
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

@Composable
fun Avatar(name: String, size: Int = 84) {
    val p = Settings.accentPair()
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(p.a, p.b)))
            .border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" },
            fontSize = (size * 0.45f).sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/** Красный бейдж с числом непрочитанных. */
@Composable
internal fun CountBadge(n: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(CircleShape)
            .background(Color(0xFFFF4D5E))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (n > 99) "99+" else n.toString(),
            fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White
        )
    }
}
