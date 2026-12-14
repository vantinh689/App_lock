package com.kidguard.app.ui.contentfilter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kidguard.app.core.security.HarmfulWebCatalog
import com.kidguard.app.core.system.SystemProtectionPackages
import com.kidguard.app.core.system.apps.InstalledAppsScanner
import com.kidguard.app.domain.model.AppCategory
import com.kidguard.app.domain.model.BlockedLink
import com.kidguard.app.domain.model.SecurityConfig
import com.kidguard.app.domain.repository.BlockedLinksRepository
import com.kidguard.app.domain.repository.LockedAppsRepository
import com.kidguard.app.domain.repository.SettingsRepository
import com.kidguard.app.domain.usecase.ToggleKidModeUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ContentFilterUiState(
    val securityConfig: SecurityConfig = SecurityConfig(),
    val detectedGamesCount: Int = 0,
    val kidModeLockedAppLabels: List<String> = emptyList(),
    val kidModeWebRules: List<String> = emptyList(),
    val blockYoutubeShorts: Boolean = false,
    val blockFacebookReels: Boolean = false,
    val blockedLinks: List<BlockedLink> = emptyList(),
    val inputDraft: String = "",
    val inputError: String? = null
)

@HiltViewModel
class ContentFilterViewModel @Inject constructor(
    private val blockedLinksRepository: BlockedLinksRepository,
    private val settingsRepository: SettingsRepository,
    private val lockedAppsRepository: LockedAppsRepository,
    private val toggleKidModeUseCase: ToggleKidModeUseCase,
    private val installedAppsScanner: InstalledAppsScanner
) : ViewModel() {

    private data class DraftState(
        val input: String = "",
        val error: String? = null,
        val gamesCount: Int = 0,
        val installedApps: List<com.kidguard.app.core.system.apps.InstalledAppInfo> = emptyList()
    )

    private val draftFlow = MutableStateFlow(DraftState())

    init {
        viewModelScope.launch {
            val installed = installedAppsScanner.getInstalledApps()
            val gamesCount = installed.count { it.category == AppCategory.GAMES }
            draftFlow.update { it.copy(gamesCount = gamesCount, installedApps = installed) }
        }
    }

    val uiState: StateFlow<ContentFilterUiState> = combine(
        settingsRepository.securityConfigFlow,
        blockedLinksRepository.allBlockedLinksFlow,
        lockedAppsRepository.allTrackedAppsFlow,
        draftFlow
    ) { config, links, trackedApps, draft ->
        val kidModeAppLabels = if (!config.kidModeEnabled) {
            emptyList()
        } else {
            val trackedLocked = trackedApps.filter { it.isLocked }.associateBy { it.packageName }
            draft.installedApps.filter { app ->
                (config.kidModeBlockAppInstalls && app.packageName in SystemProtectionPackages.KID_MODE_INSTALL_BLOCKERS) ||
                    (config.kidModeBlockShortVideos && app.packageName in SystemProtectionPackages.SHORT_VIDEO_APPS) ||
                    (config.kidModeLockGames && app.category == AppCategory.GAMES) ||
                    (app.packageName in trackedLocked && (app.category == AppCategory.GAMES || app.packageName in SystemProtectionPackages.KID_MODE_INSTALL_BLOCKERS))
            }.map { it.appLabel }
        }
        val kidModeWebRules = buildList {
            if (config.kidModeEnabled && config.kidModeBlockShortVideos) {
                addAll(HarmfulWebCatalog.SHORT_VIDEO_WEB_RULES.sorted())
            }
            if (config.kidModeEnabled && config.kidModeBlockHarmfulWeb) {
                addAll(HarmfulWebCatalog.HARMFUL_AND_SIDELOAD_DOMAINS.sorted())
            }
        }
        ContentFilterUiState(
            securityConfig = config,
            detectedGamesCount = draft.gamesCount,
            kidModeLockedAppLabels = kidModeAppLabels,
            kidModeWebRules = kidModeWebRules,
            blockYoutubeShorts = config.blockYoutubeShorts,
            blockFacebookReels = config.blockFacebookReels,
            blockedLinks = links,
            inputDraft = draft.input,
            inputError = draft.error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ContentFilterUiState()
    )

    fun onInputChanged(value: String) {
        draftFlow.update { it.copy(input = value, error = null) }
    }

    fun submitDraftLink() {
        val raw = draftFlow.value.input
        addLinkRule(raw, clearDraftOnSuccess = true)
    }

    fun quickAddPreset(preset: String) {
        addLinkRule(preset, clearDraftOnSuccess = false)
    }

    private fun addLinkRule(raw: String, clearDraftOnSuccess: Boolean) {
        viewModelScope.launch {
            val result = blockedLinksRepository.addBlockedLink(raw)
            if (result.isSuccess) {
                if (clearDraftOnSuccess) {
                    draftFlow.update { DraftState() }
                } else {
                    draftFlow.update { it.copy(error = null) }
                }
            } else {
                draftFlow.update {
                    it.copy(
                        error = result.exceptionOrNull()?.message
                            ?: "Invalid link or domain"
                    )
                }
            }
        }
    }

    fun toggleLinkEnabled(link: BlockedLink, enabled: Boolean) {
        viewModelScope.launch {
            blockedLinksRepository.setLinkEnabled(link.id, enabled)
        }
    }

    fun deleteLink(link: BlockedLink) {
        viewModelScope.launch {
            blockedLinksRepository.deleteBlockedLink(link.id)
        }
    }

    fun setBlockYoutubeShorts(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBlockYoutubeShorts(enabled)
        }
    }

    fun setBlockFacebookReels(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBlockFacebookReels(enabled)
        }
    }

    fun setKidModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            toggleKidModeUseCase.setKidModeEnabled(enabled)
        }
    }

    fun updateKidModeSubOptions(
        blockHarmfulWeb: Boolean,
        blockShortVideos: Boolean,
        blockAppInstalls: Boolean,
        lockGames: Boolean
    ) {
        viewModelScope.launch {
            toggleKidModeUseCase.updateSubOptions(
                blockHarmfulWeb = blockHarmfulWeb,
                blockShortVideos = blockShortVideos,
                blockAppInstalls = blockAppInstalls,
                lockGames = lockGames
            )
        }
    }
}
