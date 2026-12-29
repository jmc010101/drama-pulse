package com.kineticafeel.shortdrama.data.economy

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 达标时的上报快照。放在同一事务中，跨页面和进程重启时可独立恢复埋点与旧提现投递。
 *
 * @property id 事件名与剧集组成的本地去重键。数数侧再加入稳定的安装标识。
 * @property eventName 公共埋点事件名。有效观看与内容完播分别使用各自的事件名。
 * @property dramaId 服务端剧集所属短剧的稳定 ID。
 * @property episodeIndex 从 1 开始的集号。
 * @property episodeDurationMillis 达标时确认的媒体总时长，单位毫秒。
 * @property watchDurationMillis 累计有效实际播放耗时，单位毫秒，重看区间仍可贡献。
 * @property coverageDurationMillis 实际播放区间去重后的媒体时长，单位毫秒。
 * @property naturalEnd 本次达标时是否已有自然播放到尾的证据。
 * @property ruleVersion 用于解释该事件所采用的有效观看与完播规则。
 * @property createdAtMillis 达标的 Unix 时间戳，单位毫秒。
 * @property marketKey 达标时的业务市场，用于埋点地区属性和旧提现上报路由。
 * @property languageTag 达标时的 App 语言标签。
 * @property thinkingPending 是否仍待数数 SDK 接收，沿用 v4 的 analyticsPending 列。
 * @property firebasePending 是否仍待 Firebase SDK 接收。
 * @property payoutPending 旧提现风控是否仍待投递，仅内容完播会创建此状态。
 * @property payoutRetryCount 旧提现风控遭遇服务端限流后的重试次数。
 * @property payoutNextAttemptAtMillis 旧提现风控的下次可发送时间，Unix 毫秒。
 * @property payoutInFlight 旧提现请求已开始发送，重启后按结果不确定处理。
 */
@Entity(tableName = "playback_report")
data class PlaybackReportEntity(
    @PrimaryKey val id: String,
    val eventName: String,
    val dramaId: String,
    val episodeIndex: Int,
    val episodeDurationMillis: Long,
    val watchDurationMillis: Long,
    val coverageDurationMillis: Long,
    val naturalEnd: Boolean,
    val ruleVersion: Int,
    val createdAtMillis: Long,
    val marketKey: String,
    val languageTag: String?,
    @ColumnInfo(name = "analyticsPending") val thinkingPending: Boolean = true,
    val payoutPending: Boolean = false,
    val payoutRetryCount: Int = 0,
    val payoutNextAttemptAtMillis: Long = 0,
    val payoutInFlight: Boolean = false,
    @ColumnInfo(defaultValue = "1") val firebasePending: Boolean = true,
)
