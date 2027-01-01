package local.powerexempt.data

import java.util.Locale

/**
 * 界面用哪种语言：系统语言是中文就用中文，其余一律英文。跟着系统走，应用里不另设开关；
 * 安卓 13 起在系统设置里单独给这个应用选了语言的话，[Locale.getDefault] 给的就是选的那个。
 * 每次用到都现查，所以换了语言不用重启应用。
 */
object Lang {
    /** 不为空时不看系统语言：预览、检查和测试用它固定成中文（false）或英文（true），结果才不随电脑的语言变。 */
    @Volatile var pinned: Boolean? = null

    val english: Boolean get() = pinned ?: (Locale.getDefault().language != "zh")
}

/**
 * 按当前语言取一句话。中文原文和英文译文写在一起，改一处时不会漏掉另一处。
 * 带标签的枚举和顶层的表不能在初始化时就取好，要留着两种写法，用到时再取，否则换了语言还是旧的。
 */
fun tr(zh: String, en: String): String = if (Lang.english) en else zh

/** 英文里跟在数量后面的名词：正好 1 个用单数，其余用复数。中文用不到。 */
fun plural(n: Number, one: String, many: String = one + "s"): String = if (n.toLong() == 1L) one else many
