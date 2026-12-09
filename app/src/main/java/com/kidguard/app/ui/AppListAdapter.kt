package com.kidguard.app.ui

import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.kidguard.app.databinding.ItemAppBinding

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable,
    val isSystemApp: Boolean,
    val isBlocked: Boolean
)

enum class AppFilterMode {
    ALL,
    BLOCKED_ONLY,
    USER_APPS,
    SYSTEM_APPS
}

class AppListAdapter(
    private val onEmptyChanged: ((Boolean) -> Unit)? = null,
    private val onToggle: (AppEntry, Boolean) -> Unit
) : RecyclerView.Adapter<AppListAdapter.AppViewHolder>() {

    private var allItems: List<AppEntry> = emptyList()
    private var visibleItems: List<AppEntry> = emptyList()
    private var currentQuery: String = ""
    private var currentFilterMode: AppFilterMode = AppFilterMode.ALL

    fun submitList(items: List<AppEntry>) {
        allItems = items
        applyFilter()
    }

    fun filter(query: String) {
        val normalized = query.trim().lowercase()
        if (currentQuery == normalized) return
        currentQuery = normalized
        applyFilter()
    }

    fun setFilterMode(mode: AppFilterMode) {
        if (currentFilterMode == mode) return
        currentFilterMode = mode
        applyFilter()
    }

    fun refreshFromBlockedSet(blocked: Set<String>) {
        allItems = allItems.map { entry ->
            val shouldBlock = blocked.contains(entry.packageName)
            if (entry.isBlocked == shouldBlock) entry else entry.copy(isBlocked = shouldBlock)
        }
        applyFilter()
    }

    private fun updateSingleEntryBlocked(packageName: String, isBlocked: Boolean) {
        allItems = allItems.map { entry ->
            if (entry.packageName == packageName && entry.isBlocked != isBlocked) {
                entry.copy(isBlocked = isBlocked)
            } else {
                entry
            }
        }
        if (currentFilterMode == AppFilterMode.BLOCKED_ONLY && !isBlocked) {
            applyFilter()
        } else {
            visibleItems = visibleItems.map { entry ->
                if (entry.packageName == packageName && entry.isBlocked != isBlocked) {
                    entry.copy(isBlocked = isBlocked)
                } else {
                    entry
                }
            }
        }
    }

    private fun applyFilter() {
        val oldList = visibleItems
        val newList = allItems.filter { item ->
            val matchesMode = when (currentFilterMode) {
                AppFilterMode.ALL -> true
                AppFilterMode.BLOCKED_ONLY -> item.isBlocked
                AppFilterMode.USER_APPS -> !item.isSystemApp
                AppFilterMode.SYSTEM_APPS -> item.isSystemApp
            }
            val matchesQuery = currentQuery.isEmpty() ||
                item.label.lowercase().contains(currentQuery) ||
                item.packageName.lowercase().contains(currentQuery)
            matchesMode && matchesQuery
        }

        val diffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldList.size
            override fun getNewListSize(): Int = newList.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return oldList[oldItemPosition].packageName == newList[newItemPosition].packageName
            }

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val old = oldList[oldItemPosition]
                val cur = newList[newItemPosition]
                return old.isBlocked == cur.isBlocked &&
                    old.label == cur.label &&
                    old.isSystemApp == cur.isSystemApp
            }
        })
        visibleItems = newList
        diffResult.dispatchUpdatesTo(this)
        onEmptyChanged?.invoke(allItems.isNotEmpty() && visibleItems.isEmpty())
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val binding = ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return AppViewHolder(binding)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        holder.bind(visibleItems[position])
    }

    override fun getItemCount(): Int = visibleItems.size

    inner class AppViewHolder(private val binding: ItemAppBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AppEntry) {
            binding.ivAppIcon.setImageDrawable(item.icon)
            binding.tvAppName.text = item.label
            binding.tvPackageName.text = item.packageName

            binding.switchBlockApp.setOnCheckedChangeListener(null)
            binding.switchBlockApp.isChecked = item.isBlocked
            binding.switchBlockApp.setOnCheckedChangeListener { _, isChecked ->
                updateSingleEntryBlocked(item.packageName, isChecked)
                onToggle(item, isChecked)
            }
            binding.root.setOnClickListener {
                binding.switchBlockApp.toggle()
            }
        }
    }
}
