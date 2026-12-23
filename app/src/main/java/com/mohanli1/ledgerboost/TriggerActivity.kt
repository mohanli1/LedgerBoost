package com.mohanli1.ledgerboost

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * 快捷方式 / AI 键入口：一个透明 Activity，不显示界面。
 * 实际动作交给 TriggerRouter 统一处理。
 */
class TriggerActivity : Activity() {

    companion object {
        const val EXTRA_ACTION = "action"
        const val ACTION_AUTO = "auto"
        const val ACTION_SHOT = "shot"
        const val ACTION_LINK = "link"

        fun intent(context: Context, action: String): Intent =
            Intent(context, TriggerActivity::class.java).apply {
                this.action = Intent.ACTION_VIEW
                putExtra(EXTRA_ACTION, action)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EventLog.init(applicationContext)
        val override = intent?.getStringExtra(EXTRA_ACTION)
        // 记录是谁、用哪个动作拉起入口，便于识别桌面上残留的旧快捷方式
        val caller = try {
            callingActivity?.packageName ?: callingPackage
        } catch (_: Exception) {
            null
        }
        EventLog.add("入口：快捷方式（动作=${override ?: "auto"}，调用方=${caller ?: "未知"}）")
        TriggerRouter.execute(
            context = this,
            override = override,
            openSettingsOnFailure = true,
            sourceLabel = "快捷方式"
        )
        finish()
    }
}
