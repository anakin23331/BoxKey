package com.boxkey.vault.ui.settings

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.boxkey.vault.R
import com.boxkey.vault.crypto.PasswordAudit
import com.boxkey.vault.crypto.PasswordAuditReport
import com.boxkey.vault.crypto.ReusedPasswordGroup
import com.boxkey.vault.crypto.WeakAccountFinding
import com.boxkey.vault.crypto.WeakReason
import com.boxkey.vault.data.GroupFilter
import com.boxkey.vault.data.db.AccountEntry
import com.boxkey.vault.ui.components.BkAvatar
import com.boxkey.vault.ui.components.BkEmpty
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkGroupDivider
import com.boxkey.vault.ui.components.BkPill
import com.boxkey.vault.ui.components.BkSectionLabel
import com.boxkey.vault.ui.components.PillStyle
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.DotMatrixDensity
import com.boxkey.vault.ui.theme.DotMatrixTone
import com.boxkey.vault.ui.theme.DotMatrixVariant
import com.boxkey.vault.ui.theme.MarathonCardStrip
import com.boxkey.vault.ui.theme.MarathonCheckerAnchor
import com.boxkey.vault.ui.theme.MarathonCrtViewport
import com.boxkey.vault.ui.theme.MarathonDotMatrix
import com.boxkey.vault.ui.theme.MarathonNumberTicker
import com.boxkey.vault.ui.theme.MarathonScrambleText
import com.boxkey.vault.ui.theme.MarathonSplitBadge
import com.boxkey.vault.ui.theme.MarathonVaultCard
import com.boxkey.vault.ui.theme.tactileClickable
import com.boxkey.vault.vault.VaultSession
import kotlin.math.roundToInt

/**
 * 密码安全体检：全离线、纯端侧统计空密码 / 弱密码 / 跨站点复用，
 * 只展示账号与风险类型，绝不在界面上渲染任何明文密码。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasswordAuditScreen(vault: VaultSession, nav: NavController) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon

    val accountsFlow = remember(vault) { vault.accounts.observeAll("", null, GroupFilter.ALL) }
    val accounts by accountsFlow.collectAsState(initial = null)
    val report = remember(accounts) { accounts?.let { list -> PasswordAudit.analyze(list.map { it.entry }) } }

    Scaffold(
        containerColor = if (isMarathon) Color.Transparent else c.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isMarathon) Color.Transparent else c.background
                ),
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back),
                            tint = c.textPrimary
                        )
                    }
                },
                title = {
                    if (isMarathon) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MarathonCheckerAnchor(size = 18.dp, tint = c.accent, borderColor = c.borderStrong)
                            MarathonScrambleText(
                                text = stringResource(R.string.audit_title),
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = c.textPrimary
                            )
                        }
                    } else {
                        Text(
                            stringResource(R.string.audit_title),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                            color = c.textPrimary
                        )
                    }
                }
            )
        }
    ) { inner ->
        Box(
            Modifier
                .padding(inner)
                .fillMaxSize()
        ) {
            // accounts == null 才是真正的首帧加载；空库由 totalActive == 0 区分。
            if (accounts == null || report == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (isMarathon) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MarathonCrtViewport(Modifier.size(96.dp)) {
                                MarathonDotMatrix(
                                    variant = DotMatrixVariant.MEMORY,
                                    size = 78.dp,
                                    tone = DotMatrixTone.PRIMARY
                                )
                            }
                            Text(
                                text = "AUDITING VAULT // LOCAL",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = c.monoFamily,
                                color = c.accent
                            )
                        }
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = c.accent,
                            strokeWidth = 2.5.dp
                        )
                    }
                }
            } else {
                AuditContent(report = report, nav = nav)
            }
        }
    }
}

@Composable
private fun AuditContent(report: PasswordAuditReport, nav: NavController) {
    val c = BkTheme.colors
    val openAccount: (AccountEntry) -> Unit = { entry ->
        nav.navigate("account/detail/${entry.id}")
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "overview") {
            AuditOverviewCard(report)
        }

        if (report.totalActive == 0) {
            item(key = "empty-vault") {
                BkEmpty(
                    icon = Icons.Filled.Lock,
                    title = stringResource(R.string.audit_empty_title),
                    desc = stringResource(R.string.audit_empty_desc)
                )
            }
        } else if (report.isHealthy) {
            item(key = "healthy") {
                BkGroupCard(contentPadding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(c.okSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = c.ok,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                stringResource(R.string.audit_healthy_title),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary
                            )
                            Text(
                                stringResource(R.string.audit_healthy_desc),
                                fontSize = 12.sp,
                                color = c.textSecondary,
                                lineHeight = 17.sp
                            )
                        }
                    }
                }
            }
        }

        if (report.emptyAccounts.isNotEmpty()) {
            item(key = "label-empty") {
                BkSectionLabel(
                    stringResource(R.string.audit_section_empty, report.emptyAccounts.size),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            item(key = "list-empty") {
                BkGroupCard {
                    report.emptyAccounts.forEachIndexed { index, entry ->
                        if (index > 0) BkGroupDivider(startIndent = 64.dp)
                        AccountRiskRow(
                            entry = entry,
                            avatarSize = 38.dp,
                            subtitle = contactLine(entry),
                            onClick = { openAccount(entry) }
                        ) {
                            BkPill(
                                stringResource(R.string.audit_pill_no_password),
                                style = PillStyle.ERR,
                                withDot = false
                            )
                        }
                    }
                }
            }
        }

        if (report.weakAccounts.isNotEmpty()) {
            item(key = "label-weak") {
                BkSectionLabel(
                    stringResource(R.string.audit_section_weak, report.weakAccounts.size),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            item(key = "list-weak") {
                BkGroupCard {
                    report.weakAccounts.forEachIndexed { index, finding ->
                        if (index > 0) BkGroupDivider(startIndent = 64.dp)
                        WeakAccountRow(finding = finding, onClick = { openAccount(finding.entry) })
                    }
                }
            }
        }

        if (report.reusedGroups.isNotEmpty()) {
            item(key = "label-reused") {
                BkSectionLabel(
                    stringResource(
                        R.string.audit_section_reused,
                        report.reusedGroups.size,
                        report.reusedAccountCount
                    ),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(report.reusedGroups, key = { "reuse-${it.fingerprint}" }) { group ->
                ReusedGroupCard(group = group, onClick = openAccount)
            }
        }

        item(key = "footer") {
            Spacer(Modifier.height(6.dp))
        }
    }
}

/* ============ 首屏健康度总览 ============ */

