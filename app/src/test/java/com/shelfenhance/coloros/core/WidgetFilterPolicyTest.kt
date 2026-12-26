package com.shelfenhance.coloros.core

import com.shelfenhance.coloros.config.ModuleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetFilterPolicyTest {

    @Test
    fun `isInternalPackage and isEligible reject internal and blank packages`() {
        val internal = listOf(
            ModuleConfig.TARGET_ASSISTANT_PACKAGE,
            ModuleConfig.TARGET_UMS_PACKAGE,
            ModuleConfig.MODULE_PACKAGE
        )
        for (pkg in internal) {
            assertTrue(WidgetFilterPolicy.isInternalPackage(pkg))
            assertFalse(
                WidgetFilterPolicy.isEligible(
                    packageName = pkg,
                    isSystem = false,
                    isHidden = false,
                    includeSystem = true,
                    includeHidden = true
                )
            )
        }
        assertFalse(WidgetFilterPolicy.isInternalPackage("com.example.user"))
        assertFalse(
            WidgetFilterPolicy.isEligible(
                packageName = "   ",
                isSystem = false,
                isHidden = false,
                includeSystem = true,
                includeHidden = true
            )
        )
    }

    @Test
    fun `shouldInject respects includeSystem includeHidden and excludedPackages`() {
        assertTrue(
            WidgetFilterPolicy.shouldInject(
                packageName = "com.example.user",
                isSystem = false,
                isHidden = false,
                includeSystem = false,
                includeHidden = false,
                excludedPackages = emptySet()
            )
        )
        assertFalse(
            WidgetFilterPolicy.shouldInject(
                packageName = "com.example.user",
                isSystem = false,
                isHidden = false,
                includeSystem = true,
                includeHidden = true,
                excludedPackages = setOf("com.example.user")
            )
        )
        assertFalse(
            WidgetFilterPolicy.shouldInject(
                packageName = "com.example.sys",
                isSystem = true,
                isHidden = false,
                includeSystem = false,
                includeHidden = true,
                excludedPackages = emptySet()
            )
        )
        assertTrue(
            WidgetFilterPolicy.shouldInject(
                packageName = "com.example.sys",
                isSystem = true,
                isHidden = false,
                includeSystem = true,
                includeHidden = false,
                excludedPackages = emptySet()
            )
        )
        assertFalse(
            WidgetFilterPolicy.shouldInject(
                packageName = "com.example.hidden",
                isSystem = false,
                isHidden = true,
                includeSystem = true,
                includeHidden = false,
                excludedPackages = emptySet()
            )
        )
        assertTrue(
            WidgetFilterPolicy.shouldInject(
                packageName = "com.example.hidden",
                isSystem = false,
                isHidden = true,
                includeSystem = false,
                includeHidden = true,
                excludedPackages = emptySet()
            )
        )
    }

    @Test
    fun `summarize matches injection policy across all toggle combinations`() {
        val providers = listOf(
            WidgetFilterPolicy.ProviderDescriptor(ModuleConfig.TARGET_UMS_PACKAGE, isSystem = true, isHidden = false),
            WidgetFilterPolicy.ProviderDescriptor(ModuleConfig.TARGET_ASSISTANT_PACKAGE, isSystem = true, isHidden = false),
            WidgetFilterPolicy.ProviderDescriptor(ModuleConfig.MODULE_PACKAGE, isSystem = false, isHidden = false),
            WidgetFilterPolicy.ProviderDescriptor("com.user.a", isSystem = false, isHidden = false),
            WidgetFilterPolicy.ProviderDescriptor("com.user.a", isSystem = false, isHidden = true),
            WidgetFilterPolicy.ProviderDescriptor("com.user.hiddenonly", isSystem = false, isHidden = true),
            WidgetFilterPolicy.ProviderDescriptor("com.sys.b", isSystem = true, isHidden = false),
            WidgetFilterPolicy.ProviderDescriptor("com.sys.hidden", isSystem = true, isHidden = true)
        )
        // Exclude both a user app and a system app to verify ineligible exclusions do not skew counts.
        val excluded = setOf("com.sys.b", "com.user.a")

        val allOn = WidgetFilterPolicy.summarize(providers, includeSystem = true, includeHidden = true, excludedPackages = excluded)
        assertEquals(setOf("com.user.a", "com.user.hiddenonly", "com.sys.b", "com.sys.hidden"), allOn.eligiblePackages)
        assertEquals(4, allOn.totalAppCount)
        assertEquals(2, allOn.enabledAppCount)
        assertEquals(5, allOn.totalWidgetCount)

        val sysOnly = WidgetFilterPolicy.summarize(providers, includeSystem = true, includeHidden = false, excludedPackages = excluded)
        assertEquals(setOf("com.user.a", "com.sys.b"), sysOnly.eligiblePackages)
        assertEquals(2, sysOnly.totalAppCount)
        assertEquals(0, sysOnly.enabledAppCount)
        assertEquals(2, sysOnly.totalWidgetCount)

        val hiddenOnly = WidgetFilterPolicy.summarize(providers, includeSystem = false, includeHidden = true, excludedPackages = excluded)
        assertEquals(setOf("com.user.a", "com.user.hiddenonly"), hiddenOnly.eligiblePackages)
        assertEquals(2, hiddenOnly.totalAppCount)
        assertEquals(1, hiddenOnly.enabledAppCount)
        assertEquals(3, hiddenOnly.totalWidgetCount)

        val allOff = WidgetFilterPolicy.summarize(providers, includeSystem = false, includeHidden = false, excludedPackages = excluded)
        assertEquals(setOf("com.user.a"), allOff.eligiblePackages)
        assertEquals(1, allOff.totalAppCount)
        assertEquals(0, allOff.enabledAppCount)
        assertEquals(1, allOff.totalWidgetCount)
    }
}
