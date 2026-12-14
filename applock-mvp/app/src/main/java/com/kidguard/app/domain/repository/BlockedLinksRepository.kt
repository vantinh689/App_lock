package com.kidguard.app.domain.repository

import com.kidguard.app.domain.model.BlockedLink
import kotlinx.coroutines.flow.Flow

interface BlockedLinksRepository {
    val allBlockedLinksFlow: Flow<List<BlockedLink>>
    val activePatternsFlow: Flow<Set<String>>

    suspend fun addBlockedLink(rawInput: String): Result<BlockedLink>
    suspend fun setLinkEnabled(id: Long, enabled: Boolean)
    suspend fun deleteBlockedLink(id: Long)
}
