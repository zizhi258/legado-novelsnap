package io.legado.app.ui.novelsnap

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import io.legado.app.help.novelsnap.FaceLoraItem
import io.legado.app.help.novelsnap.NovelSnapClient
import io.legado.app.help.novelsnap.NovelSnapConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object NovelSnapTheme {
    val BG_OBSIDIAN = Color.parseColor("#0D0B12")
    val BG_CARD = Color.parseColor("#181422")
    val BG_CARD_ELEVATED = Color.parseColor("#231D30")
    val BG_CHIP = Color.parseColor("#262033")
    val ROSE_GOLD = Color.parseColor("#E6A995")
    val ROSE_GOLD_BRIGHT = Color.parseColor("#F4C4B3")
    val ROSE_GOLD_SOFT = Color.parseColor("#38E6A995")
    val BORDER_SUBTLE = Color.parseColor("#353047")
    val TEXT_PRIMARY = Color.parseColor("#F5EFF7")
    val TEXT_SECONDARY = Color.parseColor("#B5AAC6")
    val TEXT_MUTED = Color.parseColor("#817794")
    val SUCCESS = Color.parseColor("#6EE7B7")
    val DANGER = Color.parseColor("#F87171")

    fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density + 0.5f).toInt()
    }

    fun roundedBg(
        context: Context,
        fillColor: Int,
        radiusDp: Int = 14,
        strokeColor: Int? = null,
        strokeDp: Int = 1,
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fillColor)
            if (strokeColor != null) {
                setStroke(dp(context, strokeDp), strokeColor)
            }
        }
    }

    fun roseGoldGradient(context: Context, radiusDp: Int = 14): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.parseColor("#D98C7A"), Color.parseColor("#EBB3A0"))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
        }
    }
}

class NovelSnapFaceGridAdapter(
    private val scope: CoroutineScope,
    initialSelected: String,
    private val includeSpecialOptions: Boolean = true,
    private val onSelect: (FaceLoraItem) -> Unit,
) : RecyclerView.Adapter<NovelSnapFaceGridAdapter.FaceVH>() {

    private val items = mutableListOf<FaceLoraItem>()
    private var selectedFile: String = initialSelected

    init {
        submitFaces(NovelSnapClient.getCachedFaces())
    }

    fun submitFaces(faces: List<FaceLoraItem>) {
        items.clear()
        if (includeSpecialOptions) {
            items.add(
                FaceLoraItem(
                    file = NovelSnapConfig.FACE_RANDOM,
                    label = "随机人脸",
                    tags = "每次随机抽 1 张",
                    defaultWeight = 0.7f,
                    previewUrl = "",
                )
            )
            items.add(
                FaceLoraItem(
                    file = NovelSnapConfig.FACE_NONE,
                    label = "无 LoRA",
                    tags = "仅用底模原生脸",
                    defaultWeight = 0f,
                    previewUrl = "",
                )
            )
        }
        items.addAll(faces)
        notifyDataSetChanged()
    }

    fun setSelected(file: String) {
        if (selectedFile == file) return
        selectedFile = file
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FaceVH {
        val ctx = parent.context
        val d4 = NovelSnapTheme.dp(ctx, 4)
        val d6 = NovelSnapTheme.dp(ctx, 6)
        val d8 = NovelSnapTheme.dp(ctx, 8)
        val imgHeight = NovelSnapTheme.dp(ctx, 118)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(d4, d4, d4, d4)
            }
            setPadding(d4, d4, d4, d6)
        }

        val imageBox = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                imgHeight
            )
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.BG_CARD_ELEVATED, 10)
            clipToOutline = true
        }

        val imageView = ImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }

        val placeholderText = TextView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            gravity = Gravity.CENTER
            textSize = 22f
            setTextColor(NovelSnapTheme.ROSE_GOLD)
        }

        val selectedBadge = TextView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                setMargins(0, d4, d4, 0)
            }
            text = "✓"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.BG_OBSIDIAN)
            setPadding(d6, NovelSnapTheme.dp(ctx, 1), d6, NovelSnapTheme.dp(ctx, 1))
            background = NovelSnapTheme.roundedBg(ctx, NovelSnapTheme.ROSE_GOLD, 8)
        }

        imageBox.addView(imageView)
        imageBox.addView(placeholderText)
        imageBox.addView(selectedBadge)

        val labelView = TextView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = d6
            }
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(NovelSnapTheme.TEXT_PRIMARY)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }

        val tagView = TextView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = NovelSnapTheme.dp(ctx, 2)
                leftMargin = d4
                rightMargin = d4
            }
            textSize = 10f
            setTextColor(NovelSnapTheme.TEXT_MUTED)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }

        root.addView(imageBox)
        root.addView(labelView)
        root.addView(tagView)
        return FaceVH(root, imageView, placeholderText, selectedBadge, labelView, tagView)
    }

    override fun onBindViewHolder(holder: FaceVH, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context
        val isSelected = item.file == selectedFile

        holder.root.background = NovelSnapTheme.roundedBg(
            ctx,
            fillColor = if (isSelected) NovelSnapTheme.BG_CARD_ELEVATED else NovelSnapTheme.BG_CARD,
            radiusDp = 12,
            strokeColor = if (isSelected) NovelSnapTheme.ROSE_GOLD else NovelSnapTheme.BORDER_SUBTLE,
            strokeDp = if (isSelected) 2 else 1,
        )
        holder.selectedBadge.visibility = if (isSelected) android.view.View.VISIBLE else android.view.View.GONE
        holder.labelView.text = item.label.ifBlank { NovelSnapConfig.formatFaceLabel(item.file) }
        holder.labelView.setTextColor(
            if (isSelected) NovelSnapTheme.ROSE_GOLD_BRIGHT else NovelSnapTheme.TEXT_PRIMARY
        )
        holder.tagView.text = item.tags.ifBlank { item.file.removeSuffix(".safetensors") }

        holder.loadJob?.cancel()
        holder.imageView.setImageBitmap(null)
        holder.boundUrl = item.previewUrl

        when {
            item.file == NovelSnapConfig.FACE_RANDOM -> {
                holder.placeholderText.text = "🎲"
                holder.placeholderText.visibility = android.view.View.VISIBLE
            }
            item.file == NovelSnapConfig.FACE_NONE -> {
                holder.placeholderText.text = "✦"
                holder.placeholderText.visibility = android.view.View.VISIBLE
            }
            item.previewUrl.isNotBlank() -> {
                holder.placeholderText.text = "…"
                holder.placeholderText.visibility = android.view.View.VISIBLE
                val targetUrl = item.previewUrl
                holder.loadJob = scope.launch {
                    val bmp = NovelSnapClient.loadPreviewBitmap(targetUrl)
                    withContext(Dispatchers.Main) {
                        if (holder.boundUrl == targetUrl && bmp != null && !bmp.isRecycled) {
                            holder.imageView.setImageBitmap(bmp)
                            holder.placeholderText.visibility = android.view.View.GONE
                        }
                    }
                }
            }
            else -> {
                holder.placeholderText.text = "☺"
                holder.placeholderText.visibility = android.view.View.VISIBLE
            }
        }

        holder.root.setOnClickListener {
            selectedFile = item.file
            notifyDataSetChanged()
            onSelect(item)
        }
    }

    class FaceVH(
        val root: LinearLayout,
        val imageView: ImageView,
        val placeholderText: TextView,
        val selectedBadge: TextView,
        val labelView: TextView,
        val tagView: TextView,
    ) : RecyclerView.ViewHolder(root) {
        var loadJob: Job? = null
        var boundUrl: String = ""
    }
}
