package com.kidguard.app.data.repository

import com.kidguard.app.core.security.WebLinkMatcher
import com.kidguard.app.data.local.db.BlockedLinkDao
import com.kidguard.app.data.local.db.BlockedLinkEntity
import com.kidguard.app.di.IoDispatcher
import com.kidguard.app.domain.model.BlockedLink
import com.kidguard.app.domain.repository.BlockedLinksRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BlockedLinksRepositoryImpl @Inject constructor(
    private val blockedLinkDao: BlockedLinkDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : BlockedLinksRepository {

    override val allBlockedLinksFlow: Flow<List<BlockedLink>> =
        blockedLinkDao.observeAllBlockedLinks().map { list ->
            list.map(BlockedLinkEntity::toDomain)
        }

    override val activePatternsFlow: Flow<Set<String>> =
        blockedLinkDao.observeEnabledPatterns().map { patterns ->
            patterns.toSet()
        }

    override suspend fun addBlockedLink(rawInput: String): Result<BlockedLink> =
        withContext(ioDispatcher) {
            val normalized = WebLinkMatcher.normalizeRuleEntry(rawInput)
            if (normalized.isEmpty()) {
                return@withContext Result.failure(
                    IllegalArgumentException("Enter a valid domain or link (e.g. tiktok.com or facebook.com/reel)")
                )
            }
            val existing = blockedLinkDao.getByPattern(normalized)
            val now = System.currentTimeMillis()
            val entity = BlockedLinkEntity(
                id = existing?.id ?: 0L,
                pattern = normalized,
                isEnabled = true,
                createdAtEpochMillis = existing?.createdAtEpochMillis ?: now
            )
            val id = blockedLinkDao.upsertLink(entity)
            val resolvedId = if (entity.id != 0L) entity.id else id
            Result.success(entity.copy(id = resolvedId).toDomain())
        }

    override suspend fun setLinkEnabled(id: Long, enabled: Boolean) = withContext(ioDispatcher) {
        blockedLinkDao.setEnabled(id, enabled)
    }

    override suspend fun deleteBlockedLink(id: Long) = withContext(ioDispatcher) {
        blockedLinkDao.deleteById(id)
    }
}
