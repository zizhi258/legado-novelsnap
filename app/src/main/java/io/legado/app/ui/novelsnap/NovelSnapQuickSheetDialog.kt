package io.legado.app.ui.novelsnap

import android.app.AlertDialog
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import io.legado.app.help.novelsnap.NovelSnapClient
import io.legado.app.help.novelsnap.NovelSnapConfig
import io.legado.app.help.novelsnap.NovelSnapManager
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Compact dark-rose-gold quick-config bottom sheet opened on long-press of「✦ 配图」
 * or from the inline lightbox「换脸重绘」button.
 * Supports base model selection, resolution preset/custom WxH, matched character descriptions,
 * face LoRA selection, and weight slider.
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
        private const val ARG_INIT_PLAN = "init_plan"
        private const val ARG_INIT_WIDTH = "init_width"
        private const val ARG_INIT_HEIGHT = "init_height"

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
            initialWidth: Int? = null,
            initialHeight: Int? = null,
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
                    if (!initialPlan.isNullOrBlank()) putString(ARG_INIT_PLAN, initialPlan)
                    if (initialWidth != null && initialWidth > 0) putInt(ARG_INIT_WIDTH, initialWidth)
                    if (initialHeight != null && initialHeight > 0) putInt(ARG_INIT_HEIGHT, initialHeight)
                }
            }
        }
    }

    private var selectedFace: String = NovelSnapConfig.defaultFaceLora
    private var selectedWeight: Float = NovelSnapConfig.defaultFaceWeight
    private var selectedPlan: String = NovelSnapConfig.defaultPlan
    private var selectedModel: String = NovelSnapConfig.defaultModel
    private var selectedWidth: Int = NovelSnapConfig.defaultWidth
    private var selectedHeight: Int = NovelSnapConfig.defaultHeight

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
                (dm.heightPixels * 0.85f).toInt().coerceAtLeast(NovelSnapTheme.dp(requireContext(), 440))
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

        val allMatches = NovelSnapConfig.matchAllCharacterBindings(bookUrl, excerpt)
        val primaryFaceMatch = allMatches.firstOrNull { hit ->
            val lora = hit.binding.faceLora.trim()
            lora.isNotEmpty() && lora != NovelSnapConfig.FACE_RANDOM
        } ?: allMatches.firstOrNull()

        selectedFace = args.getString(ARG_INIT_FACE)
            ?: primaryFaceMatch?.binding?.faceLora
            ?: NovelSnapConfig.defaultFaceLora
        selectedWeight = if (args.containsKey(ARG_INIT_WEIGHT)) {
            args.getFloat(ARG_INIT_WEIGHT)
        } else {
            primaryFaceMatch?.binding?.weight ?: NovelSnapConfig.defaultFaceWeight
        }.coerceIn(0f, 1.5f)
        selectedPlan = args.getString(ARG_INIT_PLAN) ?: NovelSnapConfig.defaultPlan
        selectedModel = NovelSnapConfig.defaultModel
        selectedWidth = NovelSnapConfig.sanitizeDimension(
            args.getInt(ARG_INIT_WIDTH, NovelSnapConfig.defaultWidth),
            NovelSnapConfig.defaultWidth
        )
        selectedHeight = NovelSnapConfig.sanitizeDimension(
            args.getInt(ARG_INIT_HEIGHT, NovelSnapConfig.defaultHeight),
            NovelSnapConfig.defaultHeight
        )
        val autoDesc = NovelSnapConfig.buildCharacterDescriptionPayload(allMatches)

        val d6 = NovelSnapTheme.dp(ctx, 6)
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
                bottomMargin = d8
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
            ).apply { bottomMargin = d8 }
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
            setPadding(d12, d6, d8, d6)
            setOnClickListener { dismiss() }
        }
        headerRow.addView(titleView)
        headerRow.addView(closeBtn)
        root.addView(headerRow)

        // Scrollable middle section so small screens never clip controls
        val scroll = NestedScrollView(ctx).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply { bottomMargin = d12 }
        }
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(body)
        root.addView(scroll)

        // Excerpt preview + matched characters badge
        val matchedSummary = allMatches.joinToString("、") { hit ->
            if (hit.matchedTerm == hit.binding.name) hit.binding.name
            else "${hit.binding.name}(${hit.matchedTerm})"
        }
        val excerptView = TextView(ctx).apply {
            text = if (matchedSummary.isNotEmpty()) {
                "已匹配人设【$matchedSummary】· ${excerpt.replace('\n', ' ')}"
            } else {
                excerpt.replace('\n', ' ')
            }
            textSize = 12f
            setTextColor(if (matchedSummary.isNotEmpty()) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.TEXT_SECONDARY)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(d12, d8, d12, d8)
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD, 10)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
        }
        body.addView(excerptView)

        // Character description override (forwarded to LLM alongside excerpt)
        val descInput = EditText(ctx).apply {
            setText(autoDesc)
            hint = "附带人物外貌/发型/服装描述（选填，将与正文一起发给 LLM）"
            setHintTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_MUTED))
            setTextColor(ColorStateList.valueOf(NovelSnapTheme.TEXT_PRIMARY))
            textSize = 12f
            minLines = 1
            maxLines = 3
            setPadding(d12, d8, d12, d8)
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD, 10, NovelSnapTheme.BORDER_SUBTLE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
        }
        body.addView(descInput)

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
        body.addView(modelRow)
        lifecycleScope.launch {
            NovelSnapClient.fetchModels().onSuccess { list ->
                if (list.isNotEmpty()) availableModels = list
            }
        }

        // Resolution selector row (preset chips + custom WxH dialog)
        val resLabelRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d6 }
        }
        val resValueTv = TextView(ctx).apply {
            text = "生图分辨率：${selectedWidth}×${selectedHeight}"
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val customResBtn = TextView(ctx).apply {
            text = "✎ 自定义宽×高"
            textSize = 11.5f
            setTextColor(NovelSnapTheme.TEXT_PRIMARY)
            setPadding(d8, NovelSnapTheme.dp(ctx, 4), d8, NovelSnapTheme.dp(ctx, 4))
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CHIP, 8, NovelSnapTheme.BORDER_SUBTLE)
        }
        resLabelRow.addView(resValueTv)
        resLabelRow.addView(customResBtn)
        body.addView(resLabelRow)

        val resButtons = mutableListOf<Triple<Int, Int, TextView>>()
        fun refreshResUi() {
            resValueTv.text = "生图分辨率：${selectedWidth}×${selectedHeight}"
            resButtons.forEach { (w, h, tv) ->
                val active = w == selectedWidth && h == selectedHeight
                tv.background = NovelSnapTheme.roundedBg(
                    ctx,
                    fillColor = if (active) NovelSnapTheme.ROSE_GOLD_SOFT else NovelSnapTheme.BG_CARD,
                    radiusDp = 8,
                    strokeColor = if (active) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BORDER_SUBTLE,
                )
                tv.setTextColor(if (active) NovelSnapTheme.ROSE_GOLD_BRIGHT else NovelSnapTheme.TEXT_SECONDARY)
            }
        }

        val quickPresets = listOf(
            Triple(1024, 1024, "1024×1024"),
            Triple(768, 1024, "768×1024"),
            Triple(832, 1216, "832×1216"),
            Triple(1024, 768, "1024×768"),
        )
        val resRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d8 }
        }
        quickPresets.forEachIndexed { idx, (w, h, label) ->
            val btn = TextView(ctx).apply {
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
                setPadding(NovelSnapTheme.dp(ctx, 4), NovelSnapTheme.dp(ctx, 7), NovelSnapTheme.dp(ctx, 4), NovelSnapTheme.dp(ctx, 7))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) leftMargin = d6
                }
                setOnClickListener {
                    selectedWidth = w
                    selectedHeight = h
                    refreshResUi()
                }
            }
            resButtons.add(Triple(w, h, btn))
            resRow.addView(btn)
        }
        body.addView(resRow)
        refreshResUi()

        customResBtn.setOnClickListener {
            showCustomResolutionDialog(ctx) { w, h ->
                selectedWidth = w
                selectedHeight = h
                refreshResUi()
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
            NovelSnapConfig.PLAN_FAST to "⚡ 极速版 (~7s)",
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
        body.addView(planRow)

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
        body.addView(weightHeader)

        val seekBar = SeekBar(ctx).apply {
            max = 150
            progress = (selectedWeight * 100).toInt().coerceIn(0, 150)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = NovelSnapTheme.dp(ctx, 4)
                bottomMargin = d6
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
        body.addView(seekBar)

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
                    if (idx > 0) leftMargin = d6
                }
                setOnClickListener {
                    selectedWeight = w
                    seekBar.progress = (w * 100).toInt()
                    weightValueText.text = String.format(Locale.US, "%.2f", w)
                }
            }
            chipRow.addView(chip)
        }
        body.addView(chipRow)

        // Face gallery header + RecyclerView (3 columns)
        val faceStatusView = TextView(ctx).apply {
            text = "选择人脸 LoRA（已选：${NovelSnapConfig.formatFaceLabel(selectedFace)}）"
            textSize = 12.5f
            setTextColor(NovelSnapTheme.TEXT_SECONDARY)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d6 }
        }
        body.addView(faceStatusView)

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
            isNestedScrollingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        body.addView(recyclerView)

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

        // Sticky Submit CTA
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
                    planOverride = selectedPlan,
                    modelOverride = selectedModel,
                    widthOverride = selectedWidth,
                    heightOverride = selectedHeight,
                    characterDescOverride = descInput.text.toString().trim(),
                    existingRecordId = existingRecordId,
                )
                dismiss()
            }
        }
        root.addView(submitBtn)

        return root
    }

    private fun showCustomResolutionDialog(ctx: android.content.Context, onApply: (Int, Int) -> Unit) {
        val d8 = NovelSnapTheme.dp(ctx, 8)
        val d12 = NovelSnapTheme.dp(ctx, 12)
        val d16 = NovelSnapTheme.dp(ctx, 16)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d16, d12, d16, d8)
        }
        val tip = TextView(ctx).apply {
            text = "范围 ${NovelSnapConfig.MIN_DIMENSION}~${NovelSnapConfig.MAX_DIMENSION}，自动按 16 的倍数对齐"
            textSize = 12f
            setTextColor(NovelSnapTheme.TEXT_MUTED)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d12 }
        }
        box.addView(tip)

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val wInput = EditText(ctx).apply {
            setText(selectedWidth.toString())
            hint = "宽"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val xTv = TextView(ctx).apply {
            text = " × "
            textSize = 16f
            setPadding(d8, 0, d8, 0)
        }
        val hInput = EditText(ctx).apply {
            setText(selectedHeight.toString())
            hint = "高"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(wInput)
        row.addView(xTv)
        row.addView(hInput)
        box.addView(row)

        AlertDialog.Builder(ctx)
            .setTitle("自定义生图分辨率")
            .setView(box)
            .setPositiveButton("确定") { _, _ ->
                val rawW = wInput.text.toString().trim().toIntOrNull()
                val rawH = hInput.text.toString().trim().toIntOrNull()
                if (rawW == null || rawH == null) {
                    ctx.toastOnUi("请输入有效的宽高数字")
                    return@setPositiveButton
                }
                val w = NovelSnapConfig.sanitizeDimension(rawW, selectedWidth)
                val h = NovelSnapConfig.sanitizeDimension(rawH, selectedHeight)
                onApply(w, h)
                ctx.toastOnUi("已设为 ${w}×${h}")
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
