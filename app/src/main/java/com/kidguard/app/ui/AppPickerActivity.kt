package com.kidguard.app.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import com.kidguard.app.R
import com.kidguard.app.data.GuardPrefs
import com.kidguard.app.databinding.ActivityAppPickerBinding
import java.util.concurrent.Executors

class AppPickerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAppPickerBinding
    private lateinit var prefs: GuardPrefs
    private lateinit var adapter: AppListAdapter
    private val executor = Executors.newSingleThreadExecutor()
    private var isStudyModePicker = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAppPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        isStudyModePicker = intent.getBooleanExtra(EXTRA_STUDY_PICKER, false)
        prefs = GuardPrefs(this)
        setupUi()
        loadAllAppsAsync()
    }

    private fun getSelectedSet(): Set<String> =
        if (isStudyModePicker) prefs.getStudyAllowedPackages() else prefs.getBlockedPackages()

    private fun saveSelectedSet(set: Set<String>) {
        if (isStudyModePicker) prefs.setStudyAllowedPackages(set) else prefs.setBlockedPackages(set)
    }

    private fun setupUi() {
        binding.btnBack.setOnClickListener { finish() }

        if (isStudyModePicker) {
            binding.tvPickerTitle.text = "Ứng dụng cho phép trong Giờ học"
            binding.chipBlocked.text = "Được phép học"
            binding.btnPresetMedia.visibility = View.GONE
            binding.btnPresetStores.visibility = View.GONE
        }

        adapter = AppListAdapter { entry, isChecked ->
            val updated = getSelectedSet().toMutableSet()
            if (isChecked) updated.add(entry.packageName) else updated.remove(entry.packageName)
            saveSelectedSet(updated)
            updateCountText(updated.size)
        }

        binding.rvAllApps.apply {
            layoutManager = LinearLayoutManager(this@AppPickerActivity)
            adapter = this@AppPickerActivity.adapter
            addItemDecoration(DividerItemDecoration(this@AppPickerActivity, DividerItemDecoration.VERTICAL))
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

    private fun loadAllAppsAsync() {
        binding.progressLoading.visibility = View.VISIBLE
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

            val entries = packageSet.mapNotNull { pkg ->
                try {
                    val info = pm.getApplicationInfo(pkg, 0)
                    val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                    AppEntry(
                        packageName = pkg,
                        label = pm.getApplicationLabel(info).toString(),
                        icon = pm.getApplicationIcon(info),
                        isSystemApp = isSystem,
                        isBlocked = selected.contains(pkg)
                    )
                } catch (_: Exception) {
                    null
                }
            }.sortedWith(
                compareByDescending<AppEntry> { it.isBlocked }
                    .thenBy { it.label.lowercase() }
            )

            runOnUiThread {
                binding.progressLoading.visibility = View.GONE
                adapter.submitList(entries)
                updateCountText(selected.size)
            }
        }
    }

    private fun updateCountText(selectedCount: Int) {
        binding.tvSelectedCount.text = if (isStudyModePicker) {
            "Cho phép $selectedCount ứng dụng học tập"
        } else {
            "Đang chọn khóa $selectedCount ứng dụng"
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_STUDY_PICKER = "extra_study_picker"
    }
}
