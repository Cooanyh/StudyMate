package xin.coren.studymate.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val IosBlueLight = Color(0xFF007AFF)
val IosBlueDark = Color(0xFF0A84FF)

val IosTealLight = Color(0xFF00A6C0)
val IosTealDark = Color(0xFF32D0EA)

val IosGreenLight = Color(0xFF34C759)
val IosGreenDark = Color(0xFF30D158)

val IosOrangeLight = Color(0xFFFF9500)
val IosOrangeDark = Color(0xFFFF9F0A)

val IosRedLight = Color(0xFFFF3B30)
val IosRedDark = Color(0xFFFF453A)

val IosBackgroundLight = Color(0xFFF2F2F7)
val IosBackgroundDark = Color(0xFF000000)

val IosCardLight = Color(0xFFFFFFFF)
val IosCardDark = Color(0xFF1C1C1E)

val IosSecondaryCardLight = Color(0xFFE5E5EA)
val IosSecondaryCardDark = Color(0xFF2C2C2E)

val IosTertiaryFillLight = Color(0x1F767680)
val IosTertiaryFillDark = Color(0x3D767680)

val IosSeparatorLight = Color(0xFFD1D1D6)
val IosSeparatorDark = Color(0xFF38383A)

val IosLabelLight = Color(0xFF000000)
val IosLabelDark = Color(0xFFFFFFFF)

val IosSecondaryLabelLight = Color(0xFF8E8E93)
val IosSecondaryLabelDark = Color(0xFF98989D)

val IosTabBarLight = Color(0xEBFFFFFF)
val IosTabBarDark = Color(0xEB1C1C1E)

val Orange = Color(0xFFFF9500)

val Gold = Color(0xFFD4AF37)
val GoldDark = Color(0xFFFFD700)

val Silver = Color(0xFF8C8C8C)
val SilverDark = Color(0xFFE0E0E0)

val Bronze = Color(0xFFB3672B)
val BronzeDark = Color(0xFFE0A165)

@Composable
fun getGoldColor() = if (LocalIosColors.current.isDark) GoldDark else Gold

@Composable
fun getSilverColor() = if (LocalIosColors.current.isDark) SilverDark else Silver

@Composable
fun getBronzeColor() = if (LocalIosColors.current.isDark) BronzeDark else Bronze

@Composable
fun getLowAttentionGrayColor() = if (LocalIosColors.current.isDark) Color(0xFF48484A) else Color(0xFFC7C7CC)

@Composable
fun getHighAttentionGrayColor() = if (LocalIosColors.current.isDark) Color(0xFFAEAEB2) else Color(0xFF636366)