@Composable
private fun AuditOverviewCard(report: PasswordAuditReport) {
    val c = BkTheme.colors
    val score = report.healthScore

    val tint = when {
        score >= 80 -> c.ok
        score >= 50 -> c.warn
        else -> c.danger
    }

    val headline = when {
        report.totalActive == 0 -> stringResource(R.string.audit_headline_empty)
        report.isHealthy -> stringResource(R.string.audit_headline_excellent)
        score >= 80 -> stringResource(R.string.audit_headline_good)
        score >= 50 -> stringResource(R.string.audit_headline_warning)
        else -> stringResource(R.string.audit_headline_danger)
    }

    val statusText: String
    val statusStyle: PillStyle
    when {
        report.totalActive == 0 -> {
            statusText = stringResource(R.string.audit_status_no_data)
            statusStyle = PillStyle.MUT
        }
        report.isHealthy -> {
            statusText = stringResource(R.string.audit_status_excellent)
            statusStyle = PillStyle.OK
        }
        score >= 80 -> {
            statusText = stringResource(R.string.audit_status_harden)
            statusStyle = PillStyle.WARN
        }
        score >= 50 -> {
            statusText = stringResource(R.string.audit_status_attention)
            statusStyle = PillStyle.WARN
        }
        else -> {
            statusText = stringResource(R.string.audit_status_high_risk)
            statusStyle = PillStyle.ERR
        }
    }

    if (BkTheme.isMarathon) {
        val strip = when {
            score >= 80 -> MarathonCardStrip.MINT
            score >= 50 -> MarathonCardStrip.VOLT
            else -> MarathonCardStrip.DANGER
        }
        MarathonVaultCard(
            strip = strip,
            code = "162S // SECURITY_AUDIT",
            title = headline,
            badge = { MarathonSplitBadge(label = statusText, pixelGlyphSeed = 1) },
            footerCaption = "LOCAL_CRYPTO // ZERO_NETWORK",
            reticleSymbol = "+",
            bodyPadding = 14.dp
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HealthGauge(
                    score = score,
                    tint = tint,
                    modifier = Modifier.size(96.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "INTEGRITY // ${score}%",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = c.monoFamily,
                        letterSpacing = 0.8.sp,
                        color = tint
                    )
                    Text(
                        text = stringResource(R.string.audit_summary, report.totalActive),
                        fontSize = 12.sp,
                        fontFamily = c.monoFamily,
                        color = c.textSecondary,
                        lineHeight = 17.sp
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val hasEmpty = report.emptyAccounts.isNotEmpty()
                RiskStatTile(
                    label = stringResource(R.string.audit_stat_empty),
                    value = "${report.emptyAccounts.size}",
                    valueColor = if (hasEmpty) c.danger else c.textTertiary,
                    containerColor = if (hasEmpty) c.dangerSoft else c.background,
                    modifier = Modifier.weight(1f)
                )
                val hasWeak = report.weakAccounts.isNotEmpty()
                RiskStatTile(
                    label = stringResource(R.string.audit_stat_weak),
                    value = "${report.weakAccounts.size}",
                    valueColor = if (hasWeak) c.warn else c.textTertiary,
                    containerColor = if (hasWeak) c.warnSoft else c.background,
                    modifier = Modifier.weight(1f)
                )
                val hasReused = report.reusedAccountCount > 0
                RiskStatTile(
                    label = stringResource(R.string.audit_stat_reused),
                    value = "${report.reusedAccountCount}",
                    valueColor = if (hasReused) c.warn else c.textTertiary,
                    containerColor = if (hasReused) c.warnSoft else c.background,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        return
    }

    BkGroupCard(contentPadding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HealthGauge(
                score = score,
                tint = tint,
                modifier = Modifier.size(86.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    headline,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp,
                    color = c.textPrimary,
                    lineHeight = 21.sp
                )
                BkPill(statusText, style = statusStyle)
                Text(
                    stringResource(R.string.audit_summary, report.totalActive),
                    fontSize = 11.5.sp,
                    color = c.textTertiary,
                    lineHeight = 16.sp
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val hasEmpty = report.emptyAccounts.isNotEmpty()
            RiskStatTile(
                label = stringResource(R.string.audit_stat_empty),
                value = "${report.emptyAccounts.size}",
                valueColor = if (hasEmpty) c.danger else c.textTertiary,
                containerColor = if (hasEmpty) c.dangerSoft else c.surfaceMuted,
                modifier = Modifier.weight(1f)
            )

            val hasWeak = report.weakAccounts.isNotEmpty()
            RiskStatTile(
                label = stringResource(R.string.audit_stat_weak),
                value = "${report.weakAccounts.size}",
                valueColor = if (hasWeak) c.warn else c.textTertiary,
                containerColor = if (hasWeak) c.warnSoft else c.surfaceMuted,
                modifier = Modifier.weight(1f)
            )

            val hasReused = report.reusedAccountCount > 0
            RiskStatTile(
                label = stringResource(R.string.audit_stat_reused),
                value = "${report.reusedAccountCount}",
                valueColor = if (hasReused) c.warn else c.textTertiary,
                containerColor = if (hasReused) c.warnSoft else c.surfaceMuted,
                caption = stringResource(R.string.audit_stat_groups, report.reusedGroups.size),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** 86dp 健康度仪表盘：经典为顺时针进度弧；Marathon 1:1 复刻 `dither-ring` 径向 CRT 点阵仪表盘 + NumberTicker。 */
@Composable
private fun HealthGauge(score: Int, tint: Color, modifier: Modifier = Modifier) {
    val c = BkTheme.colors
    val clamped = score.coerceIn(0, 100)

    if (BkTheme.isMarathon) {
        val tone = when {
            clamped >= 80 -> DotMatrixTone.SUCCESS
            clamped >= 50 -> DotMatrixTone.WARNING
            else -> DotMatrixTone.DANGER
        }
        MarathonCrtViewport(
            modifier = modifier.size(96.dp),
            borderColor = tint.copy(alpha = 0.7f),
            showCornerPlus = false
        ) {
            MarathonDotMatrix(
                variant = DotMatrixVariant.DITHER_RING,
                size = 88.dp,
                tone = tone,
                density = DotMatrixDensity.MEDIUM,
                progress = clamped.toFloat(),
                crt = false
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MarathonNumberTicker(
                    targetValue = clamped,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFF4F6F0),
                    flashColor = tint
                )
                Text(
                    text = if (clamped >= 80) "OK" else "AUDIT",
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = c.monoFamily,
                    letterSpacing = 0.9.sp,
                    color = Color.White.copy(alpha = 0.65f)
                )
            }
        }
        return
    }

    val progress by animateFloatAsState(
        targetValue = clamped / 100f,
        animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing),
        label = "auditGauge"
    )

    val trackColor = c.surfaceMuted
    val mono = c.monoFamily
    val ringWidth = 7.5.dp
    val sweep = 360f * progress

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val strokeWidth = ringWidth.toPx()
            val diameter = size.minDimension - strokeWidth
            val topLeft = Offset(
                x = (size.width - diameter) / 2f,
                y = (size.height - diameter) / 2f
            )
            val arcSize = Size(diameter, diameter)
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)

            // 底环：始终完整一圈，保证 0 分时也有克制的承托轮廓。
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
            if (sweep > 0.5f) {
                drawArc(
                    color = tint,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "$clamped",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = mono,
                color = tint,
                lineHeight = 28.sp,
                maxLines = 1
            )
            Text(
                text = stringResource(R.string.audit_score_unit),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = c.textTertiary
            )
        }
    }
}

@Composable
private fun RiskStatTile(
    label: String,
    value: String,
    valueColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
    caption: String? = null
) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    Column(
        modifier
            .then(
                if (isMarathon) {
                    Modifier
                        .background(c.surfaceElevated)
                        .border(1.dp, valueColor.copy(alpha = 0.45f))
                } else {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(containerColor)
                }
            )
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Text(
            text = value,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = c.monoFamily,
            color = valueColor,
            lineHeight = 23.sp,
            maxLines = 1
        )
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = c.textSecondary,
                maxLines = 1
            )
            if (caption != null) {
                Spacer(Modifier.width(3.dp))
                Text(
                    text = caption,
                    fontSize = 10.sp,
                    color = c.textTertiary,
                    maxLines = 1
                )
            }
        }
    }
}

/* ============ 风险清单行 ============ */

@Composable
private fun AccountRiskRow(
    entry: AccountEntry,
    avatarSize: Dp,
    subtitle: String,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit
) {
    val c = BkTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .tactileClickable(pressedScale = 0.99f, onClick = onClick)
            .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BkAvatar(name = entry.title, size = avatarSize)
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = entry.title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        trailing()
        Spacer(Modifier.width(2.dp))
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = stringResource(R.string.audit_view_detail),
            tint = c.textTertiary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun WeakAccountRow(finding: WeakAccountFinding, onClick: () -> Unit) {
    val fallbackName = stringResource(R.string.audit_no_username)
    val username = finding.entry.username.trim()
    AccountRiskRow(
        entry = finding.entry,
        avatarSize = 38.dp,
        subtitle = stringResource(
            R.string.audit_weak_subtitle,
            username.ifBlank { fallbackName },
            finding.entropyBits.roundToInt()
        ),
        onClick = onClick
    ) {
        BkPill(
            text = stringResource(finding.reason.labelRes()),
            style = if (finding.reason == WeakReason.REPETITIVE_OR_SIMPLE) PillStyle.ERR else PillStyle.WARN,
            withDot = false
        )
    }
}

/** 弱密码原因文案的资源映射：文案归 UI 层所有，[WeakReason] 本身保持纯 JVM 可测。 */
private fun WeakReason.labelRes(): Int = when (this) {
    WeakReason.TOO_SHORT -> R.string.audit_reason_too_short
    WeakReason.REPETITIVE_OR_SIMPLE -> R.string.audit_reason_repetitive
    WeakReason.LOW_ENTROPY -> R.string.audit_reason_low_entropy
}

/** 复用组：顶部柔和警示条 + 该组全部账号，点击直达详情页改密。 */
@Composable
private fun ReusedGroupCard(group: ReusedPasswordGroup, onClick: (AccountEntry) -> Unit) {
    val c = BkTheme.colors
    BkGroupCard {
        Row(
            Modifier
                .fillMaxWidth()
                .background(c.warnSoft)
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                tint = c.warn,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.audit_reuse_warning, group.entries.size),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = c.warn,
                lineHeight = 16.sp
            )
        }
        group.entries.forEachIndexed { index, entry ->
            if (index > 0) BkGroupDivider(startIndent = 62.dp)
            AccountRiskRow(
                entry = entry,
                avatarSize = 36.dp,
                subtitle = siteLine(entry),
                onClick = { onClick(entry) }
            ) {
                // 明文密码绝不外露；复用状态本身已由顶部警示条说明，行尾只保留进入详情的箭头。
            }
        }
    }
}

/* ============ 文案助手 ============ */

/** 用户名优先、其次邮箱；两者都为空时给出克制的占位文案。 */
@Composable
private fun contactLine(entry: AccountEntry): String {
    val user = entry.username.trim()
    if (user.isNotEmpty()) return user
    val email = entry.email?.trim().orEmpty()
    if (email.isNotEmpty()) return email
    return stringResource(R.string.audit_no_username)
}

/** 用户名优先、其次网址。 */
@Composable
private fun siteLine(entry: AccountEntry): String {
    val user = entry.username.trim()
    if (user.isNotEmpty()) return user
    val site = entry.websiteUrl?.trim().orEmpty()
    if (site.isNotEmpty()) return site
    return stringResource(R.string.audit_no_username)
}
