package com.storyweaver.app.ui

import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storyweaver.app.data.AppearanceSettings
import com.storyweaver.app.data.Character
import com.storyweaver.app.data.ReadingSettings
import java.io.File

data class WeaverPalette(
    val colorScheme: ColorScheme,
    val dialogueColor: Color,
    val actionColor: Color,
    val narrationColor: Color,
    val bubbleBg: Color,
    val userBubbleBg: Color,
    val userBubbleText: Color,
    val navSurface: Color,
    val divider: Color
)

fun weaverPalette(themeId: Int): WeaverPalette = when (themeId) {
    1 -> WeaverPalette(
        // 日系轻小说
        colorScheme = lightColorScheme(
            primary = Color(0xFF94658A),
            onPrimary = Color.White,
            secondary = Color(0xFFC08CA4),
            background = Color(0xFFFDF7FA),
            surface = Color.White,
            onSurface = Color(0xFF2B242B),
            surfaceVariant = Color(0xFFF3EBF0),
            onSurfaceVariant = Color(0xFF6B5D69),
            outline = Color(0xFFE2D3DC)
        ),
        dialogueColor = Color(0xFF261E26),
        actionColor = Color(0xFF7B6F84),
        narrationColor = Color(0xFF766A7E),
        bubbleBg = Color(0xFFFFFFFF),
        userBubbleBg = Color(0xFF94658A),
        userBubbleText = Color.White,
        navSurface = Color(0xF5FFFFFF),
        divider = Color(0xFFEBDDE6)
    )
    2 -> WeaverPalette(
        // 沉浸式电影
        colorScheme = darkColorScheme(
            primary = Color(0xFFE2C38A),
            onPrimary = Color(0xFF1A1712),
            secondary = Color(0xFFA9B7CE),
            background = Color(0xFF0E1015),
            surface = Color(0xFF181C24),
            onSurface = Color(0xFFECEEF2),
            surfaceVariant = Color(0xFF232834),
            onSurfaceVariant = Color(0xFF9AA3B5),
            outline = Color(0xFF2D3444)
        ),
        dialogueColor = Color(0xFFF3F4F6),
        actionColor = Color(0xFF8C9AB3),
        narrationColor = Color(0xFF8E9BB2),
        bubbleBg = Color(0xFF191D26),
        userBubbleBg = Color(0xFF2C3240),
        userBubbleText = Color(0xFFF5E6C8),
        navSurface = Color(0xEB151820),
        divider = Color(0xFF262C38)
    )
    else -> WeaverPalette(
        // 苹果式极简（默认）
        colorScheme = lightColorScheme(
            primary = Color(0xFF1F242D),
            onPrimary = Color.White,
            secondary = Color(0xFF5D6B82),
            background = Color(0xFFF4F5F7),
            surface = Color.White,
            onSurface = Color(0xFF1A1D22),
            surfaceVariant = Color(0xFFE9ECF1),
            onSurfaceVariant = Color(0xFF667085),
            outline = Color(0xFFDCDFE5)
        ),
        dialogueColor = Color(0xFF14161A),
        actionColor = Color(0xFF68768C), // 灰蓝色动作/心理描写
        narrationColor = Color(0xFF637085),
        bubbleBg = Color(0xFFFFFFFF),
        userBubbleBg = Color(0xFF222731),
        userBubbleText = Color.White,
        navSurface = Color(0xF5FFFFFF),
        divider = Color(0xFFE5E8EE)
    )
}

fun weaverTypography(reading: ReadingSettings): Typography {
    val base = Typography()
    val safeLine = maxOf(reading.lineHeight, reading.fontSize + 4)
    val body = base.bodyLarge.copy(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = reading.fontSize.sp,
        lineHeight = safeLine.sp,
        letterSpacing = reading.letterSpacing.sp
    )
    return base.copy(
        bodyLarge = body,
        bodyMedium = body.copy(fontSize = (reading.fontSize - 2).coerceAtLeast(13).sp, lineHeight = (safeLine - 4).coerceAtLeast(20).sp),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Medium),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 24.sp)
    )
}

