package com.haithamassoli.naqi.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.haithamassoli.naqi.R

// Thmanyah Sans — Arabic + Latin (incl. both digit sets, ~ and —), bundled for offline use.
// ponytail: only the three weights the scale asks for are bundled; the family also
// ships Light/Black — drop the .otf in res/font and add a line here if a screen needs one.
// No 600 weight exists, so the SemiBold slots below resolve to Bold (700).
val ThmanyahSans = FontFamily(
    Font(R.font.thmanyah_sans_regular, FontWeight.Normal),
    Font(R.font.thmanyah_sans_medium, FontWeight.Medium),
    Font(R.font.thmanyah_sans_bold, FontWeight.Bold),
)

// Type scale: calm, generous line-height, tight tracking on large sizes.
private val base = Typography()
val Typography = base.copy(
    displayLarge = base.displayLarge.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, fontFeatureSettings = "salt"),
    displayMedium = base.displayMedium.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp, fontFeatureSettings = "salt"),
    displaySmall = base.displaySmall.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "salt"),
    headlineLarge = base.headlineLarge.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "salt"),
    headlineMedium = base.headlineMedium.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "salt"),
    headlineSmall = base.headlineSmall.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Medium, fontFeatureSettings = "salt"),
    titleLarge = base.titleLarge.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "salt"),
    titleMedium = base.titleMedium.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Medium, fontFeatureSettings = "salt"),
    titleSmall = base.titleSmall.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Medium, fontFeatureSettings = "salt"),
    bodyLarge = base.bodyLarge.copy(fontFamily = ThmanyahSans),
    bodyMedium = base.bodyMedium.copy(fontFamily = ThmanyahSans),
    bodySmall = base.bodySmall.copy(fontFamily = ThmanyahSans),
    labelLarge = base.labelLarge.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp),
    labelSmall = base.labelSmall.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp),
    // Material 3 Expressive's emphasized roles: one step heavier than their plain twin, for the few
    // places that carry the screen (the tour headline, the live percentage, the primary action). The
    // library's defaults are in the system font, so each is re-pointed at Thmanyah here.
    displayLargeEmphasized = base.displayLargeEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, fontFeatureSettings = "salt"),
    displayMediumEmphasized = base.displayMediumEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp, fontFeatureSettings = "salt"),
    displaySmallEmphasized = base.displaySmallEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, fontFeatureSettings = "salt"),
    headlineLargeEmphasized = base.headlineLargeEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, fontFeatureSettings = "salt"),
    headlineMediumEmphasized = base.headlineMediumEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, fontFeatureSettings = "salt"),
    headlineSmallEmphasized = base.headlineSmallEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, fontFeatureSettings = "salt"),
    titleLargeEmphasized = base.titleLargeEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, fontFeatureSettings = "salt"),
    titleMediumEmphasized = base.titleMediumEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, fontFeatureSettings = "salt"),
    titleSmallEmphasized = base.titleSmallEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, fontFeatureSettings = "salt"),
    bodyLargeEmphasized = base.bodyLargeEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Medium),
    bodyMediumEmphasized = base.bodyMediumEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Medium),
    bodySmallEmphasized = base.bodySmallEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Medium),
    labelLargeEmphasized = base.labelLargeEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold),
    labelMediumEmphasized = base.labelMediumEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
    labelSmallEmphasized = base.labelSmallEmphasized.copy(fontFamily = ThmanyahSans, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
)
