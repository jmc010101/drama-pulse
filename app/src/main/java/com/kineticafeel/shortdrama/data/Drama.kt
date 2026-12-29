package com.kineticafeel.shortdrama.data

/** 进度条上的金币奖励点（占总时长比例）。金钱相关，后端暂无，先用常量。 */
val DEFAULT_REWARD_FRACTIONS = listOf(0.60f, 0.93f)

/** 短剧内容类型，对应后端 Drama.type。 */
enum class DramaType(val wire: String) {
    /** 漫剧。 */
    COMIC("comic"),

    /** 真人剧。 */
    LIVE("live");

    companion object {
        fun fromWire(value: String?): DramaType? = when (value.orEmpty().trim().lowercase()) {
            COMIC.wire -> COMIC
            LIVE.wire -> LIVE
            else -> null
        }
    }
}

/** 短剧版权状态，对应后端 Drama.copyright。 */
enum class DramaCopyright(val wire: String) {
    OWNED("owned"),
    UNLICENSED("unlicensed");

    companion object {
        fun fromWire(value: String?): DramaCopyright? = entries.firstOrNull {
            it.wire.equals(value.orEmpty().trim(), ignoreCase = true)
        }
    }
}

/** 短剧列表 / Feed 的内容类型筛选；ALL 对应不传后端 type 参数。 */
enum class DramaTypeFilter(val wire: String) {
    /** 全部剧种：真人剧 + 漫剧。 */
    ALL(""),

    /** 只看漫剧。 */
    COMIC(DramaType.COMIC.wire),

    /** 只看真人剧。 */
    LIVE(DramaType.LIVE.wire),
}

/**
 * 一部短剧。对应后端 `/client/v2/dramas` 的 DramaCard。
 *
 * @param id        UUID
 * @param title     标题
 * @param episodes  总集数（total_episodes）
 * @param cover     封面 URL（可能为空串）
 * @param description 简介
 * @param type      短剧类型：live 真人剧，comic 漫剧
 * @param copyright 版权状态：owned 有版权，unlicensed 无版权
 * @param firstEpisodeUrl Feed 接口 first_ep=true 时带的首集播放地址（推荐流/直接起播用）
 * @param firstEpisodeCaptions Feed 接口 first_ep=true 时带的首集外挂字幕
 *
 * favorites/likes 字符串保留用于读取旧版磁盘缓存；互动 UI 使用数值字段。
 * views 使用服务端 total_play_count；tag/genres 继续保持原页面展示策略。
 */
data class Drama(
    val id: String,
    val title: String,
    val episodes: Int,
    val cover: String,
    val description: String,
    val type: DramaType? = null,
    val copyright: DramaCopyright? = null,
    val firstEpisodeUrl: String? = null,
    val firstEpisodeCaptions: Map<String, CaptionTrack> = emptyMap(),
    val tag: String = "",
    val favorites: String = "",
    val likes: String = "",
    val views: String = "",
    val genres: List<String> = emptyList(),
    /** Actual metadata language returned by the backend, which may have fallen back to English. */
    val locale: String? = null,
    /** V2 numeric counts; null means an older cache has no server value. */
    val favoriteCount: Long? = null,
    val isFavorited: Boolean? = null,
    val firstEpisode: Episode? = null,
    /** Preserve new server categories without changing the existing UI categories. */
    val typeCode: String? = type?.wire,
)

/** 随机刷剧 Feed 一页数据。nextCursor 为空表示没有下一页。 */
data class DramaFeedPage(
    val dramas: List<Drama>,
    val nextCursor: String?,
    val seed: String?,
    val total: Int,
)

/** 外挂字幕轨道。后端 captions 对象里每个语言 key 对应一条字幕。 */
data class CaptionTrack(
    val url: String,
    val format: String,
)

/**
 * 一集短剧。对应后端详情里的 Episode。
 *
 * @param dramaId         所属短剧 id（UUID）
 * @param index           集号（episode_no，1-based）
 * @param videoUrl        播放地址（mp4）
 * @param captions        外挂字幕，key 为后端语言标签（如 en-US）
 * @param rewardFractions 金币奖励点（金钱相关，由总开关决定是否展示）
 */
data class Episode(
    val dramaId: String,
    val index: Int,
    val videoUrl: String,
    val captions: Map<String, CaptionTrack> = emptyMap(),
    val rewardFractions: List<Float> = DEFAULT_REWARD_FRACTIONS,
    val id: String? = null,
    val likeCount: Long? = null,
    val isLiked: Boolean? = null,
    val playCount: Long? = null,
)
