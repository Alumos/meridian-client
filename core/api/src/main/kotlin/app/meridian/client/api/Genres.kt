package app.meridian.client.api

/** TMDb genre ids in Chinese, the same names the web discover page uses. */
private val MovieGenres = mapOf(
    28 to "动作", 12 to "冒险", 16 to "动画", 35 to "喜剧", 80 to "犯罪", 99 to "纪录", 18 to "剧情",
    10751 to "家庭", 14 to "奇幻", 36 to "历史", 27 to "恐怖", 10402 to "音乐", 9648 to "悬疑",
    10749 to "爱情", 878 to "科幻", 53 to "惊悚", 10752 to "战争", 37 to "西部",
)

private val TvGenres = mapOf(
    10759 to "动作冒险", 10762 to "儿童", 10764 to "真人秀", 10765 to "科幻奇幻", 10768 to "战争政治",
)

/** Names of [ids] that are known, in their order; series-only ids map too. */
fun genreNames(ids: List<Int>): List<String> = ids.mapNotNull { MovieGenres[it] ?: TvGenres[it] }.distinct()
