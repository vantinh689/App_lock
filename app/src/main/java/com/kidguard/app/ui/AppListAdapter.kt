package com.kidguard.app.ui

import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.kidguard.app.databinding.ItemAppBinding

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable,
    val isSystemApp: Boolean,
    var isBlocked: Boolean
)

enum class AppFilterMode {
    ALL,
    BLOCKED_ONLY,
    USER_APPS,
    SYSTEM_APPS
}

class AppListAdapter(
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
        currentQuery = query.trim().lowercase()
        applyFilter()
    }

    fun setFilterMode(mode: AppFilterMode) {
        currentFilterMode = mode
        applyFilter()
    }

    fun refreshFromBlockedSet(blocked: Set<String>) {
        allItems.forEach { it.isBlocked = blocked.contains(it.packageName) }
        applyFilter()
    }

    private fun applyFilter() {
        visibleItems = allItems.filter { item ->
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
        notifyDataSetChanged()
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
                item.isBlocked = isChecked
                onToggle(item, isChecked)
                if (currentFilterMode == AppFilterMode.BLOCKED_ONLY && !isChecked) {
                    applyFilter()
                }
            }
            binding.root.setOnClickListener {
                binding.switchBlockApp.toggle()
            }
        }
    }
}
