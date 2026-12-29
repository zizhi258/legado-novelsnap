package io.legado.app.help.novelsnap

import io.legado.app.constant.AppLog
import io.legado.app.model.ReadBook
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import splitties.init.appCtx
import java.util.concurrent.atomic.AtomicInteger

data class NovelSnapTask(
    val bookUrl: String,
    val chapterIndex: Int,
    val paragraphAnchor: String,
    val selectedExcerpt: String,
    val faceLora: String,
    val faceWeight: Float,
    val template: String,
    val plan: String,
    val unetModel: String = "",
    val width: Int = NovelSnapConfig.DEFAULT_WIDTH,
    val height: Int = NovelSnapConfig.DEFAULT_HEIGHT,
    val characterDesc: String = "",
    val matchedCharacter: String = "",
    val existingRecordId: String? = null,
)

data class NovelSnapQueueState(
    val activeCount: Int = 0,
    val currentStatus: String = "",
)

object NovelSnapManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val taskChannel = Channel<NovelSnapTask>(Channel.UNLIMITED)
    private val pendingCounter = AtomicInteger(0)

    private val _queueState = MutableStateFlow(NovelSnapQueueState())
    val queueState: StateFlow<NovelSnapQueueState> = _queueState.asStateFlow()

    init {
        scope.launch {
            for (task in taskChannel) {
                executeTask(task)
            }
        }
    }

    /**
     * Option B: Instant non-blocking enqueue.
     * Matches per-book & global character profiles by full name, aliases, and optional regex,
     * applying fixed face LoRA + weight and forwarding character appearance descriptions to LLM.
     */
    fun enqueue(
        bookUrl: String,
        chapterIndex: Int,
        paragraphAnchor: String,
        selectedExcerpt: String,
        faceLoraOverride: String? = null,
        faceWeightOverride: Float? = null,
        templateOverride: String? = null,
        planOverride: String? = null,
        modelOverride: String? = null,
        widthOverride: Int? = null,
        heightOverride: Int? = null,
        characterDescOverride: String? = null,
        existingRecordId: String? = null,
    ) {
        val excerpt = selectedExcerpt.trim()
        if (excerpt.isEmpty()) {
            appCtx.toastOnUi("未选中有效正文，无法配图")
            return
        }

        val allMatches = NovelSnapConfig.matchAllCharacterBindings(bookUrl, excerpt)
        val primaryFaceMatch = allMatches.firstOrNull { hit ->
            val lora = hit.binding.faceLora.trim()
            lora.isNotEmpty() && lora != NovelSnapConfig.FACE_RANDOM
        } ?: allMatches.firstOrNull()

        val faceLora = faceLoraOverride
            ?: primaryFaceMatch?.binding?.faceLora
            ?: NovelSnapConfig.defaultFaceLora
        val faceWeight = faceWeightOverride
            ?: primaryFaceMatch?.binding?.weight
            ?: NovelSnapConfig.defaultFaceWeight
        val template = templateOverride ?: NovelSnapConfig.SINGLE_TEMPLATE_ID
        val plan = planOverride ?: NovelSnapConfig.defaultPlan
        val unetModel = modelOverride ?: NovelSnapConfig.defaultModel
        val width = NovelSnapConfig.sanitizeDimension(
            widthOverride ?: NovelSnapConfig.defaultWidth,
            NovelSnapConfig.DEFAULT_WIDTH
        )
        val height = NovelSnapConfig.sanitizeDimension(
            heightOverride ?: NovelSnapConfig.defaultHeight,
            NovelSnapConfig.DEFAULT_HEIGHT
        )
        val autoDesc = NovelSnapConfig.buildCharacterDescriptionPayload(allMatches)
        val characterDesc = characterDescOverride?.trim() ?: autoDesc
        val matchedLabel = allMatches.joinToString("+") { it.binding.name }

        val task = NovelSnapTask(
            bookUrl = bookUrl,
            chapterIndex = chapterIndex,
            paragraphAnchor = paragraphAnchor.ifBlank { NovelSnapStore.normalizeAnchor(excerpt) },
            selectedExcerpt = excerpt,
            faceLora = faceLora,
            faceWeight = faceWeight,
            template = template,
            plan = plan,
            unetModel = unetModel,
            width = width,
            height = height,
            characterDesc = characterDesc,
            matchedCharacter = matchedLabel,
            existingRecordId = existingRecordId,
        )

        val count = pendingCounter.incrementAndGet()
        val faceTag = if (task.matchedCharacter.isNotEmpty()) {
            "${task.matchedCharacter}·${NovelSnapConfig.formatFaceLabel(task.faceLora)}"
        } else {
            NovelSnapConfig.formatFaceLabel(task.faceLora)
        }
        val sizeTag = "${task.width}×${task.height}"
        val statusText = "后台绘制中($count)：$faceTag"
        _queueState.value = NovelSnapQueueState(count, statusText)
        appCtx.toastOnUi("✦ 已加入后台配图（$faceTag · $sizeTag），可继续阅读")
        taskChannel.trySend(task)
    }

    private suspend fun executeTask(task: NovelSnapTask) {
        try {
            val res = NovelSnapClient.generate(
                GenerateRequest(
                    text = task.selectedExcerpt,
                    plan = task.plan,
                    template = task.template,
                    faceLora = task.faceLora,
                    faceWeight = task.faceWeight,
                    unetModel = task.unetModel,
                    width = task.width,
                    height = task.height,
                    characterDesc = task.characterDesc,
                    useLlm = NovelSnapConfig.useLlm,
                )
            )
            res.onSuccess { generated ->
                NovelSnapStore.saveGeneratedVersion(
                    bookUrl = task.bookUrl,
                    chapterIndex = task.chapterIndex,
                    paragraphAnchor = task.paragraphAnchor,
                    selectedExcerpt = task.selectedExcerpt,
                    jpegBytes = generated.jpegBytes,
                    faceLora = generated.faceLora,
                    faceWeight = task.faceWeight,
                    template = generated.template,
                    plan = task.plan,
                    seed = generated.seed,
                    elapsed = generated.elapsed,
                    matchedCharacter = task.matchedCharacter,
                    width = generated.width,
                    height = generated.height,
                    existingRecordId = task.existingRecordId,
                )
                withContext(Dispatchers.Main) {
                    ReadBook.refreshChapterForNovelSnap(task.bookUrl, task.chapterIndex)
                    val faceShort = NovelSnapConfig.formatFaceLabel(generated.faceLora)
                    appCtx.toastOnUi("✦ 插图已嵌入正文（$faceShort · ${generated.width}×${generated.height} · ${generated.elapsed}s）")
                }
            }.onFailure { err ->
                AppLog.put("NovelSnap 生成失败: ${err.localizedMessage}", err)
                withContext(Dispatchers.Main) {
                    appCtx.toastOnUi("✦ 配图失败：${err.localizedMessage ?: "无法连接局域网网关"}")
                }
            }
        } catch (t: Throwable) {
            AppLog.put("NovelSnap 任务异常: ${t.localizedMessage}", t)
            withContext(Dispatchers.Main) {
                appCtx.toastOnUi("✦ 配图异常：${t.localizedMessage ?: "未知错误"}")
            }
        } finally {
            val remaining = pendingCounter.decrementAndGet().coerceAtLeast(0)
            _queueState.value = if (remaining > 0) {
                NovelSnapQueueState(remaining, "后台绘制中($remaining)...")
            } else {
                NovelSnapQueueState(0, "")
            }
        }
    }
}
