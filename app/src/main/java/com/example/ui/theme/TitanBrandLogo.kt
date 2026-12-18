package com.example.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig

@Composable
fun TitanBrandLogoMark(
  size: Dp = 32.dp,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val s = w / 512f

    drawRoundRect(
      color = Color(0xFF1E1E1E),
      cornerRadius = CornerRadius(112f * s, 112f * s),
      size = Size(w, h),
    )
    drawRoundRect(
      color = Color(0xFF3C3C3C),
      topLeft = Offset(18f * s, 18f * s),
      size = Size(w - 36f * s, h - 36f * s),
      cornerRadius = CornerRadius(96f * s, 96f * s),
      style = Stroke(width = 8f * s),
    )

    val braceBrush = Brush.linearGradient(
      colors = listOf(Color(0xFF007ACC), Color(0xFF38BDF8)),
    )

    // Left {
    val leftBrace = Path().apply {
      moveTo(168f * s, 128f * s)
      cubicTo(134f * s, 128f * s, 126f * s, 146f * s, 126f * s, 178f * s)
      lineTo(126f * s, 226f * s)
      cubicTo(126f * s, 244f * s, 114f * s, 252f * s, 98f * s, 256f * s)
      cubicTo(114f * s, 260f * s, 126f * s, 268f * s, 126f * s, 286f * s)
      lineTo(126f * s, 334f * s)
      cubicTo(126f * s, 366f * s, 134f * s, 384f * s, 168f * s, 384f * s)
    }
    drawPath(
      path = leftBrace,
      brush = braceBrush,
      style = Stroke(width = 28f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // Lowercase t
    val tPath = Path().apply {
      moveTo(236f * s, 160f * s)
      lineTo(236f * s, 334f * s)
      cubicTo(236f * s, 360f * s, 252f * s, 372f * s, 278f * s, 372f * s)
      lineTo(292f * s, 372f * s)
      moveTo(194f * s, 218f * s)
      lineTo(286f * s, 218f * s)
    }
    drawPath(
      path = tPath,
      color = Color(0xFFEEEDF0),
      style = Stroke(width = 28f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // Colon :
    drawCircle(color = Color(0xFFECD53F), radius = 17f * s, center = Offset(328f * s, 242f * s))
    drawCircle(color = Color(0xFFECD53F), radius = 17f * s, center = Offset(328f * s, 316f * s))

    // Right }
    val rightBrace = Path().apply {
      moveTo(358f * s, 128f * s)
      cubicTo(392f * s, 128f * s, 400f * s, 146f * s, 400f * s, 178f * s)
      lineTo(400f * s, 226f * s)
      cubicTo(400f * s, 244f * s, 412f * s, 252f * s, 428f * s, 256f * s)
      cubicTo(412f * s, 260f * s, 400f * s, 268f * s, 400f * s, 286f * s)
      lineTo(400f * s, 334f * s)
      cubicTo(400f * s, 366f * s, 392f * s, 384f * s, 358f * s, 384f * s)
    }
    drawPath(
      path = rightBrace,
      brush = braceBrush,
      style = Stroke(width = 28f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
  }
}

@Composable
fun TitanSplashScreen(modifier: Modifier = Modifier) {
  val tokens = TitanTheme.tokens
  Box(
    modifier = modifier.fillMaxSize().background(tokens.bgEditor),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      TitanBrandLogoMark(size = 92.dp)
      Spacer(modifier = Modifier.height(16.dp))
      Text(
        text = "TitanCode",
        color = tokens.fgActive,
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = "v${BuildConfig.TITAN_VERSION}",
        color = tokens.accent,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
      )
    }
  }
}
