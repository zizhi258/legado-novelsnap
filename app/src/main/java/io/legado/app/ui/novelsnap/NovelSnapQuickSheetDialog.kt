package io.legado.app.ui.novelsnap

import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.legado.app.help.novelsnap.NovelSnapClient
import io.legado.app.help.novelsnap.NovelSnapConfig
import io.legado.app.help.novelsnap.NovelSnapManager
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Compact dark-rose-gold quick-config bottom sheet opened on long-press of「✦ 配图」
 * or from the inline lightbox「换脸重绘」button.
 */
class NovelSnapQuickSheetDialog : DialogFragment() {

    companion object {
        private const val ARG_BOOK_URL = "book_url"
        private const val ARG_CHAPTER_INDEX = "chapter_index"
        private const val ARG_PARAGRAPH_ANCHOR = "paragraph_anchor"
        private const val ARG_EXCERPT = "excerpt"
        private const val ARG_EXISTING_RECORD_ID = "existing_record_id"
        private const val ARG_INIT_FACE = "init_face"
        private const val ARG_INIT_WEIGHT = "init_weight"
        private const val ARG_INIT_TEMPLATE = "init_template"
        private const val ARG_INIT_PLAN = "init_plan"

        fun newInstance(
            bookUrl: String,
            chapterIndex: Int,
            paragraphAnchor: String,
            selectedExcerpt: String,
            existingRecordId: String? = null,
            initialFace: String? = null,
            initialWeight: Float? = null,
            initialTemplate: String? = null,
            initialPlan: String? = null,
        ): NovelSnapQuickSheetDialog {
            return NovelSnapQuickSheetDialog().apply {
                arguments = Bundle().apply {
                    putString(ARG_BOOK_URL, bookUrl)
                    putInt(ARG_CHAPTER_INDEX, chapterIndex)
                    putString(ARG_PARAGRAPH_ANCHOR, paragraphAnchor)
                    putString(ARG_EXCERPT, selectedExcerpt)
                    if (!existingRecordId.isNullOrBlank()) putString(ARG_EXISTING_RECORD_ID, existingRecordId)
                    if (!initialFace.isNullOrBlank()) putString(ARG_INIT_FACE, initialFace)
                    if (initialWeight != null) putFloat(ARG_INIT_WEIGHT, initialWeight)
                    if (!initialTemplate.isNullOrBlank()) putString(ARG_INIT_TEMPLATE, initialTemplate)
                    if (!initialPlan.isNullOrBlank()) putString(ARG_INIT_PLAN, initialPlan)
                }
            }
        }
    }

