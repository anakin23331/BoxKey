package com.boxkey.vault.ui.lock

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boxkey.vault.R
import com.boxkey.vault.ui.components.BkGroupCard
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSwitch
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.DotMatrixDensity
import com.boxkey.vault.ui.theme.DotMatrixShape
import com.boxkey.vault.ui.theme.DotMatrixTone
import com.boxkey.vault.ui.theme.DotMatrixVariant
import com.boxkey.vault.ui.theme.MarathonCrtViewport
import com.boxkey.vault.ui.theme.MarathonDotMatrix
import com.boxkey.vault.ui.theme.MarathonScrambleText

/** 主密码最小长度，与 [LockViewModel] 的校验保持一致，仅用于界面提示文案。 */
private const val MIN_PASSWORD_LENGTH = 8

/** 首次启动：设置主密码（必设，≥8 位），可选启用生物识别。 */
@Composable
fun SetupScreen(vm: LockViewModel) {
    val c = BkTheme.colors
    val isMarathon = BkTheme.isMarathon
    val pw1 by vm.setupPw1.collectAsState()
    val pw2 by vm.setupPw2.collectAsState()
    val error by vm.setupError.collectAsState()
    val busy by vm.setupBusy.collectAsState()
    val useBio by vm.useBiometric.collectAsState()
    val capable by vm.biometricCapable.collectAsState()

    var show1 by remember { mutableStateOf(false) }
    var show2 by remember { mutableStateOf(false) }

    val lenOk = pw1.length >= MIN_PASSWORD_LENGTH
    val matchOk = pw2.isNotEmpty() && pw1 == pw2

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(44.dp))
        if (isMarathon) {
            // 建库完成度实时耦合 Boot-Mesh 点阵扫描进度（0% → 25% → 60% → 100% LOCK）
            val setupProgress = when {
                lenOk && matchOk -> 100f
                lenOk -> 62f
                pw1.isNotEmpty() -> 28f
                else -> null
            }
            MarathonCrtViewport(
                modifier = Modifier.size(width = 108.dp, height = 84.dp),
                borderColor = if (lenOk && matchOk) c.ok else c.borderStrong
            ) {
                MarathonDotMatrix(
                    variant = DotMatrixVariant.BOOT_MESH,
                    width = 96.dp,
                    height = 72.dp,
                    tone = if (lenOk && matchOk) DotMatrixTone.SUCCESS else DotMatrixTone.PRIMARY,
                    shape = DotMatrixShape.TRIANGLE,
                    density = DotMatrixDensity.LOW,
                    progress = setupProgress,
                    speed = 0.9f
                )
            }
        } else {
            Box(
                Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(c.accentSoft)
                    .border(0.75.dp, c.accent.copy(alpha = 0.22f), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = c.accent, modifier = Modifier.size(28.dp))
            }
        }

        Spacer(Modifier.height(18.dp))
        if (isMarathon) {
            MarathonScrambleText(
                text = stringResource(R.string.setup_welcome_title),
                fontSize = 23.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                color = c.textPrimary
            )
        } else {
            Text(
                stringResource(R.string.setup_welcome_title),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.setup_welcome_subtitle),
            fontSize = 14.sp,
            color = c.textSecondary,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(28.dp))

        BkGroupCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = pw1,
                    onValueChange = vm::setSetupPw1,
                    label = { Text(stringResource(R.string.setup_master_password)) },
                    placeholder = {
                        Text(
                            stringResource(R.string.setup_master_password_hint, MIN_PASSWORD_LENGTH),
                            color = c.textTertiary
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (show1) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { show1 = !show1 }) {
                            Icon(
                                painter = painterResource(if (show1) R.drawable.ic_eye_off else R.drawable.ic_eye),
                                contentDescription = stringResource(
                                    if (show1) R.string.common_hide_password else R.string.common_show_password
                                ),
                                tint = if (show1) c.accent else c.textTertiary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    },
                    shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.borderStrong
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = pw2,
                    onValueChange = vm::setSetupPw2,
                    label = { Text(stringResource(R.string.setup_confirm_password)) },
                    singleLine = true,
                    visualTransformation = if (show2) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { show2 = !show2 }) {
                            Icon(
                                painter = painterResource(if (show2) R.drawable.ic_eye_off else R.drawable.ic_eye),
                                contentDescription = stringResource(
                                    if (show2) R.string.common_hide_password else R.string.common_show_password
                                ),
                                tint = if (show2) c.accent else c.textTertiary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    },
                    shape = RoundedCornerShape(if (isMarathon) 0.dp else 12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.borderStrong
                    ),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { vm.submitSetup() }),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    RequirementHint(
                        stringResource(R.string.setup_requirement_length, MIN_PASSWORD_LENGTH),
                        lenOk
                    )
                    RequirementHint(stringResource(R.string.setup_requirement_match), matchOk)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        BkGroupCard {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.setup_biometric_title),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.textPrimary
                    )
                    Text(
                        stringResource(
                            if (capable) {
                                R.string.setup_biometric_desc
                            } else {
                                R.string.setup_biometric_unavailable
                            }
                        ),
                        fontSize = 12.sp,
                        color = c.textSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                BkSwitch(checked = useBio, onCheckedChange = vm::setUseBiometric, enabled = capable)
            }
        }

        AnimatedVisibility(
            visible = error != null,
            enter = expandVertically(BkMotion.snappy()) + fadeIn(tween(160)),
            exit = shrinkVertically(BkMotion.snappy()) + fadeOut(tween(120))
        ) {
            error?.let { msg ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.dangerSoft)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Text(msg, color = c.danger, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        BkPrimaryButton(
            text = stringResource(R.string.setup_create_vault),
            enabled = lenOk && matchOk,
            busy = busy,
            onClick = vm::submitSetup
        )

        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.setup_footer),
            fontSize = 12.sp,
            color = c.textTertiary,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun RequirementHint(label: String, satisfied: Boolean) {
    val c = BkTheme.colors
    val color by animateColorAsState(
        targetValue = if (satisfied) c.ok else c.textTertiary,
        animationSpec = tween(160),
        label = "reqHint"
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Filled.Check, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(label, fontSize = 12.sp, color = color, fontWeight = if (satisfied) FontWeight.SemiBold else FontWeight.Normal)
    }
}
