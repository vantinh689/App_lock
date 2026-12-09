package com.kidguard.app.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.kidguard.app.R
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.data.ParentAuthSession
import com.kidguard.app.databinding.ActivityAppPickerBinding
import java.util.concurrent.Executors

class AppPickerActivity : AppCompatActivity() {

    private data class CachedPackageMeta(
        val packageName: String,
        val label: String,
        val icon: Drawable,
        val isSystemApp: Boolean
    )

    private lateinit var binding: ActivityAppPickerBinding
    private lateinit var prefs: GuardPrefs
    private lateinit var adapter: AppListAdapter
    private val executor = Executors.newSingleThreadExecutor()
    private var isStudyModePicker = false
    private var navigatingBackToDashboard = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!ParentAuthSession.isAuthenticated) {
            finish()
            return
        }

        WindowInsetsHelper.configureEdgeToEdge(this, lightSystemBars = true)
        binding = ActivityAppPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        WindowInsetsHelper.applySafeInsets(
            binding.root,
            applyTop = true,
            applyBottom = true,
            applyHorizontal = true,
            includeImeBottom = true
        )

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    navigateBackToDashboard()
                }
            }
        )

        isStudyModePicker = intent.getBooleanExtra(EXTRA_STUDY_PICKER, false)
        prefs = GuardPrefs(this)
        setupUi()

        val savedQuery = savedInstanceState?.getString(STATE_SEARCH_QUERY).orEmpty()
        val savedFilterId = savedInstanceState?.getInt(STATE_FILTER_CHIP_ID, R.id.chipAll) ?: R.id.chipAll
        if (savedFilterId != R.id.chipAll) {
            binding.chipGroupFilter.check(savedFilterId)
        }
        if (savedQuery.isNotEmpty()) {
            binding.etSearch.setText(savedQuery)
            binding.etSearch.setSelection(savedQuery.length)
        }

        val cached = if (savedInstanceState != null) rotationMetaCache else null
        if (cached != null) {
            bindEntriesFromMeta(cached)
        } else {
            rotationMetaCache = null
            loadAllAppsAsync()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::binding.isInitialized) {
            outState.putString(STATE_SEARCH_QUERY, binding.etSearch.text?.toString().orEmpty())
            outState.putInt(STATE_FILTER_CHIP_ID, binding.chipGroupFilter.checkedChipId)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!ParentAuthSession.isAuthenticated) {
            finish()
        }
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isInMultiWindowMode && !isTopResumedActivity && !navigatingBackToDashboard) {
            ParentAuthSession.revoke()
            finish()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !navigatingBackToDashboard) {
            ParentAuthSession.revoke()
            if (!isFinishing) {
                finish()
            }
        }
    }

    private fun navigateBackToDashboard() {
        navigatingBackToDashboard = true
        finish()
    }

    private fun getSelectedSet(): Set<String> =
        if (isStudyModePicker) prefs.getStudyAllowedPackages() else prefs.getBlockedPackages()

    private fun saveSelectedSet(set: Set<String>) {
        if (isStudyModePicker) prefs.setStudyAllowedPackages(set) else prefs.setBlockedPackages(set)
    }

    private fun setupUi() {
        binding.btnBack.setOnClickListener { navigateBackToDashboard() }

        if (isStudyModePicker) {
            binding.tvPickerTitle.text = "Ứng dụng cho phép trong Giờ học"
            binding.chipBlocked.text = "Được phép học"
            binding.btnPresetMedia.visibility = View.GONE
            binding.btnPresetStores.visibility = View.GONE
        }

        adapter = AppListAdapter(
            onEmptyChanged = { isEmpty ->
                binding.tvEmptyApps.visibility = if (isEmpty) View.VISIBLE else View.GONE
            }
        ) { entry, isChecked ->
            val updated = getSelectedSet().toMutableSet()
            if (isChecked) updated.add(entry.packageName) else updated.remove(entry.packageName)
            saveSelectedSet(updated)
            updateCountText(updated.size)
        }

        binding.rvAllApps.apply {
            layoutManager = LinearLayoutManager(this@AppPickerActivity)
            adapter = this@AppPickerActivity.adapter
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                adapter.filter(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            val mode = when (checkedIds.firstOrNull()) {
                R.id.chipBlocked -> AppFilterMode.BLOCKED_ONLY
                R.id.chipUser -> AppFilterMode.USER_APPS
                R.id.chipSystem -> AppFilterMode.SYSTEM_APPS
                else -> AppFilterMode.ALL
            }
            adapter.setFilterMode(mode)
        }

        binding.btnPresetMedia.setOnClickListener {
            val updated = prefs.getBlockedPackages().toMutableSet()
            updated.addAll(GuardPrefs.DEFAULT_BLOCKED_PACKAGES)
            prefs.setBlockedPackages(updated)
            adapter.refreshFromBlockedSet(updated)
            updateCountText(updated.size)
            Toast.makeText(this, "Đã chọn khóa YouTube, Chrome, Google & trình duyệt", Toast.LENGTH_SHORT).show()
        }

        binding.btnPresetStores.setOnClickListener {
            val updated = prefs.getBlockedPackages().toMutableSet()
            updated.add("com.android.vending")
            updated.add("com.sec.android.app.samsungapps")
            prefs.setBlockedPackages(updated)
            adapter.refreshFromBlockedSet(updated)
            updateCountText(updated.size)
            Toast.makeText(this, "Đã chọn khóa CH Play & Galaxy Store", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bindEntriesFromMeta(metaList: List<CachedPackageMeta>) {
        val selected = getSelectedSet()
        val entries = metaList.map { meta ->
            AppEntry(
                packageName = meta.packageName,
                label = meta.label,
                icon = meta.icon,
                isSystemApp = meta.isSystemApp,
                isBlocked = selected.contains(meta.packageName)
            )
        }.sortedWith(
            compareByDescending<AppEntry> { it.isBlocked }
                .thenBy { it.label.lowercase() }
        )
        binding.progressLoading.visibility = View.GONE
        adapter.submitList(entries)
        updateCountText(selected.size)
    }

    private fun loadAllAppsAsync() {
        binding.progressLoading.visibility = View.VISIBLE
        binding.tvEmptyApps.visibility = View.GONE
        executor.execute {
            val selected = getSelectedSet()
            val pm = packageManager

            val launchIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = pm.queryIntentActivities(launchIntent, PackageManager.MATCH_ALL)
            val packageSet = linkedSetOf<String>()

            for (ri in resolveInfos) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg != packageName) packageSet.add(pkg)
            }

            // Always include key browsers, stores, and currently selected packages
            val extraPackages = GuardPrefs.DEFAULT_BLOCKED_PACKAGES +
                GuardPrefs.KNOWN_BROWSER_PACKAGES +
                selected +
                setOf("com.android.vending", "com.sec.android.app.samsungapps")

            for (pkg in extraPackages) {
                if (pkg == packageName) continue
                try {
                    pm.getApplicationInfo(pkg, 0)
                    packageSet.add(pkg)
                } catch (_: PackageManager.NameNotFoundException) {
                }
            }

            val metaList = packageSet.mapNotNull { pkg ->
                try {
                    val info = pm.getApplicationInfo(pkg, 0)
                    val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                    CachedPackageMeta(
                        packageName = pkg,
                        label = pm.getApplicationLabel(info).toString(),
                        icon = pm.getApplicationIcon(info),
                        isSystemApp = isSystem
                    )
                } catch (_: Exception) {
                    null
                }
            }

            if (Thread.currentThread().isInterrupted) return@execute
            rotationMetaCache = metaList

            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    bindEntriesFromMeta(metaList)
                }
            }
        }
    }

    private fun updateCountText(selectedCount: Int) {
        binding.tvSelectedCount.text = if (isStudyModePicker) {
            "Đang cho phép $selectedCount ứng dụng học tập"
        } else {
            "Đang khóa $selectedCount ứng dụng"
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        if (!isChangingConfigurations) {
            rotationMetaCache = null
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_STUDY_PICKER = "extra_study_picker"
        private const val STATE_SEARCH_QUERY = "state_search_query"
        private const val STATE_FILTER_CHIP_ID = "state_filter_chip_id"

        @Volatile
        private var rotationMetaCache: List<CachedPackageMeta>? = null
    }
}
