package io.legado.app.ui.novelsnap

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.legado.app.help.novelsnap.BaseModelItem
import io.legado.app.help.novelsnap.CharacterFaceBinding
import io.legado.app.help.novelsnap.NovelSnapClient
import io.legado.app.help.novelsnap.NovelSnapConfig
import io.legado.app.help.novelsnap.NovelSnapStore
import io.legado.app.model.ReadBook
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Settings, Krea 2 base model selector, resolution preset/custom WxH,
 * visual face LoRA gallery, and rich per-book / global character profile bindings
 * (full name + aliases + optional regex + LoRA + appearance description) for「阅读 · 绘」.
 */
class NovelSnapSettingsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_BOOK_URL = "book_url"
        const val EXTRA_BOOK_NAME = "book_name"

        fun start(context: Context, bookUrl: String? = null, bookName: String? = null) {
            val intent = Intent(context, NovelSnapSettingsActivity::class.java).apply {
                if (!bookUrl.isNullOrBlank()) putExtra(EXTRA_BOOK_URL, bookUrl)
                if (!bookName.isNullOrBlank()) putExtra(EXTRA_BOOK_NAME, bookName)
            }
            context.startActivity(intent)
        }
    }

    private var currentBookUrl: String = NovelSnapConfig.GLOBAL_BOOK_KEY
    private var currentBookName: String = "全局默认人设库"
    private var showingGlobalScope: Boolean = false

    private lateinit var urlInput: EditText
    private lateinit var statusText: TextView
    private lateinit var modelCurrentView: TextView
    private lateinit var modelsContainer: LinearLayout
    private lateinit var bindingsContainer: LinearLayout
    private lateinit var defaultFaceAdapter: NovelSnapFaceGridAdapter
    private lateinit var defaultFaceHeader: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val extraUrl = intent.getStringExtra(EXTRA_BOOK_URL)
            ?: ReadBook.book?.bookUrl
        val extraName = intent.getStringExtra(EXTRA_BOOK_NAME)
            ?: ReadBook.book?.name

        if (!extraUrl.isNullOrBlank()) {
            currentBookUrl = extraUrl
            currentBookName = extraName?.takeIf { it.isNotBlank() } ?: "当前书籍"
            showingGlobalScope = false
        } else {
            currentBookUrl = NovelSnapConfig.GLOBAL_BOOK_KEY
            currentBookName = "全局人设绑定"
            showingGlobalScope = true
        }

        @Suppress("DEPRECATION")
        window.statusBarColor = NovelSnapTheme.BG_CARD
        @Suppress("DEPRECATION")
        window.navigationBarColor = NovelSnapTheme.BG_OBSIDIAN
        setContentView(buildContentView())

        syncGateway(silent = true)
    }

    private fun activeBindingKey(): String {
        return if (showingGlobalScope) NovelSnapConfig.GLOBAL_BOOK_KEY else currentBookUrl
    }

    private fun buildContentView(): View {
        val ctx = this
        val d6 = NovelSnapTheme.dp(ctx, 6)
        val d8 = NovelSnapTheme.dp(ctx, 8)
        val d12 = NovelSnapTheme.dp(ctx, 12)
        val d16 = NovelSnapTheme.dp(ctx, 16)

        val outer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(NovelSnapTheme.BG_OBSIDIAN)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Top Bar
        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(d12, d16, d16, d12)
            setBackgroundColor(NovelSnapTheme.BG_CARD)
        }
        val backBtn = TextView(ctx).apply {
            text = "←"
            textSize = 20f
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            setPadding(d8, d8, d12, d8)
            setOnClickListener { finish() }
        }
        val titleCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(ctx).apply {
            text = "✦ 阅读 · 绘 — AI 插图设置"
            textSize = 16.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.TEXT_PRIMARY)
        })
        titleCol.addView(TextView(ctx).apply {
            text = "已缓存插图 ${NovelSnapStore.getTotalRecordCount()} 处 · Krea 2 局域网实时生图"
            textSize = 11.5f
            setTextColor(NovelSnapTheme.TEXT_MUTED)
        })
        topBar.addView(backBtn)
        topBar.addView(titleCol)
        outer.addView(topBar)

        val scroll = NestedScrollView(ctx).apply {
            isFillViewport = true
            isSmoothScrollingEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d16, d16, d16, NovelSnapTheme.dp(ctx, 48))
        }
        scroll.addView(content)
        outer.addView(scroll)

        ViewCompat.setOnApplyWindowInsetsListener(outer) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topBar.setPadding(d12, sysBars.top + d12, d16, d12)
            content.setPadding(d16, d16, d16, sysBars.bottom + NovelSnapTheme.dp(ctx, 48))
            insets
        }

        // 1. Gateway Connection Card
        val gatewayCard = makeCard("局域网网关（NovelSnap Server）")
        urlInput = EditText(ctx).apply {
            setText(NovelSnapConfig.serverUrl)
            hint = "http://192.168.31.65:8765"
            setHintTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_MUTED))
            setTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_PRIMARY))
            textSize = 14f
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setPadding(d12, d12, d12, d12)
            background = NovelSnapTheme.roundedBg(
                ctx,
                NovelSnapTheme.BG_OBSIDIAN,
                10,
                NovelSnapTheme.BORDER_SUBTLE
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d12 }
        }
        gatewayCard.addView(urlInput)

        val testBtn = TextView(ctx).apply {
            text = "✦ 保存地址并同步底模 / 人脸库"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.BG_OBSIDIAN)
            gravity = Gravity.CENTER
            setPadding(d12, NovelSnapTheme.dp(ctx, 11), d12, NovelSnapTheme.dp(ctx, 11))
            background = NovelSnapTheme.roseGoldGradient(ctx, 12)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
            setOnClickListener {
                val cleanUrl = NovelSnapConfig.sanitizeUrl(urlInput.text.toString())
                urlInput.setText(cleanUrl)
                NovelSnapConfig.serverUrl = cleanUrl
                syncGateway(silent = false)
            }
        }
        gatewayCard.addView(testBtn)

        statusText = TextView(ctx).apply {
            text = "等待连接测试…"
            textSize = 12f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
        }
        gatewayCard.addView(statusText)
        content.addView(gatewayCard)

        // 2. Krea 2 Base Model Selector Card
        val modelCard = makeCard("Krea 2 底模选择（同步自本机 ComfyUI）")
        val modelTopRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
        }
        modelCurrentView = TextView(ctx).apply {
            text = "当前：${NovelSnapConfig.formatModelLabel(NovelSnapConfig.defaultModel)}"
            textSize = 12.5f
            setTextColor(NovelSnapTheme.ROSE_GOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val refreshModelsBtn = TextView(ctx).apply {
            text = "↻ 刷新底模"
            textSize = 12f
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            setPadding(d12, NovelSnapTheme.dp(ctx, 5), d12, NovelSnapTheme.dp(ctx, 5))
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_OBSIDIAN, 8, NovelSnapTheme.BORDER_SUBTLE)
            setOnClickListener { syncModels(showToast = true) }
        }
        modelTopRow.addView(modelCurrentView)
        modelTopRow.addView(refreshModelsBtn)
        modelCard.addView(modelTopRow)

        modelsContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        modelCard.addView(modelsContainer)
        renderModelsList(NovelSnapClient.getCachedModels())
        content.addView(modelCard)

        // 3. Default Generation Strategy & Resolution Card
        val strategyCard = makeCard("默认生图策略与分辨率（短按「✦ 配图」直接生效）")

        strategyCard.addView(makeSwitchRow("正文内嵌显示 AI 插图", NovelSnapConfig.enableInlineImages) { checked ->
            NovelSnapConfig.enableInlineImages = checked
            ReadBook.book?.let { b ->
                ReadBook.refreshChapterForNovelSnap(b.bookUrl, ReadBook.durChapterIndex)
            }
        })
        strategyCard.addView(makeSwitchRow("启用网关 LLM 画面扩写（按网关预设）", NovelSnapConfig.useLlm) { checked ->
            NovelSnapConfig.useLlm = checked
        })

        // Plan toggle
        strategyCard.addView(makeSubLabel("生成方案"))
        val planRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d12 }
        }
        val planBtns = mutableListOf<Pair<String, TextView>>()
        fun refreshPlan() {
            planBtns.forEach { (id, tv) ->
                val active = id == NovelSnapConfig.defaultPlan
                tv.background = NovelSnapTheme.roundedBg(
                    ctx,
                    if (active) NovelSnapTheme.ROSE_GOLD_SOFT else NovelSnapTheme.BG_OBSIDIAN,
                    10,
                    if (active) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BORDER_SUBTLE,
                )
                tv.setTextColor(if (active) NovelSnapTheme.ROSE_GOLD_BRIGHT else NovelSnapTheme.TEXT_SECONDARY)
            }
        }
        listOf(
            NovelSnapConfig.PLAN_DETAIL to "✦ 细节双采 (~14s)",
            NovelSnapConfig.PLAN_FAST to "⚡ 极速版 (~7s)",
        ).forEachIndexed { idx, (id, label) ->
            val btn = TextView(ctx).apply {
                text = label
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(d8, NovelSnapTheme.dp(ctx, 10), d8, NovelSnapTheme.dp(ctx, 10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = d8
                }
                setOnClickListener {
                    NovelSnapConfig.defaultPlan = id
                    refreshPlan()
                }
            }
            planBtns.add(id to btn)
            planRow.addView(btn)
        }
        refreshPlan()
        strategyCard.addView(planRow)

        // Resolution presets + custom W x H
        val resHeaderRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d6 }
        }
        resHeaderRow.addView(TextView(ctx).apply {
            text = "生图分辨率（可选预设或自定义）"
            textSize = 12.5f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val currentResLabel = TextView(ctx).apply {
            text = NovelSnapConfig.formatResolution(NovelSnapConfig.defaultWidth, NovelSnapConfig.defaultHeight)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
        }
        resHeaderRow.addView(currentResLabel)
        strategyCard.addView(resHeaderRow)

        val customWidthInput = EditText(ctx).apply {
            setText(NovelSnapConfig.defaultWidth.toString())
            hint = "宽"
            setHintTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_MUTED))
            setTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_PRIMARY))
            textSize = 13f
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            gravity = Gravity.CENTER
            setPadding(d8, d8, d8, d8)
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_OBSIDIAN, 8, NovelSnapTheme.BORDER_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val customHeightInput = EditText(ctx).apply {
            setText(NovelSnapConfig.defaultHeight.toString())
            hint = "高"
            setHintTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_MUTED))
            setTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_PRIMARY))
            textSize = 13f
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            gravity = Gravity.CENTER
            setPadding(d8, d8, d8, d8)
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_OBSIDIAN, 8, NovelSnapTheme.BORDER_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val resPresetBtns = mutableListOf<Triple<Int, Int, TextView>>()
        fun refreshResSelection() {
            val curW = NovelSnapConfig.defaultWidth
            val curH = NovelSnapConfig.defaultHeight
            currentResLabel.text = "${curW}×${curH}"
            if (customWidthInput.text.toString() != curW.toString()) {
                customWidthInput.setText(curW.toString())
            }
            if (customHeightInput.text.toString() != curH.toString()) {
                customHeightInput.setText(curH.toString())
            }
            resPresetBtns.forEach { (w, h, tv) ->
                val active = w == curW && h == curH
                tv.background = NovelSnapTheme.roundedBg(
                    ctx,
                    if (active) NovelSnapTheme.ROSE_GOLD_SOFT else NovelSnapTheme.BG_OBSIDIAN,
                    9,
                    if (active) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BORDER_SUBTLE,
                )
                tv.setTextColor(if (active) NovelSnapTheme.ROSE_GOLD_BRIGHT else NovelSnapTheme.TEXT_SECONDARY)
            }
        }

        // 2 rows x 3 cols of resolution presets
        NovelSnapConfig.RESOLUTION_PRESETS.chunked(3).forEach { chunk ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = d6 }
            }
            chunk.forEachIndexed { idx, preset ->
                val btn = TextView(ctx).apply {
                    text = preset.label
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setPadding(NovelSnapTheme.dp(ctx, 4), NovelSnapTheme.dp(ctx, 8), NovelSnapTheme.dp(ctx, 4), NovelSnapTheme.dp(ctx, 8))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) leftMargin = d6
                    }
                    setOnClickListener {
                        NovelSnapConfig.defaultWidth = preset.width
                        NovelSnapConfig.defaultHeight = preset.height
                        refreshResSelection()
                    }
                }
                resPresetBtns.add(Triple(preset.width, preset.height, btn))
                row.addView(btn)
            }
            strategyCard.addView(row)
        }

        val customResRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = NovelSnapTheme.dp(ctx, 2)
                bottomMargin = d12
            }
        }
        val applyCustomResBtn = TextView(ctx).apply {
            text = "应用自定义"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            gravity = Gravity.CENTER
            setPadding(d12, d8, d12, d8)
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD_ELEVATED, 8, NovelSnapTheme.ROSE_GOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = d8 }
            setOnClickListener {
                val rawW = customWidthInput.text.toString().trim().toIntOrNull()
                val rawH = customHeightInput.text.toString().trim().toIntOrNull()
                if (rawW == null || rawH == null) {
                    toastOnUi("请输入有效的宽、高像素值")
                    return@setOnClickListener
                }
                val w = NovelSnapConfig.sanitizeDimension(rawW, NovelSnapConfig.defaultWidth)
                val h = NovelSnapConfig.sanitizeDimension(rawH, NovelSnapConfig.defaultHeight)
                NovelSnapConfig.defaultWidth = w
                NovelSnapConfig.defaultHeight = h
                refreshResSelection()
                toastOnUi("默认分辨率已设为 ${w}×${h}（已按 16 倍数对齐）")
            }
        }
        customResRow.addView(customWidthInput)
        customResRow.addView(TextView(ctx).apply {
            text = " × "
            textSize = 14f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
            setPadding(d6, 0, d6, 0)
        })
        customResRow.addView(customHeightInput)
        customResRow.addView(applyCustomResBtn)
        strategyCard.addView(customResRow)
        refreshResSelection()

        // Default weight
        val weightRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weightRow.addView(TextView(ctx).apply {
            text = "默认人脸 LoRA 权重"
            textSize = 12.5f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val weightVal = TextView(ctx).apply {
            text = String.format(Locale.US, "%.2f", NovelSnapConfig.defaultFaceWeight)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
        }
        weightRow.addView(weightVal)
        strategyCard.addView(weightRow)

        val seekBar = SeekBar(ctx).apply {
            max = 150
            progress = (NovelSnapConfig.defaultFaceWeight * 100).toInt().coerceIn(0, 150)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = NovelSnapTheme.dp(ctx, 4)
                bottomMargin = d6
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val w = (progress / 100f).coerceIn(0f, 1.5f)
                    NovelSnapConfig.defaultFaceWeight = w
                    weightVal.text = String.format(Locale.US, "%.2f", w)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        strategyCard.addView(seekBar)

        val quickChips = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        listOf(0.5f, 0.7f, 0.85f, 1.0f).forEachIndexed { idx, w ->
            quickChips.addView(TextView(ctx).apply {
                text = String.format(Locale.US, "%.2f", w)
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTextColor(NovelSnapTheme.TEXT_PRIMARY)
                setPadding(d8, d6, d8, d6)
                background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CHIP, 8, NovelSnapTheme.BORDER_SUBTLE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = d6
                }
                setOnClickListener {
                    NovelSnapConfig.defaultFaceWeight = w
                    seekBar.progress = (w * 100).toInt()
                    weightVal.text = String.format(Locale.US, "%.2f", w)
                }
            })
        }
        strategyCard.addView(quickChips)
        content.addView(strategyCard)

        // 4. Per-Book / Global Character Profile Card (LoRA + Aliases + Regex + Appearance Desc)
        val bindCard = makeCard("小说人设库（LoRA + 别名/正则 + 外貌描述）")
        bindCard.addView(TextView(ctx).apply {
            text = "划词配图时自动匹配主名、别名（如：田静 → 小静、静静）与可选正则，自动挂专属人脸 LoRA 并把发型/服装等外貌描述一起发给 LLM。"
            textSize = 11.5f
            setTextColor(NovelSnapTheme.TEXT_MUTED)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d12 }
        })

        if (currentBookUrl != NovelSnapConfig.GLOBAL_BOOK_KEY) {
            val scopeRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = d12 }
            }
            val bookTab = TextView(ctx)
            val globalTab = TextView(ctx)
            fun refreshScopeTabs() {
                bookTab.background = NovelSnapTheme.roundedBg(
                    ctx,
                    if (!showingGlobalScope) NovelSnapTheme.ROSE_GOLD_SOFT else NovelSnapTheme.BG_OBSIDIAN,
                    10,
                    if (!showingGlobalScope) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BORDER_SUBTLE,
                )
                bookTab.setTextColor(if (!showingGlobalScope) NovelSnapTheme.ROSE_GOLD_BRIGHT else NovelSnapTheme.TEXT_SECONDARY)
                globalTab.background = NovelSnapTheme.roundedBg(
                    ctx,
                    if (showingGlobalScope) NovelSnapTheme.ROSE_GOLD_SOFT else NovelSnapTheme.BG_OBSIDIAN,
                    10,
                    if (showingGlobalScope) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BORDER_SUBTLE,
                )
                globalTab.setTextColor(if (showingGlobalScope) NovelSnapTheme.ROSE_GOLD_BRIGHT else NovelSnapTheme.TEXT_SECONDARY)
                renderBindingsList()
            }
            bookTab.apply {
                text = "本书：《${currentBookName.take(10)}》"
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(d8, d8, d8, d8)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    showingGlobalScope = false
                    refreshScopeTabs()
                }
            }
            globalTab.apply {
                text = "全局通用人设"
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(d8, d8, d8, d8)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = d8
                }
                setOnClickListener {
                    showingGlobalScope = true
                    refreshScopeTabs()
                }
            }
            scopeRow.addView(bookTab)
            scopeRow.addView(globalTab)
            bindCard.addView(scopeRow)
            refreshScopeTabs()
        }

        bindingsContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
        }
        bindCard.addView(bindingsContainer)
        renderBindingsList()

        val addBindBtn = TextView(ctx).apply {
            text = "+ 添加小说人设（固定 LoRA / 别名 / 外貌描述）"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            gravity = Gravity.CENTER
            setPadding(d12, NovelSnapTheme.dp(ctx, 10), d12, NovelSnapTheme.dp(ctx, 10))
            background = NovelSnapTheme.roundedBg(
                ctx,
                NovelSnapTheme.BG_CARD_ELEVATED,
                10,
                NovelSnapTheme.ROSE_GOLD
            )
            setOnClickListener { showEditBindingDialog(existing = null) }
        }
        bindCard.addView(addBindBtn)
        content.addView(bindCard)

        // 5. Face Visual Gallery Card
        val galleryCard = makeCard("人脸 LoRA 图库（点击设为默认人脸）")
        defaultFaceHeader = TextView(ctx).apply {
            text = "当前默认：${NovelSnapConfig.formatFaceLabel(NovelSnapConfig.defaultFaceLora)}"
            textSize = 12f
            setTextColor(NovelSnapTheme.ROSE_GOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
        }
        galleryCard.addView(defaultFaceHeader)

        defaultFaceAdapter = NovelSnapFaceGridAdapter(
            scope = lifecycleScope,
            initialSelected = NovelSnapConfig.defaultFaceLora,
            includeSpecialOptions = true,
        ) { picked ->
            NovelSnapConfig.defaultFaceLora = picked.file
            defaultFaceHeader.text = "当前默认：${picked.label.ifBlank { NovelSnapConfig.formatFaceLabel(picked.file) }}"
            toastOnUi("默认人脸已切换为：${picked.label.ifBlank { NovelSnapConfig.formatFaceLabel(picked.file) }}")
        }

        val galleryRv = RecyclerView(ctx).apply {
            layoutManager = GridLayoutManager(ctx, 3)
            adapter = defaultFaceAdapter
            isNestedScrollingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        galleryCard.addView(galleryRv)
        content.addView(galleryCard)

        return outer
    }

    private fun renderModelsList(models: List<BaseModelItem>) {
        if (!::modelsContainer.isInitialized) return
        modelsContainer.removeAllViews()
        val ctx = this
        val d8 = NovelSnapTheme.dp(ctx, 8)
        val d10 = NovelSnapTheme.dp(ctx, 10)
        val d12 = NovelSnapTheme.dp(ctx, 12)
        val currentId = NovelSnapConfig.defaultModel
        modelCurrentView.text = "当前：${NovelSnapConfig.formatModelLabel(currentId)}"

        val entries = mutableListOf(
            BaseModelItem(id = "", label = "工作流默认底模（自动）", quant = "DEFAULT", isDefault = true)
        )
        entries.addAll(models)

        if (models.isEmpty()) {
            modelsContainer.addView(TextView(ctx).apply {
                text = "尚未获取到 ComfyUI 底模列表，请点击右上角「↻ 刷新底模」或先连接局域网网关。"
                textSize = 12f
                setTextColor(NovelSnapTheme.TEXT_MUTED)
                setPadding(d8, NovelSnapTheme.dp(ctx, 6), d8, NovelSnapTheme.dp(ctx, 6))
            })
            return
        }

        entries.forEach { m ->
            val active = m.id == currentId
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(d12, d10, d12, d10)
                background = NovelSnapTheme.roundedBg(
                    ctx,
                    fillColor = if (active) NovelSnapTheme.ROSE_GOLD_SOFT else NovelSnapTheme.BG_OBSIDIAN,
                    radiusDp = 10,
                    strokeColor = if (active) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BORDER_SUBTLE,
                    strokeDp = if (active) 2 else 1,
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = NovelSnapTheme.dp(ctx, 6) }
                setOnClickListener {
                    NovelSnapConfig.defaultModel = m.id
                    renderModelsList(models)
                    toastOnUi("底模已切换为：${m.label}")
                }
            }

            val labelTv = TextView(ctx).apply {
                text = if (active) "✓  ${m.label}" else m.label
                textSize = 12.5f
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) NovelSnapTheme.ROSE_GOLD_BRIGHT else NovelSnapTheme.TEXT_PRIMARY)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val quantBadge = TextView(ctx).apply {
                text = m.quant.ifBlank { "Krea2" }
                textSize = 10.5f
                setTextColor(if (active) NovelSnapTheme.BG_OBSIDIAN else NovelSnapTheme.TEXT_SECONDARY)
                setPadding(NovelSnapTheme.dp(ctx, 7), NovelSnapTheme.dp(ctx, 2), NovelSnapTheme.dp(ctx, 7), NovelSnapTheme.dp(ctx, 2))
                background = NovelSnapTheme.roundedBg(
                    ctx,
                    if (active) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BG_CHIP,
                    6
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = d8 }
            }
            row.addView(labelTv)
            row.addView(quantBadge)
            modelsContainer.addView(row)
        }
    }

    private fun renderBindingsList() {
        if (!::bindingsContainer.isInitialized) return
        bindingsContainer.removeAllViews()
        val ctx = this
        val d4 = NovelSnapTheme.dp(ctx, 4)
        val d8 = NovelSnapTheme.dp(ctx, 8)
        val d12 = NovelSnapTheme.dp(ctx, 12)
        val key = activeBindingKey()
        val list = NovelSnapConfig.getBindingsForBook(key)

        if (list.isEmpty()) {
            bindingsContainer.addView(TextView(ctx).apply {
                text = "暂无人设，点击下方按钮添加（如：田静 / 别名：小静、静静 / 固定人脸 LoRA + 发型服装描述）"
                textSize = 12f
                setTextColor(NovelSnapTheme.TEXT_MUTED)
                setPadding(d8, d8, d8, d8)
            })
            return
        }

        list.forEach { binding ->
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(d12, d8, d12, d8)
                background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_OBSIDIAN, 10, NovelSnapTheme.BORDER_SUBTLE)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = NovelSnapTheme.dp(ctx, 8) }
                setOnClickListener { showEditBindingDialog(existing = binding) }
            }

            // Header: Name + actions
            val topRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val nameTv = TextView(ctx).apply {
                text = binding.name
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val editBtn = TextView(ctx).apply {
                text = "编辑"
                textSize = 12f
                setTextColor(NovelSnapTheme.ROSE_GOLD)
                setPadding(d8, d4, d8, d4)
                setOnClickListener { showEditBindingDialog(existing = binding) }
            }
            val delBtn = TextView(ctx).apply {
                text = "删除"
                textSize = 12f
                setTextColor(NovelSnapTheme.DANGER)
                setPadding(d8, d4, d4, d4)
                setOnClickListener {
                    NovelSnapConfig.removeBinding(key, binding.name)
                    renderBindingsList()
                }
            }
            topRow.addView(nameTv)
            topRow.addView(editBtn)
            topRow.addView(delBtn)
            card.addView(topRow)

            // LoRA + weight
            card.addView(TextView(ctx).apply {
                text = "LoRA：${NovelSnapConfig.formatFaceLabel(binding.faceLora)} (×${String.format(Locale.US, "%.2f", binding.weight)})"
                textSize = 12f
                setTextColor(NovelSnapTheme.TEXT_PRIMARY)
                setPadding(0, NovelSnapTheme.dp(ctx, 2), 0, 0)
            })

            // Aliases & regex
            val aliases = binding.parsedAliases()
            val regex = binding.safeRegex()
            if (aliases.isNotEmpty() || regex.isNotEmpty()) {
                val matchParts = mutableListOf<String>()
                if (aliases.isNotEmpty()) matchParts.add("别名：${aliases.joinToString(" / ")}")
                if (regex.isNotEmpty()) matchParts.add("正则：$regex")
                card.addView(TextView(ctx).apply {
                    text = matchParts.joinToString("  ·  ")
                    textSize = 11.5f
                    setTextColor(NovelSnapTheme.TEXT_SECONDARY)
                    setPadding(0, NovelSnapTheme.dp(ctx, 2), 0, 0)
                })
            }

            // Description preview
            val desc = binding.safeDescription()
            if (desc.isNotEmpty()) {
                card.addView(TextView(ctx).apply {
                    text = "外貌：$desc"
                    textSize = 11.5f
                    setTextColor(NovelSnapTheme.TEXT_MUTED)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, NovelSnapTheme.dp(ctx, 3), 0, 0)
                })
            }

            bindingsContainer.addView(card)
        }
    }

    private fun showEditBindingDialog(existing: CharacterFaceBinding?) {
        val ctx = this
        val d6 = NovelSnapTheme.dp(ctx, 6)
        val d8 = NovelSnapTheme.dp(ctx, 8)
        val d12 = NovelSnapTheme.dp(ctx, 12)
        val d16 = NovelSnapTheme.dp(ctx, 16)

        var chosenFace = existing?.faceLora
            ?: NovelSnapClient.getCachedFaces().firstOrNull()?.file
            ?: NovelSnapConfig.FACE_RANDOM
        var chosenWeight = existing?.weight ?: 0.7f

        val dialogScroll = ScrollView(ctx).apply {
            setBackgroundColor(NovelSnapTheme.BG_OBSIDIAN)
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d16, d12, d16, d12)
        }
        dialogScroll.addView(box)

        fun styleEditText(et: EditText) {
            et.setHintTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_MUTED))
            et.setTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_PRIMARY))
            et.textSize = 13.5f
            et.setPadding(d12, NovelSnapTheme.dp(ctx, 10), d12, NovelSnapTheme.dp(ctx, 10))
            et.background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD, 10, NovelSnapTheme.BORDER_SUBTLE)
            et.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d10(ctx) }
        }

        box.addView(makeSubLabel("角色主名 *"))
        val nameInput = EditText(ctx).apply {
            setText(existing?.name.orEmpty())
            hint = "如：田静"
            setSingleLine(true)
        }.also { styleEditText(it) }
        box.addView(nameInput)

        box.addView(makeSubLabel("别名匹配（逗号 / 顿号分隔）"))
        val aliasesInput = EditText(ctx).apply {
            setText(existing?.safeAliases().orEmpty())
            hint = "如：小静, 静静, 静姐"
            setSingleLine(true)
        }.also { styleEditText(it) }
        box.addView(aliasesInput)

        box.addView(makeSubLabel("自定义正则（选填，留空自动按主名+别名匹配）"))
        val regexInput = EditText(ctx).apply {
            setText(existing?.safeRegex().orEmpty())
            hint = "如：(?:田)?小?静|静静"
            setSingleLine(true)
        }.also { styleEditText(it) }
        box.addView(regexInput)

        box.addView(makeSubLabel("人物外貌描述（发型、服装、身材、配饰等，将随正文发给 LLM）"))
        val descInput = EditText(ctx).apply {
            setText(existing?.safeDescription().orEmpty())
            hint = "如：黑长直空气刘海，戴细框金丝眼镜，常穿浅米色针织衫与黑色百褶短裙，身材娇小纤细"
            minLines = 3
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
        }.also { styleEditText(it) }
        box.addView(descInput)

        val weightText = TextView(ctx).apply {
            text = "专属 LoRA 权重：${String.format(Locale.US, "%.2f", chosenWeight)} · 已选：${NovelSnapConfig.formatFaceLabel(chosenFace)}"
            textSize = 12.5f
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = NovelSnapTheme.dp(ctx, 4) }
        }
        box.addView(weightText)

        val sb = SeekBar(ctx).apply {
            max = 150
            progress = (chosenWeight * 100).toInt().coerceIn(0, 150)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    chosenWeight = (progress / 100f).coerceIn(0f, 1.5f)
                    weightText.text = "专属 LoRA 权重：${String.format(Locale.US, "%.2f", chosenWeight)} · 已选：${NovelSnapConfig.formatFaceLabel(chosenFace)}"
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        box.addView(sb)

        val pickAdapter = NovelSnapFaceGridAdapter(
            scope = lifecycleScope,
            initialSelected = chosenFace,
            includeSpecialOptions = true,
        ) { picked ->
            chosenFace = picked.file
            weightText.text = "专属 LoRA 权重：${String.format(Locale.US, "%.2f", chosenWeight)} · 已选：${picked.label.ifBlank { NovelSnapConfig.formatFaceLabel(chosenFace) }}"
        }

        val rv = RecyclerView(ctx).apply {
            layoutManager = GridLayoutManager(ctx, 3)
            adapter = pickAdapter
            isNestedScrollingEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                NovelSnapTheme.dp(ctx, 260)
            ).apply { topMargin = d6 }
        }
        box.addView(rv)

        lifecycleScope.launch {
            NovelSnapClient.fetchFaces().onSuccess { pickAdapter.submitFaces(it) }
        }

        AlertDialog.Builder(ctx)
            .setTitle(if (existing == null) "添加小说人设" else "编辑人设：${existing.name}")
            .setView(dialogScroll)
            .setPositiveButton("保存人设") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isEmpty()) {
                    toastOnUi("请输入角色主名")
                    return@setPositiveButton
                }
                val regexVal = regexInput.text.toString().trim()
                if (regexVal.isNotEmpty() && runCatching { Regex(regexVal) }.isFailure) {
                    toastOnUi("自定义正则语法有误，已忽略正则仅保存主名与别名")
                }
                val safeRegex = if (regexVal.isNotEmpty() && runCatching { Regex(regexVal) }.isSuccess) regexVal else ""
                NovelSnapConfig.upsertBinding(
                    bookUrl = activeBindingKey(),
                    binding = CharacterFaceBinding(
                        name = name,
                        faceLora = chosenFace,
                        weight = chosenWeight,
                        aliases = aliasesInput.text.toString().trim(),
                        regexPattern = safeRegex,
                        description = descInput.text.toString().trim(),
                    ),
                    replaceOldName = existing?.name,
                )
                renderBindingsList()
                toastOnUi("已保存人设：$name")
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun d10(ctx: Context): Int = NovelSnapTheme.dp(ctx, 10)

    private fun syncModels(showToast: Boolean) {
        lifecycleScope.launch {
            NovelSnapClient.fetchModels(forceRefresh = true).onSuccess { models ->
                renderModelsList(models)
                if (showToast) toastOnUi("已获取 ${models.size} 个 Krea 2 底模")
            }.onFailure { err ->
                if (showToast) toastOnUi("获取底模失败：${err.localizedMessage}")
            }
        }
    }

    private fun syncGateway(silent: Boolean) {
        statusText.text = "正在连接 ${NovelSnapConfig.serverUrl} ..."
        statusText.setTextColor(NovelSnapTheme.TEXT_SECONDARY)
        lifecycleScope.launch {
            val healthRes = NovelSnapClient.checkHealth()
            healthRes.onSuccess { h ->
                val comfyStatus = if (h.comfyOk) "ComfyUI 正常" else "ComfyUI 未就绪"
                val llmTag = if (h.llmConfigured) "LLM 已启用" else "直出模式"
                statusText.text = "● 已连接 · $comfyStatus · $llmTag · 人脸库 ${h.faceCount} 张"
                statusText.setTextColor(NovelSnapTheme.SUCCESS)
                NovelSnapClient.fetchFaces(forceRefresh = true).onSuccess { faces ->
                    defaultFaceAdapter.submitFaces(faces)
                }
                NovelSnapClient.fetchModels(forceRefresh = true).onSuccess { models ->
                    renderModelsList(models)
                }
                if (!silent) toastOnUi("网关连接成功，已同步底模与人脸库")
            }.onFailure { err ->
                statusText.text = "● 连接失败：${err.localizedMessage ?: "请确认电脑已启动 NovelSnap 网关且在同一局域网"}"
                statusText.setTextColor(NovelSnapTheme.DANGER)
                if (!silent) toastOnUi("连接失败：${err.localizedMessage}")
            }
        }
    }

    private fun makeCard(title: String): LinearLayout {
        val ctx = this
        val d12 = NovelSnapTheme.dp(ctx, 12)
        val d16 = NovelSnapTheme.dp(ctx, 16)
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d16, d16, d16, d16)
            background = NovelSnapTheme.roundedBg(
                ctx,
                NovelSnapTheme.BG_CARD,
                16,
                NovelSnapTheme.BORDER_SUBTLE
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d12 }
            addView(TextView(ctx).apply {
                text = title
                textSize = 14.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = d12 }
            })
        }
    }

    private fun makeSubLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 12.5f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = NovelSnapTheme.dp(this@NovelSnapSettingsActivity, 6) }
        }
    }

    private fun makeSwitchRow(label: String, initial: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val ctx = this
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = NovelSnapTheme.dp(ctx, 10) }
            addView(TextView(ctx).apply {
                text = label
                textSize = 13.5f
                setTextColor(NovelSnapTheme.TEXT_PRIMARY)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Switch(ctx).apply {
                isChecked = initial
                setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
            })
        }
    }
}
