package com.teteonauta.tabs10fe.classicdex.ui

import android.app.Activity
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.teteonauta.tabs10fe.classicdex.Config
import com.teteonauta.tabs10fe.classicdex.ModuleStatus
import com.teteonauta.tabs10fe.classicdex.R
import kotlin.math.roundToInt

/**
 * Native Samsung One UI 9 style Settings screen for Classic DeX:
 * - Edge-to-edge DayNight One UI 9 palette (#F3F3F5/#FCFCFF Light, #010102/#17171A Dark, #387AFF Accent)
 * - Expandable Viewing Area collapsing smoothly into a sticky One UI toolbar
 * - Responsive centered tablet column (max 680dp, 20-24dp margins)
 * - Authentic 26dp Focus Blocks, One UI 9 Master Switch Bar, custom One UI 9 pill Switches,
 *   vector DeX hero illustration, and segmented taskbar-scale control
 */
class MainActivity : Activity() {

    private lateinit var collapsedTitle: TextView
    private lateinit var expandedHeader: LinearLayout
    private lateinit var expandedSubtitle: TextView

    private lateinit var masterBar: LinearLayout
    private lateinit var masterLabel: TextView
    private lateinit var masterSwitch: OneUiSwitch

    private lateinit var heroIllustration: DexHeroIllustrationView
    private lateinit var hideStatusBarSwitch: OneUiSwitch
    private lateinit var desktopFirstSwitch: OneUiSwitch
    private lateinit var scaleSubtitle: TextView
    private lateinit var moduleStatusSubtitle: TextView

    private val scalePills = mutableMapOf<Int, TextView>()
    private var statusBarInsetTop = 0
    private var navBarInsetBottom = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureEdgeToEdge()

