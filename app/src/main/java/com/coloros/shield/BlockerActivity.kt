package com.coloros.shield

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton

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
    private var isUninstallGuardMode: Boolean = false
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
                if (isUninstallGuardMode) {
                    closeUninstallGuardToHome()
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
        if (intent?.getBooleanExtra(EXTRA_IS_UNINSTALL_GUARD, false) == true) {
            isUninstallGuardMode = true
            if (::contentController.isInitialized) {
                contentController.release()
            }
            applyContentLayout(R.layout.activity_uninstall_guard)

            val guardType = intent.getStringExtra(EXTRA_GUARD_TYPE) ?: UninstallGuardHelper.SelfGuardAction.UNINSTALL_CONFIRM.guardType
            val detoxRemainingMs = intent.getLongExtra(EXTRA_DETOX_REMAINING_MS, 0L).coerceAtLeast(0L)
            val tvBadge = findViewById<TextView>(R.id.tvUninstallGuardBadge)
            val tvTitle = findViewById<TextView>(R.id.tvUninstallGuardTitle)
            val tvSubtitle = findViewById<TextView>(R.id.tvUninstallGuardSubtitle)
            val progressBar = findViewById<ProgressBar>(R.id.progressUninstallAttempts)
            val tvWindow = findViewById<TextView>(R.id.tvUninstallWindowRemaining)
            val tvHint = findViewById<TextView>(R.id.tvUninstallRemainingHint)

            if (guardType == UninstallGuardHelper.SelfGuardAction.DETOX_APP_INFO_LOCK.guardType) {
                val remText = UninstallGuardHelper.formatRemainingVietnamese(detoxRemainingMs)
                tvBadge.text = getString(R.string.detox_settings_guard_badge)
                tvTitle.text = getString(R.string.detox_settings_guard_screen_title, remText)
                tvSubtitle.text = getString(R.string.detox_settings_guard_screen_subtitle)
                progressBar.max = 100
                progressBar.progress = 100
                tvWindow.text = getString(R.string.detox_settings_guard_window_remaining, remText)
                tvHint.text = getString(R.string.detox_settings_guard_hint)
            } else {
                val attemptCount = intent.getIntExtra(EXTRA_UNINSTALL_ATTEMPTS, 1)
                    .coerceIn(1, UninstallGuardHelper.REQUIRED_ATTEMPTS)
                val requiredCount = intent.getIntExtra(
                    EXTRA_UNINSTALL_REQUIRED,
                    UninstallGuardHelper.REQUIRED_ATTEMPTS
                ).coerceAtLeast(1)
                val remainingWindowMs = intent.getLongExtra(EXTRA_UNINSTALL_WINDOW_MS, 0L)
                    .coerceAtLeast(0L)
                val leftAttempts = (requiredCount - attemptCount).coerceAtLeast(0)

                val (badgeRes, subtitleRes) = when (guardType) {
                    UninstallGuardHelper.SelfGuardAction.FORCE_STOP_CONFIRM.guardType ->
                        R.string.force_stop_guard_badge to R.string.force_stop_guard_screen_subtitle
                    UninstallGuardHelper.SelfGuardAction.ACCESSIBILITY_DISABLE_CONFIRM.guardType ->
                        R.string.accessibility_guard_badge to R.string.accessibility_guard_screen_subtitle
                    else ->
                        R.string.uninstall_guard_badge to R.string.uninstall_guard_screen_subtitle
                }
                tvBadge.text = getString(badgeRes)
                tvTitle.text = getString(R.string.uninstall_guard_screen_title, attemptCount, requiredCount)
                tvSubtitle.text = getString(subtitleRes)
                progressBar.max = requiredCount
                progressBar.progress = attemptCount
                tvWindow.text = getString(
                    R.string.uninstall_guard_window_remaining,
                    UninstallGuardHelper.formatRemainingVietnamese(remainingWindowMs)
                )
                tvHint.text = getString(R.string.uninstall_guard_remaining_hint, leftAttempts)
            }

            findViewById<MaterialButton>(R.id.btnUninstallGuardClose).setOnClickListener {
                closeUninstallGuardToHome()
            }
            return
        }

        isUninstallGuardMode = false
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

    private fun closeUninstallGuardToHome() {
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
        private const val EXTRA_IS_UNINSTALL_GUARD = "extra_is_uninstall_guard"
        private const val EXTRA_UNINSTALL_ATTEMPTS = "extra_uninstall_attempts"
        private const val EXTRA_UNINSTALL_REQUIRED = "extra_uninstall_required"
        private const val EXTRA_UNINSTALL_WINDOW_MS = "extra_uninstall_window_ms"
        private const val EXTRA_GUARD_TYPE = "extra_guard_type"
        private const val EXTRA_DETOX_REMAINING_MS = "extra_detox_remaining_ms"
        private const val LAUNCH_PENDING_INTENT_CODE = 4091
        private const val UNINSTALL_GUARD_PENDING_INTENT_CODE = 4092

        @Volatile
        var isActive: Boolean = false
            private set

        @Volatile
        var lastLaunchAttemptMs: Long = 0L
            private set

        fun buildLaunchIntent(context: Context, rulePackage: String): Intent {
            return Intent(context, BlockerActivity::class.java).apply {
                putExtra(EXTRA_RULE_PACKAGE, rulePackage)
                putExtra(EXTRA_IS_UNINSTALL_GUARD, false)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            }
        }

        fun buildUninstallGuardIntent(
            context: Context,
            attemptCount: Int,
            requiredCount: Int,
            remainingWindowMs: Long,
            guardType: String = UninstallGuardHelper.SelfGuardAction.UNINSTALL_CONFIRM.guardType,
            detoxRemainingMs: Long = 0L
        ): Intent {
            return Intent(context, BlockerActivity::class.java).apply {
                putExtra(EXTRA_IS_UNINSTALL_GUARD, true)
                putExtra(EXTRA_UNINSTALL_ATTEMPTS, attemptCount)
                putExtra(EXTRA_UNINSTALL_REQUIRED, requiredCount)
                putExtra(EXTRA_UNINSTALL_WINDOW_MS, remainingWindowMs)
                putExtra(EXTRA_GUARD_TYPE, guardType)
                putExtra(EXTRA_DETOX_REMAINING_MS, detoxRemainingMs)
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

        fun launchUninstallGuard(
            context: Context,
            attemptCount: Int,
            requiredCount: Int,
            remainingWindowMs: Long,
            guardType: String = UninstallGuardHelper.SelfGuardAction.UNINSTALL_CONFIRM.guardType,
            detoxRemainingMs: Long = 0L
        ): Boolean {
            return launchInternal(
                context = context,
                intent = buildUninstallGuardIntent(
                    context = context,
                    attemptCount = attemptCount,
                    requiredCount = requiredCount,
                    remainingWindowMs = remainingWindowMs,
                    guardType = guardType,
                    detoxRemainingMs = detoxRemainingMs
                ),
                requestCode = UNINSTALL_GUARD_PENDING_INTENT_CODE,
                logTag = "self_guard_${guardType}_$attemptCount/$requiredCount"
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
