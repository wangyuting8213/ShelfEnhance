package com.shelfenhance.coloros.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shelfenhance.coloros.R
import com.shelfenhance.coloros.config.ModuleConfig
import com.shelfenhance.coloros.ui.components.AppIconTonalBadge
import com.shelfenhance.coloros.ui.components.BentoMetricCard
import com.shelfenhance.coloros.ui.components.CodeCopyChip
import com.shelfenhance.coloros.ui.components.ExpressiveRefreshButton
import com.shelfenhance.coloros.ui.components.GuideStepRow
import com.shelfenhance.coloros.ui.components.LeadingIconBadge
import com.shelfenhance.coloros.ui.components.SegmentedGroup
import com.shelfenhance.coloros.ui.components.SegmentedRowSurface
import com.shelfenhance.coloros.ui.components.SegmentedSwitchItem
import com.shelfenhance.coloros.ui.theme.LocalExtraColors
import com.shelfenhance.coloros.ui.theme.M3EMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ServiceStatusUiState(
    val active: Boolean = false,
    val frameworkLabel: String = "",
    val missingScopes: List<String> = emptyList(),
    val errorMessage: String? = null,
    val requestingScope: Boolean = false
)

data class ModuleSettingsUiState(
    val enabled: Boolean = ModuleConfig.DEFAULT_ENABLED,
    val multiSize: Boolean = ModuleConfig.DEFAULT_MULTI_SIZE,
    val includeSystem: Boolean = ModuleConfig.DEFAULT_INCLUDE_SYSTEM,
    val includeHidden: Boolean = ModuleConfig.DEFAULT_INCLUDE_HIDDEN,
    val showSizeSuffix: Boolean = ModuleConfig.DEFAULT_SHOW_SIZE_SUFFIX
)

