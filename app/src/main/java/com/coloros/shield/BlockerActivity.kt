package com.coloros.shield

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Màn hình chặn toàn màn hình dạng Activity thực dành cho các gói hệ thống nhạy cảm
 * (`com.android.settings`, màn hình Thông tin ứng dụng, Quản lý quyền, Trình cài đặt...).
 *
 * Trên Android 12+ / ColorOS, các màn hình này bật `setHideOverlayWindows(true)` nên
 * `TYPE_APPLICATION_OVERLAY` sẽ bị hệ điều hành tự ẩn. Activity thực không bị ảnh hưởng bởi cờ đó.
 */
class BlockerActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var contentController: OverlayContentController
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentRulePackage: String = ""
    private var currentUnlockAllowed: Boolean = false
    private var isSelfSystemBlockMode: Boolean = false
    private var currentLayoutResId: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        prefs = PrefsManager.getInstance(applicationContext)
        contentController = OverlayContentController(
            onTurnBackHomeRequested = { pkg, label, countAsTurnBack ->
                handleGoHome(pkg, label, countAsTurnBack)
            },
            onUnlockMinutesRequested = { pkg, label, minutes ->
                handleUnlock(pkg, label, minutes)
            }
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isSelfSystemBlockMode) {
                    handleGoHome(currentRulePackage, "", false)
                } else {
                    val label = OverlayDataFactory.resolveAppLabel(this@BlockerActivity, currentRulePackage)
                    handleGoHome(currentRulePackage, label, currentUnlockAllowed)
                }
            }
        })

        isActive = true
        bindFromIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        bindFromIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        isActive = true
    }

    override fun onDestroy() {
        isActive = false
        mainHandler.removeCallbacksAndMessages(null)
        if (::contentController.isInitialized) {
            contentController.release()
        }
        super.onDestroy()
    }

    private fun applyContentLayout(layoutResId: Int) {
        if (currentLayoutResId == layoutResId) return
        currentLayoutResId = layoutResId
        setContentView(layoutResId)
        val root = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun bindFromIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_IS_SELF_APP_INFO_BLOCK, false) == true) {
            isSelfSystemBlockMode = true
            applyContentLayout(R.layout.overlay_blocker)

            val targetLabel = intent.getStringExtra(EXTRA_SELF_BLOCK_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: getString(R.string.self_block_title_app_info)
            val statusMessage = intent.getStringExtra(EXTRA_SELF_BLOCK_MESSAGE)
                ?.takeIf { it.isNotBlank() }
                ?: getString(R.string.self_block_message_app_info)

            currentRulePackage = packageName
            currentUnlockAllowed = false

            val launchData = OverlayLaunchData(
                packageName = packageName,
                appLabel = targetLabel,
                pauseSeconds = 0,
                opensToday = 0,
                maxDailyOpens = 0,
                minutesUsedToday = 0,
                maxDailyMinutes = 0,
                maxGrantableMinutes = 0,
                unlockAllowed = false,
                statusMessage = statusMessage,
                promptText = "",
                turnBacksToday = prefs.getTodayTurnBacks(),
                isPreviewMode = false,
                groupName = "",
                showDailyQuota = false
            )
            val rootView = findViewById<View>(android.R.id.content)
            contentController.bind(this, rootView, launchData)
            return
        }

        isSelfSystemBlockMode = false
        applyContentLayout(R.layout.overlay_blocker)

        val rulePkg = intent?.getStringExtra(EXTRA_RULE_PACKAGE).orEmpty()
        if (rulePkg.isBlank()) {
            finish()
            return
        }
        val nowMs = System.currentTimeMillis()
        val activeGroup = prefs.findActiveGroupForPackage(rulePkg, nowMs)
        val strictNow = activeGroup != null && ScheduleHelper.isGroupStrictEnforcedNow(activeGroup, nowMs)
        val unlockedNow = prefs.isTemporarilyUnlocked(rulePkg, nowMs)
        if (activeGroup == null || (!strictNow && unlockedNow)) {
            finish()
            return
        }
        if (strictNow && unlockedNow) {
            prefs.revokeTimedSession(rulePkg, nowMs)
        }

        val label = OverlayDataFactory.resolveAppLabel(this, rulePkg)
        val launchData = OverlayDataFactory.buildLaunchData(prefs, rulePkg, label, nowMs, activeGroup)
        currentRulePackage = rulePkg
        currentUnlockAllowed = launchData.unlockAllowed

        val rootView = findViewById<View>(android.R.id.content)
        contentController.bind(this, rootView, launchData)
    }

    private fun handleGoHome(pkg: String, label: String, countAsTurnBack: Boolean) {
        if (countAsTurnBack && pkg.isNotBlank()) {
            prefs.recordTurnBack(pkg, label)
        }
        try {
            startActivity(Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            })
        } catch (t: Throwable) {
            Log.w(TAG, "Không thể mở Home intent: ${t.message}")
        }
        finish()
    }

    private fun handleUnlock(pkg: String, label: String, minutes: Int) {
        val nowMs = System.currentTimeMillis()
        val eligibility = OverlayDataFactory.evaluateUnlock(prefs, pkg, nowMs)
        if (!eligibility.allowed) {
            handleGoHome(pkg, label, false)
            return
        }
        val safeMinutes = ScreenZenLogic.clampSessionMinutes(minutes, eligibility.maxGrantableMinutes) ?: 1
        prefs.grantTimedSession(pkg, label, safeMinutes, nowMs)
        // Trả về màn hình trước (Cài đặt) sau một nhịp ngắn để prefs đồng bộ.
        mainHandler.postDelayed({ finish() }, 120L)
    }

    companion object {
        private const val TAG = "BlockerActivity"
        private const val EXTRA_RULE_PACKAGE = "extra_rule_package"
        private const val EXTRA_IS_SELF_APP_INFO_BLOCK = "extra_is_self_app_info_block"
        private const val EXTRA_SELF_BLOCK_TITLE = "extra_self_block_title"
        private const val EXTRA_SELF_BLOCK_MESSAGE = "extra_self_block_message"
        private const val LAUNCH_PENDING_INTENT_CODE = 4091
        private const val SELF_BLOCK_PENDING_INTENT_CODE = 4092

        @Volatile
        var isActive: Boolean = false
            private set

        @Volatile
        var lastLaunchAttemptMs: Long = 0L
            private set

        fun buildLaunchIntent(context: Context, rulePackage: String): Intent {
            return Intent(context, BlockerActivity::class.java).apply {
                putExtra(EXTRA_RULE_PACKAGE, rulePackage)
                putExtra(EXTRA_IS_SELF_APP_INFO_BLOCK, false)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            }
        }

        fun buildSelfSettingsBlockIntent(
            context: Context,
            targetLabel: String,
            statusMessage: String
        ): Intent {
            return Intent(context, BlockerActivity::class.java).apply {
                putExtra(EXTRA_IS_SELF_APP_INFO_BLOCK, true)
                putExtra(EXTRA_SELF_BLOCK_TITLE, targetLabel)
                putExtra(EXTRA_SELF_BLOCK_MESSAGE, statusMessage)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            }
        }

        fun launch(context: Context, rulePackage: String): Boolean {
            return launchInternal(
                context = context,
                intent = buildLaunchIntent(context, rulePackage),
                requestCode = LAUNCH_PENDING_INTENT_CODE,
                logTag = rulePackage
            )
        }

        fun launchSelfSettingsBlock(
            context: Context,
            targetLabel: String,
            statusMessage: String
        ): Boolean {
            return launchInternal(
                context = context,
                intent = buildSelfSettingsBlockIntent(
                    context = context,
                    targetLabel = targetLabel,
                    statusMessage = statusMessage
                ),
                requestCode = SELF_BLOCK_PENDING_INTENT_CODE,
                logTag = "self_app_info_block"
            )
        }

        private fun launchInternal(
            context: Context,
            intent: Intent,
            requestCode: Int,
            logTag: String
        ): Boolean {
            lastLaunchAttemptMs = System.currentTimeMillis()

            // 1) Thử PendingIntent với quyền khởi chạy Activity nền (Android 14/15+)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    val pi = android.app.PendingIntent.getActivity(
                        context,
                        requestCode,
                        intent,
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                    val options = android.app.ActivityOptions.makeBasic().apply {
                        pendingIntentBackgroundActivityStartMode =
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    }.toBundle()
                    pi.send(context, 0, null, null, null, null, options)
                    Log.i(TAG, "Đã gửi PendingIntent BlockerActivity cho $logTag (API 34+).")
                    return true
                } catch (t: Throwable) {
                    Log.w(TAG, "PendingIntent BlockerActivity lỗi cho $logTag: ${t.message}")
                }
            }

            // 2) Fallback: gọi startActivity trực tiếp
            return try {
                context.startActivity(intent)
                Log.i(TAG, "Đã mở BlockerActivity cho $logTag (chống HIDE_OVERLAY_WINDOWS).")
                true
            } catch (t: Throwable) {
                Log.e(TAG, "Không thể mở BlockerActivity cho $logTag: ${t.message}")
                false
            }
        }
    }
}
