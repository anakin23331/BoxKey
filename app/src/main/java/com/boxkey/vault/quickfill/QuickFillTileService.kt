package com.boxkey.vault.quickfill

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.boxkey.vault.R
import com.boxkey.vault.util.LocaleHelper

/**
 * 下拉状态栏「密盒速填」磁贴：国产 App 屏蔽自动填充时的零切屏入口。
 *
 * 磁贴本身不承载任何状态（`ACTIVE_TILE=false`，永不停在「开启」态）：它只是一次性动作，
 * 点一下就打开半透明检索浮层 [QuickFillActivity]，由用户选条目后走接力复制。
 * 因此这里只做「复位成未激活 + 打标签」与「拉起浮层」两件事。
 */
class QuickFillTileService : TileService() {

    /** 磁贴文案走系统 UI，必须在绑定后立刻套用用户选择的语言。 */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    /** 每次展开状态栏都把磁贴复位：避免系统残留上一次点击的激活态，误导用户以为功能常开。 */
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        tile.state = Tile.STATE_INACTIVE
        tile.label = getString(R.string.quick_fill_tile_label)
        // 副标题从 Android 10 起才支持，低版本设了也不显示，故按 SDK 分支避免无谓调用。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(R.string.quick_fill_tile_subtitle)
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, QuickFillActivity::class.java).apply {
            // 磁贴从系统 UI 发起，没有 Activity 栈可依附：必须 NEW_TASK；
            // CLEAR_TOP 保证反复点击复用同一个浮层，不会叠出多层检索页。
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14 起要求用 PendingIntent 启动，系统才允许同时收起通知栏。
            val pi = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            collapseLegacy(intent)
        }
    }

    /**
     * Android 13 及以下的旧入口：`startActivityAndCollapse(Intent)` 在 API 34 已弃用，
     * 这里单独收敛一行并显式抑制告警，避免主流程里散落 `@Suppress`。
     */
    @Suppress("DEPRECATION")
    private fun collapseLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }
}
