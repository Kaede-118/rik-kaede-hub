package me.rerere.rikkahub.ui.theme

import androidx.compose.material3.ColorScheme
import dynamiccolor.ColorSpec
import dynamiccolor.ColorSpecs
import dynamiccolor.DynamicScheme
import dynamiccolor.Variant
import hct.Hct
import kotlinx.serialization.Serializable
import me.rerere.material3.toColorScheme
import palettes.TonalPalette
import kotlin.uuid.Uuid

/**
 * 用户自定义主题。
 *
 * 浅色模式以 [primaryColorArgb] 作种子色，可选用 [secondaryColorArgb] / [tertiaryColorArgb] 覆盖；
 * 深色模式可单独指定 [darkPrimaryColorArgb] / [darkSecondaryColorArgb] / [darkTertiaryColorArgb]。
 * 深色字段为空时回落到对应的浅色种子，因此旧主题（只有浅色字段）不需要任何数据迁移。
 */
@Serializable
data class CustomTheme(
    val id: String = Uuid.random().toString(),
    val name: String = "",
    val primaryColorArgb: Long = 0xFF6750A4,
    val secondaryColorArgb: Long? = null,
    val tertiaryColorArgb: Long? = null,
    /** 深色模式主色种子；为空时沿用 [primaryColorArgb]。 */
    val darkPrimaryColorArgb: Long? = null,
    /** 深色模式次色种子；为空时沿用 [secondaryColorArgb]（仍为空则由算法生成）。 */
    val darkSecondaryColorArgb: Long? = null,
    /** 深色模式第三色种子；为空时沿用 [tertiaryColorArgb]（仍为空则由算法生成）。 */
    val darkTertiaryColorArgb: Long? = null,
) {
    /** 是否配置了独立的深色配色；编辑面板据此决定是否展开深色分支。 */
    fun hasDarkOverride(): Boolean =
        darkPrimaryColorArgb != null || darkSecondaryColorArgb != null || darkTertiaryColorArgb != null

    /**
     * 按明暗模式生成 Material 配色。
     *
     * @param dark 为 true 时优先取 dark* 种子，缺省回落到对应浅色种子，
     *   这样只配了浅色种子的旧主题在深色下行为保持不变。
     */
    fun generateColorScheme(dark: Boolean): ColorScheme {
        val primarySeed = if (dark) darkPrimaryColorArgb ?: primaryColorArgb else primaryColorArgb
        val secondarySeed = if (dark) darkSecondaryColorArgb ?: secondaryColorArgb else secondaryColorArgb
        val tertiarySeed = if (dark) darkTertiaryColorArgb ?: tertiaryColorArgb else tertiaryColorArgb

        val sourceHct = Hct.fromInt(primarySeed.toInt())
        val specVersion = ColorSpec.SpecVersion.SPEC_2025
        val platform = DynamicScheme.DEFAULT_PLATFORM
        val contrastLevel = 0.0
        val colorSpec = ColorSpecs.get(specVersion)

        val primaryPalette = colorSpec.getPrimaryPalette(
            Variant.TONAL_SPOT, sourceHct, dark, platform, contrastLevel,
        )
        val secondaryPalette = if (secondarySeed != null) {
            TonalPalette.fromInt(secondarySeed.toInt())
        } else {
            colorSpec.getSecondaryPalette(
                Variant.TONAL_SPOT, sourceHct, dark, platform, contrastLevel,
            )
        }
        val tertiaryPalette = if (tertiarySeed != null) {
            TonalPalette.fromInt(tertiarySeed.toInt())
        } else {
            colorSpec.getTertiaryPalette(
                Variant.TONAL_SPOT, sourceHct, dark, platform, contrastLevel,
            )
        }

        val scheme = DynamicScheme(
            sourceHct,
            Variant.TONAL_SPOT,
            dark,
            contrastLevel,
            platform,
            specVersion,
            primaryPalette,
            secondaryPalette,
            tertiaryPalette,
            colorSpec.getNeutralPalette(
                Variant.TONAL_SPOT, sourceHct, dark, platform, contrastLevel,
            ),
            colorSpec.getNeutralVariantPalette(
                Variant.TONAL_SPOT, sourceHct, dark, platform, contrastLevel,
            ),
            colorSpec.getErrorPalette(
                Variant.TONAL_SPOT, sourceHct, dark, platform, contrastLevel,
            ),
        )
        return scheme.toColorScheme()
    }
}
