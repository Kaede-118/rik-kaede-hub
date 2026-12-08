package me.rerere.rikkahub.utils

import android.content.Context
import androidx.annotation.DrawableRes
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.datastore.AppIcon
import me.rerere.rikkahub.data.datastore.SettingsStore
import org.koin.java.KoinJavaComponent.getKoin

/**
 * 通知栏小图标。
 *
 * 状态栏只接受单色 alpha 剪影（系统会统一染色），所以每个桌面图标主题都配了一张
 * 简化的单色图；通知按当前 [AppIcon] 设置取用，和桌面图标保持同一主题。
 */
object NotificationIcon {
    private const val PREFS = "app_icon_cache"
    private const val KEY = "app_icon"

    /** 主题 → 单色通知图标（对应 res/drawable-* 下的 ic_stat_*） */
    @DrawableRes
    private val iconRes = mapOf(
        AppIcon.RABBIT to R.drawable.ic_stat_rabbit,
        AppIcon.CAT_BODY to R.drawable.ic_stat_cat_body,
        AppIcon.CAT_HEAD to R.drawable.ic_stat_cat_head,
        AppIcon.EARTH to R.drawable.ic_stat_earth,
        AppIcon.CAT_CUTE to R.drawable.ic_stat_cat_cute,
        AppIcon.GOOGLE to R.drawable.ic_stat_google,
    )

    /**
     * 切换桌面图标时同步写一份缓存。
     *
     * 通知可能在设置流加载完成之前就构建（例如开机自启的前台服务），
     * 只读设置会拿到默认的兔盔，缓存能保证记住用户真正选过的主题。
     */
    fun remember(context: Context, icon: AppIcon) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, icon.name)
            .apply()
    }

    /**
     * 当前设置对应的通知小图标。
     *
     * 取不到缓存/设置（进程极早期）时退回应用级单色图标，保证通知能构建出来。
     */
    @DrawableRes
    fun current(): Int {
        val icon = cachedIcon() ?: settingsIcon() ?: AppIcon.CAT_HEAD
        return iconRes[icon] ?: R.drawable.ic_stat_rikkahub
    }

    private fun cachedIcon(): AppIcon? = runCatching {
        val context = getKoin().get<Context>()
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null)
            ?: return null
        AppIcon.valueOf(name)
    }.getOrNull()

    private fun settingsIcon(): AppIcon? = runCatching {
        getKoin().get<SettingsStore>().settingsFlow.value.displaySetting.appIcon
    }.getOrNull()
}
