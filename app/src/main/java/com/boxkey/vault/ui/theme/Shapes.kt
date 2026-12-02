package com.boxkey.vault.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * 密盒物理动效系统（参考 ui-moments 微交互设计原则）：
 * 全部核心交互使用统一阻尼弹簧，克制、跟手、无拖泥带水。
 */
object BkMotion {
    /** 快速轻巧弹簧：按钮按压回弹、复制态变、开关切换。 */
    fun <T> snappy(): SpringSpec<T> = spring(
        dampingRatio = 0.72f,
        stiffness = 520f
    )

    /** 丝滑阻尼弹簧：分段滑块、布局展开、页面内容过渡。 */
    fun <T> smooth(): SpringSpec<T> = spring(
        dampingRatio = 0.82f,
        stiffness = 380f
    )

    /** 俏皮轻弹弹簧：置顶星标、成功对勾强调。 */
    fun <T> bouncy(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = 460f
    )
}

/**
 * 触感按压缩放修饰符：按下时微幅弹性下沉，松手自然回弹，点击触发轻触觉反馈。
 */
fun Modifier.tactileClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    haptic: Boolean = false,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = BkMotion.snappy(),
        label = "tactileScale"
    )
    val haptics = LocalHapticFeedback.current
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled
        ) {
            if (haptic) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

/**
 * 支持长按的触感按压缩放修饰符（用于列表卡片：短按打开，长按触发触觉与删除菜单）。
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tactileCombinedClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.98f,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = BkMotion.snappy(),
        label = "tactileCombinedScale"
    )
    val haptics = LocalHapticFeedback.current
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick?.let { cb ->
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    cb()
                }
            }
        )
}

/**
 * 错误提示时的阻尼水平抖动（每次 [trigger] 递增触发一次短促阻尼抖动）。
 */
fun Modifier.shakeOnTrigger(trigger: Int): Modifier = composed {
    val offsetX = remember { Animatable(0f) }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(trigger) {
        if (trigger > 0) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            val amplitudes = listOf(-14f, 14f, -10f, 10f, -5f, 5f, 0f)
            for (amp in amplitudes) {
                offsetX.animateTo(amp, animationSpec = tween(durationMillis = 42))
            }
        }
    }
    this.graphicsLayer { translationX = offsetX.value }
}
