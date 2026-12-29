package com.kineticafeel.shortdrama.data

import com.kineticafeel.shortdrama.data.db.RecommendationHistoryDao
import com.kineticafeel.shortdrama.data.db.RecommendationHistoryEntity

/** No locale/channel/expiry in the key: a played recommendation stays consumed. */
internal class ForYouRecommendationHistory(
    private val dao: RecommendationHistoryDao,
    private val owner: String,
) {
    suspend fun startedIds(): Set<String> = dao.startedIds(owner).toSet()

    suspend fun recordStarted(dramaId: String) {
        dao.insert(RecommendationHistoryEntity(owner, dramaId, System.currentTimeMillis()))
    }
}

internal data class ForYouInitialPage(
    val feed: DramaFeedPage,
    val recommendationIds: Set<String>,
)