    private var selectedFace: String = NovelSnapConfig.defaultFaceLora
    private var selectedWeight: Float = NovelSnapConfig.defaultFaceWeight
    private var selectedTemplate: String = NovelSnapConfig.defaultTemplate
    private var selectedPlan: String = NovelSnapConfig.defaultPlan
    private var selectedModel: String = NovelSnapConfig.defaultModel

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        return Dialog(requireContext()).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCanceledOnTouchOutside(true)
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            val dm = resources.displayMetrics
            setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (dm.heightPixels * 0.80f).toInt().coerceAtLeast(NovelSnapTheme.dp(requireContext(), 420))
            )
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val ctx = requireContext()
        val args = requireArguments()
        val bookUrl = args.getString(ARG_BOOK_URL).orEmpty()
        val chapterIndex = args.getInt(ARG_CHAPTER_INDEX, 0)
        val paragraphAnchor = args.getString(ARG_PARAGRAPH_ANCHOR).orEmpty()
        val excerpt = args.getString(ARG_EXCERPT).orEmpty()
        val existingRecordId = args.getString(ARG_EXISTING_RECORD_ID)

        val matchedBinding = NovelSnapConfig.matchCharacterBinding(bookUrl, excerpt)
        selectedFace = args.getString(ARG_INIT_FACE)
            ?: matchedBinding?.faceLora
            ?: NovelSnapConfig.defaultFaceLora
        selectedWeight = if (args.containsKey(ARG_INIT_WEIGHT)) {
            args.getFloat(ARG_INIT_WEIGHT)
        } else {
            matchedBinding?.weight ?: NovelSnapConfig.defaultFaceWeight
        }.coerceIn(0f, 1.5f)
        selectedTemplate = args.getString(ARG_INIT_TEMPLATE) ?: NovelSnapConfig.defaultTemplate
        selectedPlan = args.getString(ARG_INIT_PLAN) ?: NovelSnapConfig.defaultPlan
        selectedModel = NovelSnapConfig.defaultModel

        val d8 = NovelSnapTheme.dp(ctx, 8)
        val d12 = NovelSnapTheme.dp(ctx, 12)
        val d16 = NovelSnapTheme.dp(ctx, 16)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = NovelSnapTheme.roundedBg(
                ctx,
                fillColor = NovelSnapTheme.BG_OBSIDIAN,
                radiusDp = 22,
                strokeColor = NovelSnapTheme.BORDER_SUBTLE,
                strokeDp = 1,
            )
            setPadding(d16, d12, d16, d16)
        }

        // Top handle
        val handle = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                NovelSnapTheme.dp(ctx, 40),
                NovelSnapTheme.dp(ctx, 4)
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = d12
            }
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BORDER_SUBTLE, 4)
        }
        root.addView(handle)

        // Header row
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val titleView = TextView(ctx).apply {
            text = if (existingRecordId != null) "✦ 换脸 / 调参重绘" else "✦ 阅读 · 绘 — 参数速选"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(ctx).apply {
            text = "✕"
            textSize = 16f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
            setPadding(d12, d8, d8, d8)
            setOnClickListener { dismiss() }
        }
        headerRow.addView(titleView)
        headerRow.addView(closeBtn)
        root.addView(headerRow)

        // Excerpt preview + matched character badge
        val excerptView = TextView(ctx).apply {
            text = if (matchedBinding != null) {
                "已自动匹配角色【${matchedBinding.name}】· ${excerpt.replace('\n', ' ')}"
            } else {
                excerpt.replace('\n', ' ')
            }
            textSize = 12f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(d12, d8, d12, d8)
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD, 10)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = d8
                bottomMargin = d12
            }
        }
        root.addView(excerptView)

        // Base Model quick selector row
        var availableModels = NovelSnapClient.getCachedModels()
        val modelRow = TextView(ctx).apply {
            text = "底模：${NovelSnapConfig.formatModelLabel(selectedModel)}  ▾"
            textSize = 12f
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(d12, d8, d12, d8)
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD, 10, NovelSnapTheme.BORDER_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
            setOnClickListener {
                val labels = mutableListOf("工作流默认底模（自动）")
                val ids = mutableListOf("")
                availableModels.forEach { m ->
                    labels.add("${m.label} [${m.quant}]")
                    ids.add(m.id)
                }
                val checkedIdx = ids.indexOf(selectedModel).coerceAtLeast(0)
                AlertDialog.Builder(ctx)
                    .setTitle("选择 Krea 2 底模")
                    .setSingleChoiceItems(labels.toTypedArray(), checkedIdx) { dlg, which ->
                        selectedModel = ids[which]
                        text = "底模：${NovelSnapConfig.formatModelLabel(selectedModel)}  ▾"
                        dlg.dismiss()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
        root.addView(modelRow)
        lifecycleScope.launch {
            NovelSnapClient.fetchModels().onSuccess { list ->
                if (list.isNotEmpty()) availableModels = list
            }
        }

        // Plan row (Fast vs Detail)
        val planRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
        }
        val planButtons = mutableListOf<Pair<String, TextView>>()
        fun refreshPlanButtons() {
            planButtons.forEach { (id, tv) ->
                val active = id == selectedPlan
                tv.background = NovelSnapTheme.roundedBg(
                    ctx,
                    fillColor = if (active) NovelSnapTheme.ROSE_GOLD_SOFT else NovelSnapTheme.BG_CARD,
                    radiusDp = 10,
                    strokeColor = if (active) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BORDER_SUBTLE,
                )
                tv.setTextColor(if (active) NovelSnapTheme.ROSE_GOLD_BRIGHT else NovelSnapTheme.TEXT_SECONDARY)
            }
        }
        listOf(
            NovelSnapConfig.PLAN_DETAIL to "✦ 细节双采 (~14s)",
            NovelSnapConfig.PLAN_FAST to "⚡ 极速 VSR (~7s)",
        ).forEachIndexed { idx, (planId, label) ->
            val btn = TextView(ctx).apply {
                text = label
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(d8, d8, d8, d8)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = d8
                }
                setOnClickListener {
                    selectedPlan = planId
                    refreshPlanButtons()
                }
            }
            planButtons.add(planId to btn)
            planRow.addView(btn)
        }
        refreshPlanButtons()
        root.addView(planRow)

        // 4 Krea 2 Template pills
        val tplRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d12 }
        }
        val tplButtons = mutableListOf<Pair<String, TextView>>()
        fun refreshTplButtons() {
            tplButtons.forEach { (id, tv) ->
                val active = id == selectedTemplate
                tv.background = NovelSnapTheme.roundedBg(
                    ctx,
                    fillColor = if (active) NovelSnapTheme.ROSE_GOLD_SOFT else NovelSnapTheme.BG_CARD,
                    radiusDp = 10,
                    strokeColor = if (active) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BORDER_SUBTLE,
                )
                tv.setTextColor(if (active) NovelSnapTheme.ROSE_GOLD_BRIGHT else NovelSnapTheme.TEXT_SECONDARY)
            }
        }
        NovelSnapConfig.DEFAULT_TEMPLATES.forEachIndexed { idx, tpl ->
            val btn = TextView(ctx).apply {
                text = tpl.label
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(NovelSnapTheme.dp(ctx, 4), d8, NovelSnapTheme.dp(ctx, 4), d8)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = NovelSnapTheme.dp(ctx, 6)
                }
                setOnClickListener {
                    selectedTemplate = tpl.id
                    refreshTplButtons()
                }
            }
            tplButtons.add(tpl.id to btn)
            tplRow.addView(btn)
        }
        refreshTplButtons()
        root.addView(tplRow)

        // Weight slider + quick chips
        val weightHeader = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val weightLabel = TextView(ctx).apply {
            text = "人脸权重"
            textSize = 12.5f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val weightValueText = TextView(ctx).apply {
            text = String.format(Locale.US, "%.2f", selectedWeight)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
        }
        weightHeader.addView(weightLabel)
        weightHeader.addView(weightValueText)
        root.addView(weightHeader)

        val seekBar = SeekBar(ctx).apply {
            max = 150
            progress = (selectedWeight * 100).toInt().coerceIn(0, 150)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = NovelSnapTheme.dp(ctx, 4)
                bottomMargin = NovelSnapTheme.dp(ctx, 6)
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    selectedWeight = (progress / 100f).coerceIn(0f, 1.5f)
                    weightValueText.text = String.format(Locale.US, "%.2f", selectedWeight)
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(seekBar)

        val chipRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d12 }
        }
        listOf(0.5f, 0.7f, 0.85f, 1.0f).forEachIndexed { idx, w ->
            val chip = TextView(ctx).apply {
                text = String.format(Locale.US, "%.2f", w)
                textSize = 11.5f
                gravity = Gravity.CENTER
                setTextColor(NovelSnapTheme.TEXT_PRIMARY)
                setPadding(d8, NovelSnapTheme.dp(ctx, 5), d8, NovelSnapTheme.dp(ctx, 5))
                background = NovelSnapTheme.roundedBg(
                    ctx,
                    NovelSnapTheme.BG_CHIP,
                    8,
                    NovelSnapTheme.BORDER_SUBTLE
                )
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = NovelSnapTheme.dp(ctx, 6)
                }
                setOnClickListener {
                    selectedWeight = w
                    seekBar.progress = (w * 100).toInt()
                    weightValueText.text = String.format(Locale.US, "%.2f", w)
                }
            }
            chipRow.addView(chip)
        }
        root.addView(chipRow)

        // Face gallery header + RecyclerView (3 columns)
        val faceStatusView = TextView(ctx).apply {
            text = "选择人脸 LoRA（已选：${NovelSnapConfig.formatFaceLabel(selectedFace)}）"
            textSize = 12.5f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = NovelSnapTheme.dp(ctx, 6) }
        }
        root.addView(faceStatusView)

        val faceAdapter = NovelSnapFaceGridAdapter(
            scope = lifecycleScope,
            initialSelected = selectedFace,
            includeSpecialOptions = true,
        ) { picked ->
            selectedFace = picked.file
            faceStatusView.text = "选择人脸 LoRA（已选：${picked.label.ifBlank { NovelSnapConfig.formatFaceLabel(picked.file) }}）"
        }

        val recyclerView = RecyclerView(ctx).apply {
            layoutManager = GridLayoutManager(ctx, 3)
            adapter = faceAdapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { bottomMargin = d12 }
        }
        root.addView(recyclerView)

        // Load 27 faces from LAN gateway
        lifecycleScope.launch {
            NovelSnapClient.fetchFaces().onSuccess { faces ->
                faceAdapter.submitFaces(faces)
                if (faces.isNotEmpty()) {
                    faceStatusView.text = "人脸 LoRA 库 (${faces.size} 张) · 已选：${NovelSnapConfig.formatFaceLabel(selectedFace)}"
                }
            }.onFailure {
                if (NovelSnapClient.getCachedFaces().isEmpty()) {
                    faceStatusView.text = "人脸库未同步（请先在「我的 → AI 插图设置」配置局域网网关）"
                }
            }
        }

        // Submit CTA
        val submitBtn = TextView(ctx).apply {
            text = "✦ 开始后台绘制（不打断阅读）"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.BG_OBSIDIAN)
            gravity = Gravity.CENTER
            setPadding(d16, d12, d16, d12)
            background = NovelSnapTheme.roseGoldGradient(ctx, 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                NovelSnapManager.enqueue(
                    bookUrl = bookUrl,
                    chapterIndex = chapterIndex,
                    paragraphAnchor = paragraphAnchor,
                    selectedExcerpt = excerpt,
                    faceLoraOverride = selectedFace,
                    faceWeightOverride = selectedWeight,
                    templateOverride = selectedTemplate,
                    planOverride = selectedPlan,
                    modelOverride = selectedModel,
                    existingRecordId = existingRecordId,
                )
                dismiss()
            }
        }
        root.addView(submitBtn)

        return root
    }
}