data class MainUiState(
    val versionName: String = "",
    val serviceStatus: ServiceStatusUiState = ServiceStatusUiState(),
    val settings: ModuleSettingsUiState = ModuleSettingsUiState(),
    val dynamicColor: Boolean = true,
    val scanFinished: Boolean = false,
    val enabledApps: Int = 0,
    val totalApps: Int = 0,
    val totalWidgets: Int = 0
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(
    state: MainUiState,
    onDynamicColorChange: (Boolean) -> Unit,
    onSettingChange: (String, Boolean) -> Unit,
    onOpenAppFilter: () -> Unit,
    onRefreshWidgets: () -> Unit,
    onRequestMissingScopes: (List<String>) -> Unit,
    snackbarHostState: SnackbarHostState
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var guideExpanded by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    val displayVersion = state.versionName.ifBlank { "1.2.0" }

    val copyPackage: (String) -> Unit = { pkg ->
        clipboard.setText(AnnotatedString(pkg))
        scope.launch {
            snackbarHostState.showSnackbar(context.getString(R.string.snackbar_copied_package, pkg))
        }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppIconTonalBadge(size = 38.dp)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = stringResource(R.string.version_api_badge, displayVersion),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                },
                actions = {
                    Surface(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable { showAboutSheet = true },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_info),
                                contentDescription = stringResource(R.string.cd_about),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = navBottom + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Hero Status Card
            item {
                HeroStatusCard(
                    status = state.serviceStatus,
                    onRequestMissingScopes = onRequestMissingScopes
                )
            }

            // 2. Bento 2-column stats + integrated expressive refresh button
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoMetricCard(
                            valueText = if (state.scanFinished) state.enabledApps.toString() else "—",
                            totalSuffix = if (state.scanFinished) "/ ${state.totalApps}" else null,
                            label = stringResource(R.string.metric_enabled_apps_label),
                            iconRes = R.drawable.ic_apps,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            showArrow = true,
                            onClick = onOpenAppFilter,
                            modifier = Modifier.weight(1f)
                        )
                        BentoMetricCard(
                            valueText = if (state.scanFinished) state.totalWidgets.toString() else "—",
                            totalSuffix = null,
                            label = stringResource(R.string.metric_total_widgets_label),
                            iconRes = R.drawable.ic_widgets,
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            showArrow = false,
                            onClick = onOpenAppFilter,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    ExpressiveRefreshButton(
                        isRefreshing = isRefreshing,
                        onClick = {
                            if (isRefreshing) return@ExpressiveRefreshButton
                            isRefreshing = true
                            onRefreshWidgets()
                            scope.launch {
                                delay(650)
                                isRefreshing = false
                                snackbarHostState.showSnackbar(context.getString(R.string.snackbar_refresh_sent))
                            }
                        }
                    )
                }
            }

            // 3. Appearance & Theme (Segmented Group, aligned left axis)
            item {
                SegmentedGroup(title = stringResource(R.string.section_appearance)) {
                    SegmentedSwitchItem(
                        index = 0,
                        count = 2,
                        iconRes = R.drawable.ic_palette,
                        title = stringResource(R.string.setting_dynamic_color_title),
                        subtitle = stringResource(R.string.setting_dynamic_color_subtitle),
                        checked = state.dynamicColor,
                        onCheckedChange = onDynamicColorChange,
                        iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        iconTint = MaterialTheme.colorScheme.onTertiaryContainer
                    )

                    val swatches = listOf(
                        stringResource(R.string.swatch_primary) to MaterialTheme.colorScheme.primary,
                        stringResource(R.string.swatch_secondary) to MaterialTheme.colorScheme.secondary,
                        stringResource(R.string.swatch_tertiary) to MaterialTheme.colorScheme.tertiary,
                        stringResource(R.string.swatch_primary_container) to MaterialTheme.colorScheme.primaryContainer
                    )
                    SegmentedRowSurface(index = 1, count = 2) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 60.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LeadingIconBadge(
                                iconRes = R.drawable.ic_swatch,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(
                                text = stringResource(R.string.setting_theme_palette_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                swatches.forEach { (name, swatchColor) ->
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                            .padding(1.5.dp)
                                            .clip(CircleShape)
                                            .background(swatchColor)
                                            .clickable {
                                                val hex = String.format("#%06X", 0xFFFFFF and swatchColor.toArgb())
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("$name：$hex")
                                                }
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Feature Settings (Segmented Group, 5 items, unified left icon axis)
            item {
                val s = state.settings
                SegmentedGroup(title = stringResource(R.string.section_features)) {
                    SegmentedSwitchItem(
                        index = 0,
                        count = 5,
                        iconRes = R.drawable.ic_widgets,
                        title = stringResource(R.string.setting_enable_title),
                        subtitle = stringResource(R.string.setting_enable_subtitle),
                        checked = s.enabled,
                        onCheckedChange = { onSettingChange(ModuleConfig.KEY_ENABLED, it) },
                        emphasized = true
                    )
                    SegmentedSwitchItem(
                        index = 1,
                        count = 5,
                        iconRes = R.drawable.ic_grid_view,
                        title = stringResource(R.string.setting_multi_size_title),
                        subtitle = stringResource(R.string.setting_multi_size_subtitle),
                        checked = s.multiSize,
                        onCheckedChange = { onSettingChange(ModuleConfig.KEY_MULTI_SIZE, it) },
                        enabled = s.enabled,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    SegmentedSwitchItem(
                        index = 2,
                        count = 5,
                        iconRes = R.drawable.ic_android,
                        title = stringResource(R.string.setting_include_system_title),
                        subtitle = stringResource(R.string.setting_include_system_subtitle),
                        checked = s.includeSystem,
                        onCheckedChange = { onSettingChange(ModuleConfig.KEY_INCLUDE_SYSTEM, it) },
                        enabled = s.enabled,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    SegmentedSwitchItem(
                        index = 3,
                        count = 5,
                        iconRes = R.drawable.ic_visibility,
                        title = stringResource(R.string.setting_include_hidden_title),
                        subtitle = stringResource(R.string.setting_include_hidden_subtitle),
                        checked = s.includeHidden,
                        onCheckedChange = { onSettingChange(ModuleConfig.KEY_INCLUDE_HIDDEN, it) },
                        enabled = s.enabled,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    SegmentedSwitchItem(
                        index = 4,
                        count = 5,
                        iconRes = R.drawable.ic_label,
                        title = stringResource(R.string.setting_show_size_suffix_title),
                        subtitle = stringResource(R.string.setting_show_size_suffix_subtitle),
                        checked = s.showSizeSuffix,
                        onCheckedChange = { onSettingChange(ModuleConfig.KEY_SHOW_SIZE_SUFFIX, it) },
                        enabled = s.enabled,
                        iconContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        iconTint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            // 5. Collapsible Usage Guide & Scopes Card (default collapsed)
            item {
                val chevronAngle by animateFloatAsState(
                    targetValue = if (guideExpanded) 180f else 0f,
                    animationSpec = M3EMotion.spatialFast(),
                    label = "guideChevron"
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { guideExpanded = !guideExpanded }
                                .defaultMinSize(minHeight = 64.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LeadingIconBadge(
                                iconRes = R.drawable.ic_info,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.guide_card_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(
                                        if (guideExpanded) R.string.guide_card_collapse_hint else R.string.guide_card_expand_hint
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                painter = painterResource(id = R.drawable.ic_expand_more),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer { rotationZ = chevronAngle }
                            )
                        }

                        AnimatedVisibility(
                            visible = guideExpanded,
                            enter = expandVertically(M3EMotion.spatialDefault()) + fadeIn(M3EMotion.effectsDefault()),
                            exit = shrinkVertically(M3EMotion.spatialDefault()) + fadeOut(M3EMotion.effectsFast())
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 18.dp, top = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                GuideStepsContent(onCopyPackage = copyPackage)
                            }
                        }
                    }
                }
            }

            // 6. Single Minimal Author Attribution Footer
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { showAboutSheet = true },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Text(
                            text = stringResource(R.string.author_attribution),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }
        }
    }

    if (showAboutSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AppIconTonalBadge(size = 44.dp)
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.about_subtitle, displayVersion, ModuleConfig.MODULE_PACKAGE),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.xposed_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                GuideStepsContent(onCopyPackage = copyPackage)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuideStepsContent(
    onCopyPackage: (String) -> Unit
) {
    val step3Bold = stringResource(R.string.guide_step_3_bold)
    val step3Rest = stringResource(R.string.guide_step_3_rest)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GuideStepRow(stepNumber = 1) {
            Text(
                text = stringResource(R.string.guide_step_1),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        GuideStepRow(stepNumber = 2) {
            Text(
                text = stringResource(R.string.guide_step_2),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CodeCopyChip(
                    text = ModuleConfig.TARGET_UMS_PACKAGE,
                    onClick = { onCopyPackage(ModuleConfig.TARGET_UMS_PACKAGE) }
                )
                CodeCopyChip(
                    text = ModuleConfig.TARGET_ASSISTANT_PACKAGE,
                    onClick = { onCopyPackage(ModuleConfig.TARGET_ASSISTANT_PACKAGE) }
                )
            }
        }
        GuideStepRow(stepNumber = 3) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)) {
                        append(step3Bold)
                    }
                    append(step3Rest)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        GuideStepRow(stepNumber = 4) {
            Text(
                text = stringResource(R.string.guide_step_4),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        GuideStepRow(stepNumber = 5) {
            Text(
                text = stringResource(R.string.guide_step_5),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        GuideStepRow(stepNumber = 6) {
            Text(
                text = stringResource(R.string.guide_step_6),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HeroStatusCard(
    status: ServiceStatusUiState,
    onRequestMissingScopes: (List<String>) -> Unit
) {
    val extra = LocalExtraColors.current
    val hasError = status.errorMessage != null
    val missing = status.missingScopes.isNotEmpty()
    val separator = stringResource(R.string.list_separator)

    val (containerColor, contentColor, iconRes, titleText, detailText) = when {
        !status.active -> StatusTuple(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            iconRes = R.drawable.ic_warning,
            title = stringResource(R.string.status_inactive_title),
            detail = stringResource(R.string.status_inactive_detail)
        )
        hasError -> StatusTuple(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            iconRes = R.drawable.ic_warning,
            title = stringResource(R.string.status_error_title),
            detail = status.errorMessage.orEmpty()
        )
        missing -> StatusTuple(
            containerColor = extra.warningContainer,
            contentColor = extra.onWarningContainer,
            iconRes = R.drawable.ic_warning,
            title = stringResource(R.string.status_missing_scope_title),
            detail = stringResource(R.string.status_missing_scope_detail, status.missingScopes.joinToString(separator))
        )
        else -> StatusTuple(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            iconRes = R.drawable.ic_check_circle,
            title = stringResource(R.string.status_active_title),
            detail = stringResource(R.string.status_active_detail)
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = containerColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(contentColor.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(25.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = contentColor
                    )
                    if (status.active && status.frameworkLabel.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = contentColor.copy(alpha = 0.11f)
                        ) {
                            Text(
                                text = status.frameworkLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = contentColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = detailText,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.84f)
                    )
                }
            }

            if (status.active && !hasError && missing) {
                Button(
                    onClick = { onRequestMissingScopes(status.missingScopes) },
                    enabled = !status.requestingScope,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp),
                    shape = RoundedCornerShape(23.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = contentColor,
                        contentColor = containerColor
                    )
                ) {
                    Text(
                        text = stringResource(
                            if (status.requestingScope) R.string.action_requesting_scope else R.string.action_request_scope
                        ),
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

private data class StatusTuple(
    val containerColor: Color,
    val contentColor: Color,
    val iconRes: Int,
    val title: String,
    val detail: String
)
