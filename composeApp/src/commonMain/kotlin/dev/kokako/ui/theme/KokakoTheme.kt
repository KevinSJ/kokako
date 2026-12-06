package dev.kokako.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class KokakoColors(
    val isDark: Boolean,
    val background: Color,
    val railBackground: Color,
    val headerBackground: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHover: Color,
    val surfaceSelected: Color,
    val border: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val primary: Color,
    val primarySoft: Color,
    val accentCyan: Color,
    val accentGold: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val error: Color,
    val errorSoft: Color,
    val mockBg: Color,
    val mockFg: Color,
    val proxyBg: Color,
    val proxyFg: Color,
    val diffBg: Color,
    val diffFg: Color,
    val killBg: Color,
    val killFg: Color,
    val codeBackground: Color,
    val codeKey: Color,
    val codeString: Color,
    val codeNumber: Color,
    val codeBoolean: Color,
    val codeComment: Color,
    val codePunctuation: Color,
    val diffAddedBg: Color,
    val diffRemovedBg: Color,
)

val ObsidianDarkColors =
    KokakoColors(
        isDark = true,
        background = Color(0xFF0E1117),
        railBackground = Color(0xFF121621),
        headerBackground = Color(0xFF131825),
        surface = Color(0xFF161B26),
        surfaceElevated = Color(0xFF1D2433),
        surfaceHover = Color(0xFF21293B),
        surfaceSelected = Color(0xFF262F4A),
        border = Color(0xFF252E42),
        borderStrong = Color(0xFF36425E),
        textPrimary = Color(0xFFE6EDF3),
        textSecondary = Color(0xFF9FB0C9),
        textMuted = Color(0xFF6B7B96),
        primary = Color(0xFF6366F1),
        primarySoft = Color(0x286366F1),
        accentCyan = Color(0xFF38BDF8),
        accentGold = Color(0xFFF59E0B),
        success = Color(0xFF10B981),
        successSoft = Color(0x2610B981),
        warning = Color(0xFFF59E0B),
        warningSoft = Color(0x26F59E0B),
        error = Color(0xFFF43F5E),
        errorSoft = Color(0x26F43F5E),
        mockBg = Color(0x2910B981),
        mockFg = Color(0xFF34D399),
        proxyBg = Color(0x2438BDF8),
        proxyFg = Color(0xFF38BDF8),
        diffBg = Color(0x29F59E0B),
        diffFg = Color(0xFFFBBF24),
        killBg = Color(0x29F43F5E),
        killFg = Color(0xFFFB7185),
        codeBackground = Color(0xFF0B0E14),
        codeKey = Color(0xFF7DD3FC),
        codeString = Color(0xFF86EFAC),
        codeNumber = Color(0xFFFCA5A5),
        codeBoolean = Color(0xFFC4B5FD),
        codeComment = Color(0xFF64748B),
        codePunctuation = Color(0xFF94A3B8),
        diffAddedBg = Color(0x2910B981),
        diffRemovedBg = Color(0x29F43F5E),
    )

val PorcelainLightColors =
    KokakoColors(
        isDark = false,
        background = Color(0xFFF6F8FB),
        railBackground = Color(0xFFEDF1F7),
        headerBackground = Color(0xFFFFFFFF),
        surface = Color(0xFFFFFFFF),
        surfaceElevated = Color(0xFFF1F5F9),
        surfaceHover = Color(0xFFE9EFF7),
        surfaceSelected = Color(0xFFE0E7FF),
        border = Color(0xFFDCE2EE),
        borderStrong = Color(0xFFBDC8DC),
        textPrimary = Color(0xFF0F172A),
        textSecondary = Color(0xFF475569),
        textMuted = Color(0xFF7C8CA4),
        primary = Color(0xFF4F46E5),
        primarySoft = Color(0x1C4F46E5),
        accentCyan = Color(0xFF0284C7),
        accentGold = Color(0xFFD97706),
        success = Color(0xFF059669),
        successSoft = Color(0x1E059669),
        warning = Color(0xFFD97706),
        warningSoft = Color(0x1ED97706),
        error = Color(0xFFE11D48),
        errorSoft = Color(0x1EE11D48),
        mockBg = Color(0x1E059669),
        mockFg = Color(0xFF047857),
        proxyBg = Color(0x1A0284C7),
        proxyFg = Color(0xFF0369A1),
        diffBg = Color(0x1ED97706),
        diffFg = Color(0xFFB45309),
        killBg = Color(0x1EE11D48),
        killFg = Color(0xFFBE123C),
        codeBackground = Color(0xFFF8FAFC),
        codeKey = Color(0xFF0369A1),
        codeString = Color(0xFF15803D),
        codeNumber = Color(0xFFB91C1C),
        codeBoolean = Color(0xFF6D28D9),
        codeComment = Color(0xFF64748B),
        codePunctuation = Color(0xFF475569),
        diffAddedBg = Color(0x2410B981),
        diffRemovedBg = Color(0x24F43F5E),
    )

val LocalKokakoColors = staticCompositionLocalOf { ObsidianDarkColors }

object KokakoTheme {
    val colors: KokakoColors
        @Composable get() = LocalKokakoColors.current

    val monoStyle: TextStyle =
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )
}

@Composable
fun KokakoTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) ObsidianDarkColors else PorcelainLightColors

    val materialScheme =
        if (darkTheme) {
            darkColorScheme(
                primary = palette.primary,
                onPrimary = Color.White,
                secondary = palette.accentCyan,
                background = palette.background,
                onBackground = palette.textPrimary,
                surface = palette.surface,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.surfaceElevated,
                onSurfaceVariant = palette.textSecondary,
                outline = palette.border,
                error = palette.error,
            )
        } else {
            lightColorScheme(
                primary = palette.primary,
                onPrimary = Color.White,
                secondary = palette.accentCyan,
                background = palette.background,
                onBackground = palette.textPrimary,
                surface = palette.surface,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.surfaceElevated,
                onSurfaceVariant = palette.textSecondary,
                outline = palette.border,
                error = palette.error,
            )
        }

    val typography =
        Typography(
            titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary),
            titleSmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.textPrimary),
            bodyMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = palette.textPrimary),
            bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, color = palette.textSecondary),
            labelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = palette.textSecondary),
            labelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = palette.textMuted),
        )

    CompositionLocalProvider(LocalKokakoColors provides palette) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = typography,
            content = content,
        )
    }
}
