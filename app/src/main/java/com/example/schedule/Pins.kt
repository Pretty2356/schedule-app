package com.example.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Закреплённое сообщение комнаты: id сообщения, кто его написал и короткий текст для плашки. */
data class Pin(
    val messageId: Long,
    val author: String,
    val preview: String
)

/** Плашка «📌 Закреплено» под заголовком чата. Нажатие — к сообщению, ✕ — открепить. */
@Composable
internal fun PinnedBanner(pin: Pin, index: Int, total: Int, onClick: () -> Unit, onUnpin: () -> Unit) {
    val accent = Settings.accentPair()
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.30f))
            .border(1.dp, Color.White.copy(alpha = 0.2f), shape)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("📌", fontSize = 16.sp)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "Закреплено" + (if (total > 1) " ${index + 1}/$total" else "") + " · " + pin.author,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = accent.a,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                pin.preview,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            "✕",
            fontSize = 16.sp,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.clickable(onClick = onUnpin).padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}