        val canvasColor = getColor(R.color.oneui_canvas)
        val rootFrame = FrameLayout(this).apply {
            setBackgroundColor(canvasColor)
        }

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_ALWAYS
            isVerticalScrollBarEnabled = false
        }

        // Responsive outer container centering content nicely on wide tablet screens
        val scrollInner = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val screenWidthDp = resources.configuration.screenWidthDp
        val screenHeightDp = resources.configuration.screenHeightDp
        val sideMarginDp = if (screenWidthDp >= 600) 24 else 16
        val maxContentWidthPx = dp(680)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL
            )
            setPadding(dp(sideMarginDp), 0, dp(sideMarginDp), dp(36))
        }

        // Clamp column width to 680dp on wide screens (One UI responsive tablet keyline)
        rootFrame.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val avail = right - left
            val targetW = if (avail > maxContentWidthPx + dp(sideMarginDp * 2)) {
                maxContentWidthPx + dp(sideMarginDp * 2)
            } else {
                ViewGroup.LayoutParams.MATCH_PARENT
            }
            if (column.layoutParams.width != targetW) {
                column.layoutParams = (column.layoutParams as FrameLayout.LayoutParams).apply {
                    width = targetW
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            }
        }

        // 1. One UI Expandable Viewing Area (18.5% height on tablet, clamped 128..196dp)
        val expandedHeightDp = (screenHeightDp * 0.185f).roundToInt().coerceIn(124, 188)
        expandedHeader = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(expandedHeightDp)
            )
            setPadding(dp(8), dp(24), dp(8), dp(8))
        }

        val expandedTitle = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 34f
            setTextColor(getColor(R.color.oneui_text_primary))
            typeface = Typeface.create("sec-roboto-light", Typeface.NORMAL)
            letterSpacing = -0.02f
            gravity = Gravity.CENTER
        }

        expandedSubtitle = TextView(this).apply {
            textSize = 14f
            setTextColor(getColor(R.color.oneui_text_secondary))
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        }

        expandedHeader.addView(expandedTitle)
        expandedHeader.addView(expandedSubtitle)

        // 2. Master Switch Bar (One UI 9 26dp rounded Focus Block)
        masterBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(24), dp(14), dp(22), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onMasterToggleTapped()
            }
        }

        masterLabel = TextView(this).apply {
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        masterSwitch = OneUiSwitch(this)
        masterBar.addView(masterLabel)
        masterBar.addView(masterSwitch)

        // 3. Hero Visual Preview Focus Block (26dp radius)
        val heroCard = createFocusBlock().apply {
            setPadding(dp(16), dp(16), dp(16), dp(20))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(16)
            }
        }

        heroIllustration = DexHeroIllustrationView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(176)
            )
        }

        val heroDescription = TextView(this).apply {
            text = "Use a experiência clássica do Samsung DeX diretamente na tela do tablet, com barra de tarefas, janelas livres e menu de aplicativos."
            textSize = 14.5f
            setTextColor(getColor(R.color.oneui_text_secondary))
            setLineSpacing(dp(3).toFloat(), 1.0f)
            setPadding(dp(8), dp(16), dp(8), 0)
        }

        heroCard.addView(heroIllustration)
        heroCard.addView(heroDescription)

        // 4. Personalization Section (Grouped One UI 9 Focus Block)
        val customSubheader = createSubheader("Personalização")
        val customCard = createFocusBlock()

        hideStatusBarSwitch = OneUiSwitch(this)
        val hideBarRow = createSwitchRow(
            title = "Ocultar barra de status",
            subtitle = "Maximiza janelas até o topo da tela durante o DeX",
            toggle = hideStatusBarSwitch
        ) { isChecked ->
            DexToggleManager.setGlobalInt(
                this@MainActivity,
                Config.KEY_HIDE_STATUS_BAR,
                if (isChecked) 1 else 0
            )
        }

        desktopFirstSwitch = OneUiSwitch(this)
        val desktopFirstRow = createSwitchRow(
            title = "Abrir aplicativos em janelas",
            subtitle = "Mantém o formato de área de trabalho por padrão",
            toggle = desktopFirstSwitch
        ) { isChecked ->
            DexToggleManager.setGlobalInt(
                this@MainActivity,
                Config.KEY_DESKTOP_FIRST,
                if (isChecked) 1 else 0
            )
        }

        // Taskbar scale segmented control row inside the same Focus Block
        val scaleRowContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(20))
        }

        val scaleTitle = TextView(this).apply {
            text = "Tamanho da barra de tarefas"
            textSize = 16.5f
            setTextColor(getColor(R.color.oneui_text_primary))
        }

        scaleSubtitle = TextView(this).apply {
            textSize = 13.5f
            setTextColor(getColor(R.color.oneui_primary))
            setPadding(0, dp(2), 0, dp(14))
        }

        val segmentTrack = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(getColor(R.color.oneui_segment_bg))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val scaleOptions = listOf(
            125 to "Compacta",
            150 to "Padrão",
            175 to "Grande"
        )
        for ((percent, label) in scaleOptions) {
            val pill = TextView(this).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    val reload = DexToggleManager.isEnabled(this@MainActivity)
                    DexToggleManager.setGlobalInt(
                        this@MainActivity,
                        Config.KEY_TASKBAR_SCALE,
                        percent,
                        reloadLauncher = reload
                    )
                    updateScalePills(percent)
                }
            }
            scalePills[percent] = pill
            segmentTrack.addView(pill)
        }

        scaleRowContainer.addView(scaleTitle)
        scaleRowContainer.addView(scaleSubtitle)
        scaleRowContainer.addView(segmentTrack)

        customCard.addView(hideBarRow)
        customCard.addView(createInsetDivider())
        customCard.addView(desktopFirstRow)
        customCard.addView(createInsetDivider())
        customCard.addView(scaleRowContainer)

        // 5. Details & Tips Section (Grouped One UI 9 Focus Block)
        val detailsSubheader = createSubheader("Sobre o modo")
        val detailsCard = createFocusBlock()

        val dpiInfoRow = createInfoRow(
            title = "Largura mínima automática",
            subtitle = "Ajustada para 952 dp no DeX e restaurada ao sair"
        )
        val shortcutsInfoRow = createInfoRow(
            title = "Atalhos rápidos",
            subtitle = "Toque em \"Desconectar visor\" no painel rápido para sair, ou segure na área de trabalho para abrir o menu."
        )
        val statusPair = createInfoRowWithSubtitleRef(
            title = "Módulo do sistema",
            subtitle = ""
        )
        moduleStatusSubtitle = statusPair.second

        detailsCard.addView(dpiInfoRow)
        detailsCard.addView(createInsetDivider())
        detailsCard.addView(shortcutsInfoRow)
        detailsCard.addView(createInsetDivider())
        detailsCard.addView(statusPair.first)

        // Assemble scrollable column
        column.addView(expandedHeader)
        column.addView(masterBar)
        column.addView(heroCard)
        column.addView(customSubheader)
        column.addView(customCard)
        column.addView(detailsSubheader)
        column.addView(detailsCard)

        scrollInner.addView(column)
        scrollView.addView(scrollInner)

        // Sticky One UI collapsed top app bar (fades in smoothly when scrolled past viewing area)
        val stickyToolbar = FrameLayout(this).apply {
            setBackgroundColor(canvasColor)
            alpha = 0f
            elevation = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        collapsedTitle = TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(getColor(R.color.oneui_text_primary))
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(14), dp(24), dp(14))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(56)
            )
        }
        stickyToolbar.addView(collapsedTitle)

        // Scroll-linked One UI collapse fade
        scrollView.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            val threshold = dp(expandedHeightDp - 44).toFloat().coerceAtLeast(1f)
            val fraction = (scrollY / threshold).coerceIn(0f, 1f)
            expandedHeader.alpha = (1f - fraction * 1.35f).coerceIn(0f, 1f)
            stickyToolbar.alpha = ((fraction - 0.55f) / 0.45f).coerceIn(0f, 1f)
        }

        // Edge-to-edge WindowInsets handling (StatusBar + NavigationBar safe area)
        rootFrame.setOnApplyWindowInsetsListener { _, insets ->
            val sysBars = insets.getInsets(WindowInsets.Type.systemBars())
            statusBarInsetTop = sysBars.top
            navBarInsetBottom = sysBars.bottom

            stickyToolbar.setPadding(0, statusBarInsetTop, 0, 0)
            column.setPadding(
                dp(sideMarginDp),
                statusBarInsetTop,
                dp(sideMarginDp),
                navBarInsetBottom + dp(32)
            )
            insets
        }

        rootFrame.addView(
            scrollView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        rootFrame.addView(stickyToolbar)
        setContentView(rootFrame)
    }

    override fun onResume() {
        super.onResume()
        refreshUi(animate = false)
    }

    private fun configureEdgeToEdge() {
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        window.decorView.post {
            val ctrl = window.insetsController ?: return@post
            val flags = if (isNight) {
                0
            } else {
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            }
            ctrl.setSystemBarsAppearance(
                flags,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            )
        }
    }

    private fun onMasterToggleTapped() {
        val target = !DexToggleManager.isEnabled(this)
        masterSwitch.setChecked(target, animate = true)
        updateMasterBarVisuals(target)

        if (ModuleStatus.isModuleActive()) {
            DexToggleManager.applyModeSwitch(
                this,
                target,
                playAnimation = true
            )
            finish()
        } else {
            startActivity(DexTransitionActivity.createIntent(this, target))
        }
    }

    private fun refreshUi(animate: Boolean) {
        val enabled = DexToggleManager.isEnabled(this)
        masterSwitch.setChecked(enabled, animate = animate)
        updateMasterBarVisuals(enabled)
        heroIllustration.setDexActive(enabled)

        hideStatusBarSwitch.setChecked(DexToggleManager.isHideStatusBar(this), animate = animate)
        desktopFirstSwitch.setChecked(DexToggleManager.isDesktopFirst(this), animate = animate)
        updateScalePills(DexToggleManager.getTaskbarScalePercent(this))

        val active = ModuleStatus.isModuleActive()
        if (active) {
            moduleStatusSubtitle.text = "Ativo no Vector / LSPosed"
            moduleStatusSubtitle.setTextColor(getColor(R.color.oneui_status_ok))
        } else {
            moduleStatusSubtitle.text = "Aguardando ativação no Vector / LSPosed"
            moduleStatusSubtitle.setTextColor(getColor(R.color.oneui_status_warn))
        }
    }

    private fun updateMasterBarVisuals(enabled: Boolean) {
        expandedSubtitle.text = if (enabled) "Ativo na tela interna" else "Modo tablet padrão"
        masterLabel.text = if (enabled) "Ativado" else "Desativado"
        masterLabel.setTextColor(
            getColor(if (enabled) R.color.oneui_primary else R.color.oneui_text_primary)
        )

        val bgFill = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            setColor(getColor(if (enabled) R.color.oneui_switchbar_on else R.color.oneui_switchbar_off))
        }
        val mask = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            setColor(Color.WHITE)
        }
        masterBar.background = RippleDrawable(
            ColorStateList.valueOf(getColor(R.color.oneui_ripple)),
            bgFill,
            mask
        )
    }

    private fun updateScalePills(selectedPercent: Int) {
        scaleSubtitle.text = when (selectedPercent) {
            125 -> "Compacta (1,25x)"
            175 -> "Grande (1,75x)"
            else -> "Padrão (1,5x)"
        }

        val selectedBgColor = getColor(R.color.oneui_segment_selected)
        val primaryColor = getColor(R.color.oneui_primary)
        val secondaryText = getColor(R.color.oneui_text_secondary)

        for ((percent, pill) in scalePills) {
            val isSelected = percent == selectedPercent
            if (isSelected) {
                pill.setTextColor(primaryColor)
                pill.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                pill.background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(selectedBgColor)
                }
                pill.elevation = dp(1).toFloat()
            } else {
                pill.setTextColor(secondaryText)
                pill.typeface = Typeface.DEFAULT
                pill.background = null
                pill.elevation = 0f
            }
        }
    }

    private fun createFocusBlock(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = dp(26).toFloat()
                setColor(getColor(R.color.oneui_card))
            }
        }
    }

    private fun createSubheader(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(getColor(R.color.oneui_subheader))
            setPadding(dp(24), dp(22), dp(24), dp(8))
        }
    }

    private fun createSwitchRow(
        title: String,
        subtitle: String,
        toggle: OneUiSwitch,
        onToggle: (Boolean) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(68)
            setPadding(dp(24), dp(14), dp(22), dp(14))
            background = createRowRipple()
            isClickable = true
            isFocusable = true
        }

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(16)
            }
        }

        val titleView = TextView(this).apply {
            text = title
            textSize = 16.5f
            setTextColor(getColor(R.color.oneui_text_primary))
        }

        val subView = TextView(this).apply {
            text = subtitle
            textSize = 13.5f
            setTextColor(getColor(R.color.oneui_text_secondary))
            setPadding(0, dp(2), 0, 0)
        }

        textCol.addView(titleView)
        textCol.addView(subView)

        toggle.onCheckedChangeListener = onToggle
        row.setOnClickListener {
            row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            toggle.toggleAnimated()
        }

        row.addView(textCol)
        row.addView(toggle)
        return row
    }

    private fun createInfoRow(title: String, subtitle: String): LinearLayout {
        return createInfoRowWithSubtitleRef(title, subtitle).first
    }

    private fun createInfoRowWithSubtitleRef(
        title: String,
        subtitle: String
    ): Pair<LinearLayout, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = dp(62)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(14), dp(24), dp(14))
        }

        val titleView = TextView(this).apply {
            text = title
            textSize = 16.5f
            setTextColor(getColor(R.color.oneui_text_primary))
        }

        val subView = TextView(this).apply {
            text = subtitle
            textSize = 13.5f
            setTextColor(getColor(R.color.oneui_text_secondary))
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(0, dp(3), 0, 0)
        }

        row.addView(titleView)
        row.addView(subView)
        return row to subView
    }

    private fun createInsetDivider(): View {
        return View(this).apply {
            setBackgroundColor(getColor(R.color.oneui_divider))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                1.coerceAtLeast((0.75f * resources.displayMetrics.density).roundToInt())
            ).apply {
                marginStart = dp(24)
                marginEnd = dp(24)
            }
        }
    }

    private fun createRowRipple(): RippleDrawable {
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
        }
        return RippleDrawable(
            ColorStateList.valueOf(getColor(R.color.oneui_ripple)),
            null,
            mask
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
