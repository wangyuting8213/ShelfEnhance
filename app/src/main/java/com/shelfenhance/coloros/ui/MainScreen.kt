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
    val clipboard = LocalClipboardManager.current
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var guideExpanded by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }

    val copyPackage: (String) -> Unit = { pkg ->
        clipboard.setText(AnnotatedString(pkg))
        scope.launch {
            snackbarHostState.showSnackbar("已复制包名：$pkg")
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
                                    text = "v1.1.0 · API 102",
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
                                contentDescription = "使用说明与关于",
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
                            label = "已启用应用 · 点击过滤",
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
                            label = "已检测小组件总数",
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
                                snackbarHostState.showSnackbar("已发送刷新广播，请重新打开负一屏卡片商店查看")
                            }
                        }
                    )
                }
            }

            // 3. Appearance & Theme (Segmented Group, aligned left axis)
            item {
                SegmentedGroup(title = "外观与主题") {
                    SegmentedSwitchItem(
                        index = 0,
                        count = 2,
                        iconRes = R.drawable.ic_palette,
                        title = "Material You 动态取色",
                        subtitle = "跟随系统壁纸自动取色 (Android 12+)",
                        checked = state.dynamicColor,
                        onCheckedChange = onDynamicColorChange,
                        iconContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        iconTint = MaterialTheme.colorScheme.onTertiaryContainer
                    )

                    val swatches = listOf(
                        "主色 Primary" to MaterialTheme.colorScheme.primary,
                        "辅色 Secondary" to MaterialTheme.colorScheme.secondary,
                        "点缀色 Tertiary" to MaterialTheme.colorScheme.tertiary,
                        "主容器 PrimaryContainer" to MaterialTheme.colorScheme.primaryContainer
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
                                text = "当前主题色板",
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
                SegmentedGroup(title = "功能设置") {
                    SegmentedSwitchItem(
                        index = 0,
                        count = 5,
                        iconRes = R.drawable.ic_widgets,
                        title = "启用原生小组件解锁",
                        subtitle = "向负一屏注入已安装的原生 AppWidget",
                        checked = s.enabled,
                        onCheckedChange = { onSettingChange(ModuleConfig.KEY_ENABLED, it) },
                        emphasized = true
                    )
                    SegmentedSwitchItem(
                        index = 1,
                        count = 5,
                        iconRes = R.drawable.ic_grid_view,
                        title = "生成多尺寸变体",
                        subtitle = "为可缩放组件提供 2×2 / 4×2 / 4×4 尺寸",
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
                        title = "包含系统应用小组件",
                        subtitle = "显示系统自带及预装应用的原生组件",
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
                        title = "包含隐藏小组件",
                        subtitle = "显示带 HIDE_FROM_PICKER 标记的组件（含调试项）",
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
                        title = "名称显示尺寸后缀",
                        subtitle = "在卡片名称后附加 (2×2) / (4×2) / (4×4)",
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
                                    text = "使用说明与作用域",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (guideExpanded) "点击收起说明" else "点击展开配置步骤与一键复制包名",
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
                            text = "v1.1.0 · libxposed API 102 · com.shelfenhance.coloros",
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GuideStepRow(stepNumber = 1) {
            Text(
                text = "本版本基于现代 libxposed API 102，完整兼容 LSPosed API 调用保护。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        GuideStepRow(stepNumber = 2) {
            Text(
                text = "在 LSPosed 中启用「负一屏增强」，并勾选以下作用域（点击可复制）：",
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
                        append("强制停止两个作用域并重启")
                    }
                    append("（或直接重启手机）以加载模块。")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        GuideStepRow(stepNumber = 4) {
            Text(
                text = "打开负一屏 → 右上角「+」→「全部卡片」，按应用分组添加原生安卓小部件。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        GuideStepRow(stepNumber = 5) {
            Text(
                text = "已添加的小部件长按菜单支持「调整高度」（80–640 dp）与「重新配置」。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        GuideStepRow(stepNumber = 6) {
            Text(
                text = "修改设置或应用过滤后通过 RemotePreferences 实时同步；必要时可点击上方刷新按钮。",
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

    val (containerColor, contentColor, iconRes, titleText, detailText) = when {
        !status.active -> StatusTuple(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            iconRes = R.drawable.ic_warning,
            title = "模块尚未在 LSPosed 中激活",
            detail = "请在 LSPosed 中启用「负一屏增强」，勾选作用域后重启目标应用。"
        )
        hasError -> StatusTuple(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            iconRes = R.drawable.ic_warning,
            title = "服务状态读取异常",
            detail = status.errorMessage.orEmpty()
        )
        missing -> StatusTuple(
            containerColor = extra.warningContainer,
            contentColor = extra.onWarningContainer,
            iconRes = R.drawable.ic_warning,
            title = "已激活 · 缺少作用域",
            detail = "缺少：${status.missingScopes.joinToString("、")}"
        )
        else -> StatusTuple(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            iconRes = R.drawable.ic_check_circle,
            title = "模块已激活",
            detail = "作用域已就绪，设置实时同步"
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
                        text = if (status.requestingScope) "正在申请…" else "一键申请缺少的作用域",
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
