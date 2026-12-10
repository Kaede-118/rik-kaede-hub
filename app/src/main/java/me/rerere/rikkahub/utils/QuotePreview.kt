package me.rerere.rikkahub.utils

/**
 * 生成引用预览文本。
 *
 * 只取第一行会把 `[emoji:xx]` 贴纸占位符当成全部内容，所以先：
 * 1) 剥掉 `[emoji:xxx]` 占位符；
 * 2) 把换行与连续空白压成一个空格；
 * 3) 再按字数截断。
 *
 * @param maxChars 预览最大字数，默认 40（与引用卡片一致）
 */
fun String.toQuotePreview(maxChars: Int = 40): String =
    replace(Regex("\\[emoji:[^\\]]*]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(maxChars)