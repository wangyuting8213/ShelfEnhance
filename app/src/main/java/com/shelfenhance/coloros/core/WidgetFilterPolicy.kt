package com.shelfenhance.coloros.core

import com.shelfenhance.coloros.config.ModuleConfig

/**
 * Pure Kotlin filtering policy shared by UMS injection, MainActivity counters,
 * and AppFilterActivity list presentation so all three surfaces stay consistent.
 */
object WidgetFilterPolicy {
    data class ProviderDescriptor(
        val packageName: String,
        val isSystem: Boolean,
        val isHidden: Boolean
    )

    data class Summary(
        val eligiblePackages: Set<String>,
        val enabledAppCount: Int,
        val totalAppCount: Int,
        val totalWidgetCount: Int
    )

    fun isInternalPackage(packageName: String): Boolean {
        return packageName == ModuleConfig.TARGET_ASSISTANT_PACKAGE ||
            packageName == ModuleConfig.TARGET_UMS_PACKAGE ||
            packageName == ModuleConfig.MODULE_PACKAGE
    }

    fun isEligible(
        packageName: String,
        isSystem: Boolean,
        isHidden: Boolean,
        includeSystem: Boolean,
        includeHidden: Boolean
    ): Boolean {
        if (packageName.isBlank()) return false
        if (isInternalPackage(packageName)) return false
        if (isHidden && !includeHidden) return false
        if (isSystem && !includeSystem) return false
        return true
    }

    fun shouldInject(
        packageName: String,
        isSystem: Boolean,
        isHidden: Boolean,
        includeSystem: Boolean,
        includeHidden: Boolean,
        excludedPackages: Set<String>
    ): Boolean {
        return isEligible(
            packageName = packageName,
            isSystem = isSystem,
            isHidden = isHidden,
            includeSystem = includeSystem,
            includeHidden = includeHidden
        ) && !excludedPackages.contains(packageName)
    }

    fun summarize(
        providers: Iterable<ProviderDescriptor>,
        includeSystem: Boolean,
        includeHidden: Boolean,
        excludedPackages: Set<String>
    ): Summary {
        val eligiblePackages = LinkedHashSet<String>()
        var totalWidgetCount = 0
        for (provider in providers) {
            if (!isEligible(
                    packageName = provider.packageName,
                    isSystem = provider.isSystem,
                    isHidden = provider.isHidden,
                    includeSystem = includeSystem,
                    includeHidden = includeHidden
                )
            ) {
                continue
            }
            eligiblePackages.add(provider.packageName)
            totalWidgetCount++
        }
        val enabledAppCount = eligiblePackages.count { !excludedPackages.contains(it) }
        return Summary(
            eligiblePackages = eligiblePackages,
            enabledAppCount = enabledAppCount,
            totalAppCount = eligiblePackages.size,
            totalWidgetCount = totalWidgetCount
        )
    }
}
