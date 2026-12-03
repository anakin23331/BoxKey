package com.boxkey.vault.ui.lock

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.fragment.app.FragmentActivity
import com.boxkey.vault.R
import com.boxkey.vault.ui.components.BkPrimaryButton
import com.boxkey.vault.ui.components.BkSecondaryButton
import com.boxkey.vault.ui.theme.BkMotion
import com.boxkey.vault.ui.theme.BkTheme
import com.boxkey.vault.ui.theme.shakeOnTrigger
import com.boxkey.vault.vault.VaultState

/** 锁屏：克制沉稳的金库入口，错误时阻尼抖动，生物识别与主密码平滑切换。 */
@Composable
fun LockScreen(vm: LockViewModel, locked: VaultState.Locked, activity: FragmentActivity) {
    val c = BkTheme.colors
    val passwordMode by vm.passwordMode.collectAsState()
    val password by vm.password.collectAsState()
    val error by vm.error.collectAsState()
    val busy by vm.busy.collectAsState()
    val throttle by vm.throttleLeft.collectAsState()

    var showPw by remember { mutableStateOf(false) }
    var shakeCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(error) {
        if (error != null) shakeCount++
    }

    // key 必须含 passwordMode：从「主密码模式」切回时重新触发生物识别
    LaunchedEffect(locked.biometricUsable, passwordMode) {
        if (locked.biometricUsable && !passwordMode) {
            vm.startBiometricUnlock(activity)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(1f))

        // 品牌标识：克制的柔和图标盒，零花哨渐变与霓虹
        Box(
            Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(c.accentSoft)
                .border(0.75.dp, c.accent.copy(alpha = 0.22f), RoundedCornerShape(22.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(30.dp)
            )
        }

        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.lock_brand),
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            color = c.textPrimary
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(
                if (passwordMode) R.string.lock_subtitle_password else R.string.lock_subtitle_biometric
            ),
            fontSize = 14.sp,
            color = c.textSecondary,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(36.dp))

        AnimatedContent(
            targetState = passwordMode,
            transitionSpec = {
                fadeIn(tween(200)) togetherWith fadeOut(tween(150))
            },
            label = "lockAuthMode",
            modifier = Modifier.fillMaxWidth()
        ) { isPwMode ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isPwMode) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = vm::setPassword,
                        placeholder = {
                            Text(stringResource(R.string.lock_password_hint), color = c.textTertiary)
                        },
                        singleLine = true,
                        visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPw = !showPw }) {
                                Icon(
                                    painter = painterResource(if (showPw) R.drawable.ic_eye_off else R.drawable.ic_eye),
                                    contentDescription = stringResource(
                                        if (showPw) R.string.common_hide_password else R.string.common_show_password
                                    ),
                                    tint = if (showPw) c.accent else c.textTertiary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        },
                        isError = error != null,
                        enabled = throttle == 0 && !busy,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { vm.unlockWithPassword() }),
                        shape = RoundedCornerShape(13.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = c.accent,
                            unfocusedBorderColor = c.borderStrong,
                            focusedContainerColor = c.surface,
                            unfocusedContainerColor = c.surface,
                            errorBorderColor = c.danger
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .shakeOnTrigger(shakeCount)
                    )

                    AnimatedVisibility(
                        visible = error != null,
                        enter = expandVertically(BkMotion.snappy()) + fadeIn(tween(160)),
                        exit = shrinkVertically(BkMotion.snappy()) + fadeOut(tween(120))
                    ) {
                        error?.let { msg ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.dangerSoft)
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(
                                    text = msg,
                                    color = c.danger,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    BkPrimaryButton(
                        text = if (throttle > 0) {
                            stringResource(R.string.lock_wait_seconds, throttle)
                        } else {
                            stringResource(R.string.lock_unlock)
                        },
                        enabled = throttle == 0 && password.isNotEmpty(),
                        busy = busy,
                        onClick = vm::unlockWithPassword
                    )

                    if (locked.biometricUsable) {
                        Spacer(Modifier.height(10.dp))
                        TextButton(onClick = { vm.setPasswordMode(false) }) {
                            Text(
                                stringResource(R.string.lock_use_biometric),
                                color = c.accent,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else {
                    AnimatedVisibility(
                        visible = error != null,
                        enter = expandVertically(BkMotion.snappy()) + fadeIn(tween(160)),
                        exit = shrinkVertically(BkMotion.snappy()) + fadeOut(tween(120))
                    ) {
                        error?.let { msg ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 14.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.dangerSoft)
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Text(msg, color = c.danger, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }

                    if (locked.biometricUsable) {
                        BkPrimaryButton(
                            text = stringResource(R.string.lock_verify_biometric),
                            onClick = { vm.startBiometricUnlock(activity) }
                        )
                        Spacer(Modifier.height(10.dp))
                        BkSecondaryButton(
                            text = stringResource(R.string.lock_switch_to_password),
                            height = 48.dp,
                            onClick = { vm.setPasswordMode(true) }
                        )
                    } else {
                        BkPrimaryButton(
                            text = stringResource(R.string.lock_use_password),
                            onClick = { vm.setPasswordMode(true) }
                        )
                    }
                }
            }
        }

        Spacer(Modifier.weight(1.2f))

        if (locked.keystoreInvalidated) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.warnSoft)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    stringResource(R.string.lock_keystore_invalidated),
                    fontSize = 12.5.sp,
                    color = c.warn,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(14.dp))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_shield),
                contentDescription = null,
                tint = c.textTertiary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.lock_security_note),
                fontSize = 12.sp,
                color = c.textTertiary
            )
        }
        Spacer(Modifier.height(20.dp))
    }
}
