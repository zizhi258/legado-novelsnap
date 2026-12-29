package io.legado.app.ui.novelsnap

import android.app.Dialog
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import io.legado.app.help.novelsnap.IllustrationRecord
import io.legado.app.help.novelsnap.NovelSnapClient
import io.legado.app.help.novelsnap.NovelSnapConfig
import io.legado.app.help.novelsnap.NovelSnapManager
import io.legado.app.help.novelsnap.NovelSnapStore
import io.legado.app.model.ReadBook
import io.legado.app.ui.widget.image.PhotoView
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Full-screen dark-rose-gold lightbox for NovelSnap inline illustrations:
 * pinch-to-zoom, history version switching, one-tap regenerate, face/weight picker,
 * save to gallery, and delete.
 */
class NovelSnapLightboxDialog : DialogFragment() {

    companion object {
        private const val ARG_SRC = "src"

        fun newInstance(src: String): NovelSnapLightboxDialog {
            return NovelSnapLightboxDialog().apply {
                arguments = Bundle().apply {
                    putString(ARG_SRC, src)
                }
            }
        }
    }

    private var record: IllustrationRecord? = null
    private lateinit var photoView: PhotoView
    private lateinit var metaView: TextView
    private lateinit var pagerRow: LinearLayout
    private lateinit var prevBtn: TextView
    private lateinit var pageIndicator: TextView
    private lateinit var nextBtn: TextView

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        return Dialog(requireContext(), android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.parseColor("#F20A0810")))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val ctx = requireContext()
        val src = arguments?.getString(ARG_SRC).orEmpty()
        record = NovelSnapStore.findRecordBySrc(src)

        val d8 = NovelSnapTheme.dp(ctx, 8)
        val d12 = NovelSnapTheme.dp(ctx, 12)
        val d16 = NovelSnapTheme.dp(ctx, 16)

        val root = FrameLayout(ctx).apply {
            setBackgroundColor(Color.parseColor("#F20A0810"))
        }

        // Pinch-zoomable PhotoView
        photoView = PhotoView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { dismiss() }
        }
        root.addView(photoView)

        // Top overlay bar
        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#B80D0B12"))
            setPadding(d16, NovelSnapTheme.dp(ctx, 36), d16, d12)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        }

        metaView = TextView(ctx).apply {
            textSize = 12.5f
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val closeBtn = TextView(ctx).apply {
            text = "✕"
            textSize = 18f
            setTextColor(NovelSnapTheme.TEXT_PRIMARY)
            setPadding(d12, d8, d8, d8)
            setOnClickListener { dismiss() }
        }
        topBar.addView(metaView)
        topBar.addView(closeBtn)
        root.addView(topBar)

        // Bottom panel (version switcher + 4 actions)
        val bottomPanel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#D90D0B12"))
            setPadding(d16, d12, d16, NovelSnapTheme.dp(ctx, 24))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        }

        pagerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = d12 }
        }

        prevBtn = TextView(ctx).apply {
            text = "◀ 上一张"
            textSize = 12.5f
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            setPadding(d12, NovelSnapTheme.dp(ctx, 6), d12, NovelSnapTheme.dp(ctx, 6))
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD, 10, NovelSnapTheme.BORDER_SUBTLE)
            setOnClickListener { stepVersion(-1) }
        }
        pageIndicator = TextView(ctx).apply {
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.TEXT_PRIMARY)
            setPadding(d16, 0, d16, 0)
        }
        nextBtn = TextView(ctx).apply {
            text = "下一张 ▶"
            textSize = 12.5f
            setTextColor(NovelSnapTheme.ROSE_GOLD_BRIGHT)
            setPadding(d12, NovelSnapTheme.dp(ctx, 6), d12, NovelSnapTheme.dp(ctx, 6))
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD, 10, NovelSnapTheme.BORDER_SUBTLE)
            setOnClickListener { stepVersion(1) }
        }
        pagerRow.addView(prevBtn)
        pagerRow.addView(pageIndicator)
        pagerRow.addView(nextBtn)
        bottomPanel.addView(pagerRow)

        // Action row
        val actionRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        fun makeActionBtn(label: String, accent: Boolean = false, danger: Boolean = false, onClick: () -> Unit): TextView {
            return TextView(ctx).apply {
                text = label
                textSize = 12.5f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(NovelSnapTheme.dp(ctx, 6), NovelSnapTheme.dp(ctx, 10), NovelSnapTheme.dp(ctx, 6), NovelSnapTheme.dp(ctx, 10))
                when {
                    accent -> {
                        background = NovelSnapTheme.roseGoldGradient(ctx, 12)
                        setTextColor(NovelSnapTheme.BG_OBSIDIAN)
                    }
                    danger -> {
                        background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD, 12, NovelSnapTheme.DANGER)
                        setTextColor(NovelSnapTheme.DANGER)
                    }
                    else -> {
                        background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD_ELEVATED, 12, NovelSnapTheme.BORDER_SUBTLE)
                        setTextColor(NovelSnapTheme.TEXT_PRIMARY)
                    }
                }
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = NovelSnapTheme.dp(ctx, 4)
                    rightMargin = NovelSnapTheme.dp(ctx, 4)
                }
                setOnClickListener { onClick() }
            }
        }

        actionRow.addView(makeActionBtn("✦ 再画一张", accent = true) {
            val rec = record ?: return@makeActionBtn
            val active = rec.activeVersion()
            NovelSnapManager.enqueue(
                bookUrl = rec.bookUrl,
                chapterIndex = rec.chapterIndex,
                paragraphAnchor = rec.paragraphAnchor,
                selectedExcerpt = rec.selectedExcerpt,
                faceLoraOverride = active?.faceLora,
                faceWeightOverride = active?.faceWeight,
                planOverride = active?.plan,
                widthOverride = active?.width?.takeIf { it > 0 },
                heightOverride = active?.height?.takeIf { it > 0 },
                existingRecordId = rec.id,
            )
            dismiss()
        })

        actionRow.addView(makeActionBtn("换脸重绘") {
            val rec = record ?: return@makeActionBtn
            val active = rec.activeVersion()
            val fm = parentFragmentManager
            dismiss()
            NovelSnapQuickSheetDialog.newInstance(
                bookUrl = rec.bookUrl,
                chapterIndex = rec.chapterIndex,
                paragraphAnchor = rec.paragraphAnchor,
                selectedExcerpt = rec.selectedExcerpt,
                existingRecordId = rec.id,
                initialFace = active?.faceLora,
                initialWeight = active?.faceWeight,
                initialPlan = active?.plan,
                initialWidth = active?.width?.takeIf { it > 0 },
                initialHeight = active?.height?.takeIf { it > 0 },
            ).show(fm, "NovelSnapQuickSheet")
        })

        actionRow.addView(makeActionBtn("保存相册") {
            val ver = record?.activeVersion() ?: return@makeActionBtn
            val file = NovelSnapStore.resolveImageFile(ver.src)
            lifecycleScope.launch {
                val res = NovelSnapClient.saveToGallery(
                    ctx,
                    file,
                    "YueduHui_${ver.id}.jpg"
                )
                res.onSuccess { path ->
                    ctx.toastOnUi("已保存到相册：$path")
                }.onFailure { err ->
                    ctx.toastOnUi("保存失败：${err.localizedMessage}")
                }
            }
        })

        actionRow.addView(makeActionBtn("删除", danger = true) {
            val rec = record ?: return@makeActionBtn
            val updated = NovelSnapStore.deleteVersion(rec.id, rec.activeIndex)
            ReadBook.refreshChapterForNovelSnap(rec.bookUrl, rec.chapterIndex)
            if (updated == null) {
                ctx.toastOnUi("已移除正文插图")
                dismiss()
            } else {
                record = updated
                ctx.toastOnUi("已删除当前版本，剩余 ${updated.versions.size} 张")
                renderCurrent(srcFallback = "")
            }
        })

        bottomPanel.addView(actionRow)
        root.addView(bottomPanel)

        renderCurrent(srcFallback = src)
        return root
    }

    private fun stepVersion(delta: Int) {
        val rec = record ?: return
        if (rec.versions.size <= 1) return
        val nextIdx = (rec.activeIndex + delta + rec.versions.size) % rec.versions.size
        val updated = NovelSnapStore.switchVersion(rec.id, nextIdx) ?: return
        record = updated
        renderCurrent(srcFallback = "")
        ReadBook.refreshChapterForNovelSnap(updated.bookUrl, updated.chapterIndex)
    }

    private fun renderCurrent(srcFallback: String) {
        val rec = record
        val active = rec?.activeVersion()
        val targetSrc = active?.src ?: srcFallback

        if (rec != null && active != null) {
            val parts = mutableListOf<String>()
            if (active.matchedCharacter.isNotBlank()) parts.add(active.matchedCharacter)
            parts.add("${NovelSnapConfig.formatFaceLabel(active.faceLora)} ×${String.format(Locale.US, "%.2f", active.faceWeight)}")
            if (active.width > 0 && active.height > 0) parts.add("${active.width}×${active.height}")
            parts.add(NovelSnapConfig.formatPlanLabel(active.plan))
            if (active.elapsed.isNotBlank() && active.elapsed != "?") parts.add("${active.elapsed}s")
            metaView.text = parts.joinToString(" · ")

            if (rec.versions.size > 1) {
                pagerRow.visibility = View.VISIBLE
                pageIndicator.text = "${rec.activeIndex + 1} / ${rec.versions.size}"
            } else {
                pagerRow.visibility = View.GONE
            }
        } else {
            metaView.text = "✦ 阅读 · 绘 插图预览"
            pagerRow.visibility = View.GONE
        }

        lifecycleScope.launch {
            val file = NovelSnapStore.resolveImageFile(targetSrc)
            val bmp = withContext(Dispatchers.IO) {
                if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
            }
            if (bmp != null) {
                photoView.setImageBitmap(bmp)
            }
        }
    }
}
