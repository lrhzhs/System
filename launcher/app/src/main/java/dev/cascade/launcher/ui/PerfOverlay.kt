package dev.cascade.launcher.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.perf.FrameSnapshot
import dev.cascade.launcher.perf.PerfMonitor

/** Small live read-out of the frame measurement; touches go straight through it. */
@Composable
fun PerfOverlay(modifier: Modifier = Modifier) {
    if (!PerfMonitor.enabled) return
    PerfBadge(PerfMonitor.snapshot, modifier)
}

@Composable
internal fun PerfBadge(snapshot: FrameSnapshot?, modifier: Modifier = Modifier) {
    val text = if (snapshot == null || snapshot.frames == 0) {
        "Messung läuft …"
    } else {
        "${snapshot.frames} Bilder · ${"%.1f".format(snapshot.slowPercent)} % Ruckler\n" +
            "Median ${snapshot.p50} · 99 % ${snapshot.p99} · max ${snapshot.worst} ms"
    }
    val tone = when {
        snapshot == null || snapshot.frames == 0 -> Color.White
        snapshot.badPercent > 2f -> Color(0xFFFF8A80)
        snapshot.slowPercent > 5f -> Color(0xFFFFD180)
        else -> Color(0xFFA5F3C0)
    }
    Box(modifier.statusBarsPadding().padding(top = 18.dp, end = 10.dp)) {
        Text(
            text,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .glass(RoundedCornerShape(10.dp), strong = true)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            style = TextStyle(color = tone, fontSize = 10.sp, lineHeight = 13.sp, fontFamily = FontFamily.Monospace),
        )
    }
}
