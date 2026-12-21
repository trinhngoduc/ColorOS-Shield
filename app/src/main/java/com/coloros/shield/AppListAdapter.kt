package com.coloros.shield

import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable?
)

class AppListAdapter(
    private val isBlockedProvider: (String) -> Boolean,
    private val usageMetaProvider: (String) -> String,
    private val groupBadgeProvider: (String) -> String,
    private val onToggleBlocked: (String, Boolean) -> Unit
) : ListAdapter<AppEntry, AppListAdapter.AppViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
        return AppViewHolder(view)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class AppViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivIcon: ImageView = itemView.findViewById(R.id.ivAppIcon)
        private val tvLabel: TextView = itemView.findViewById(R.id.tvAppLabel)
        private val tvPackage: TextView = itemView.findViewById(R.id.tvAppPackage)
        private val tvUsage: TextView = itemView.findViewById(R.id.tvAppUsageMeta)
        private val tvGroupBadge: TextView = itemView.findViewById(R.id.tvAppGroupBadge)
        private val checkBox: MaterialCheckBox = itemView.findViewById(R.id.cbBlocked)

        fun bind(entry: AppEntry) {
            tvLabel.text = entry.label
            tvPackage.text = entry.packageName
            tvUsage.text = usageMetaProvider(entry.packageName)
            tvGroupBadge.text = groupBadgeProvider(entry.packageName)

            if (entry.icon != null) {
                ivIcon.setImageDrawable(entry.icon)
            } else {
                ivIcon.setImageResource(android.R.drawable.sym_def_app_icon)
            }

            checkBox.setOnCheckedChangeListener(null)
            checkBox.isChecked = isBlockedProvider(entry.packageName)
            checkBox.setOnCheckedChangeListener { _, isChecked ->
                onToggleBlocked(entry.packageName, isChecked)
                tvGroupBadge.text = groupBadgeProvider(entry.packageName)
            }

            itemView.setOnClickListener { checkBox.isChecked = !checkBox.isChecked }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<AppEntry>() {
        override fun areItemsTheSame(oldItem: AppEntry, newItem: AppEntry): Boolean =
            oldItem.packageName == newItem.packageName

        override fun areContentsTheSame(oldItem: AppEntry, newItem: AppEntry): Boolean =
            oldItem.packageName == newItem.packageName && oldItem.label == newItem.label
    }
}