/**
 * Formats mixed dialogue + action/thought text so that spoken lines inside quotes
 * render in deep black/dialogueColor, while actions/thoughts/parentheticals render
 * in soft blue-gray actionColor. Optionally hides inner parenthetical thoughts.
 */
fun formatMixedDialogue(
    text: String,
    dialogueColor: Color,
    actionColor: Color,
    showInnerThought: Boolean
): AnnotatedString {
    val cleaned = if (showInnerThought) text else {
        text.replace(Regex("（[^）]*）"), "").replace(Regex("\\([^)]*\\)"), "").trim()
    }
    if (cleaned.isEmpty()) return AnnotatedString("")

    val quotePairs = mapOf('“' to '”', '「' to '」', '『' to '』', '"' to '"')
    return buildAnnotatedString {
        var i = 0
        while (i < cleaned.length) {
            val ch = cleaned[i]
            val closing = quotePairs[ch]
            if (closing != null) {
                val end = cleaned.indexOf(closing, i + 1)
                if (end != -1) {
                    val segment = cleaned.substring(i, end + 1)
                    val startIdx = length
                    append(segment)
                    addStyle(
                        SpanStyle(color = dialogueColor, fontWeight = FontWeight.Normal),
                        startIdx,
                        length
                    )
                    i = end + 1
                    continue
                }
            }
            val startIdx = length
            append(ch)
            addStyle(
                SpanStyle(color = actionColor, fontWeight = FontWeight.Light),
                startIdx,
                length
            )
            i++
        }
    }
}

@Composable
fun CharacterAvatar(
    character: Character,
    overridePath: String = "",
    size: Dp = 38.dp
) {
    AvatarImage(character.name, overridePath.ifBlank { character.avatar }, size)
}

@Composable
internal fun AvatarImage(name: String, resolvedPath: String, size: Dp) {
    val bitmap = remember(resolvedPath) {
        runCatching {
            if (resolvedPath.isBlank() || !File(resolvedPath).isFile) null
            else {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(resolvedPath, opts)?.asImageBitmap()
            }
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = name,
            modifier = Modifier.size(size).clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = name.take(1).ifBlank { "?" },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun BackgroundLayer(
    bgPath: String,
    appearance: AppearanceSettings,
    modifier: Modifier = Modifier
) {
    // Keep displaying the previous decoded frame while the replacement loads.
    val bitmap by produceState<ImageBitmap?>(null, bgPath) {
        if (bgPath.isBlank()) { value = null; return@produceState }
        val decoded = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(bgPath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
            BitmapFactory.decodeFile(bgPath, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }
        if (decoded != null) value = decoded
    }
    val isDark = appearance.themeId == 2
    val scrimBase = if (isDark) Color(0xFF0A0C12) else MaterialTheme.colorScheme.background
    Crossfade(targetState = bitmap, modifier = modifier.fillMaxSize(),
        animationSpec = tween(450), label = "剧情背景") { frame ->
        if (frame == null) return@Crossfade
        val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && appearance.bgBlur > 0f) {
            Modifier.blur(appearance.bgBlur.dp)
        } else {
            Modifier
        }
        Box(modifier = Modifier.fillMaxSize()) {
            val visibility = appearance.bgAlpha.coerceIn(0f, 1f)
            if (visibility > 0.01f) {
                Image(
                    bitmap = frame,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().then(blurMod)
                )
                val veilAlpha = (1f - visibility).coerceIn(0f, 0.96f)
                val topScrim = (veilAlpha + if (isDark) 0.22f else 0.14f).coerceAtMost(0.96f)
                val midScrim = (veilAlpha + if (isDark) 0.06f else 0.03f).coerceAtMost(0.94f)
                val botScrim = (veilAlpha + if (isDark) 0.26f else 0.16f).coerceAtMost(0.96f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to scrimBase.copy(alpha = topScrim),
                                0.35f to scrimBase.copy(alpha = midScrim),
                                0.72f to scrimBase.copy(alpha = midScrim),
                                1f to scrimBase.copy(alpha = botScrim)
                            )
                        )
                )
            }
        }
    }
}
