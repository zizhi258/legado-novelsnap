package io.legado.app.help.novelsnap

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.collection.LruCache
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class HealthInfo(
    val ok: Boolean = false,
    @SerializedName("comfy_ok") val comfyOk: Boolean = false,
    @SerializedName("face_count") val faceCount: Int = 0,
    @SerializedName("llm_configured") val llmConfigured: Boolean = false,
    val error: String? = null,
)

data class FaceLoraItem(
    val file: String = "",
    val label: String = "",
    val tags: String = "",
    @SerializedName("default_weight") val defaultWeight: Float = 0.7f,
    @SerializedName("preview_url") val previewUrl: String = "",
)

data class FacesResponse(
    val faces: List<FaceLoraItem> = emptyList(),
)

data class BaseModelItem(
    val id: String = "",
    val label: String = "",
    val quant: String = "",
    @SerializedName("is_default") val isDefault: Boolean = false,
)

data class ModelsResponse(
    val models: List<BaseModelItem> = emptyList(),
    @SerializedName("default_model") val defaultModel: String = "",
)

data class GenerateRequest(
    val text: String,
    val plan: String,
    val template: String,
    val faceLora: String,
    val faceWeight: Float,
    val unetModel: String = "",
    val width: Int = NovelSnapConfig.DEFAULT_WIDTH,
    val height: Int = NovelSnapConfig.DEFAULT_HEIGHT,
    val characterDesc: String = "",
    val useLlm: Boolean = true,
    val seed: Long? = null,
)

data class GenerateResult(
    val jpegBytes: ByteArray,
    val elapsed: String,
    val seed: Long,
    val faceLora: String,
    val template: String,
    val width: Int = NovelSnapConfig.DEFAULT_WIDTH,
    val height: Int = NovelSnapConfig.DEFAULT_HEIGHT,
)

object NovelSnapClient {

    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val previewCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    @Volatile
    private var cachedFaces: List<FaceLoraItem> = emptyList()

    @Volatile
    private var cachedModels: List<BaseModelItem> = emptyList()

    fun getCachedFaces(): List<FaceLoraItem> = cachedFaces

    fun getCachedModels(): List<BaseModelItem> = cachedModels

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = NovelSnapConfig.sanitizeUrl(raw)
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    suspend fun checkHealth(baseUrl: String = NovelSnapConfig.serverUrl): Result<HealthInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "${normalizeBaseUrl(baseUrl)}/api/health"
                val req = Request.Builder().url(url).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("HTTP ${resp.code}: ${bodyStr.take(120)}")
                    }
                    gson.fromJson(bodyStr, HealthInfo::class.java)
                        ?: error("无效的健康检查响应")
                }
            }
        }

    suspend fun fetchFaces(
        baseUrl: String = NovelSnapConfig.serverUrl,
        forceRefresh: Boolean = false,
    ): Result<List<FaceLoraItem>> = withContext(Dispatchers.IO) {
        if (!forceRefresh && cachedFaces.isNotEmpty()) {
            return@withContext Result.success(cachedFaces)
        }
        runCatching {
            val url = "${normalizeBaseUrl(baseUrl)}/api/faces"
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}: ${bodyStr.take(120)}")
                }
                val parsed = gson.fromJson(bodyStr, FacesResponse::class.java)
                val list = parsed?.faces ?: emptyList()
                if (list.isNotEmpty()) {
                    cachedFaces = list
                }
                list
            }
        }
    }

    suspend fun fetchModels(
        baseUrl: String = NovelSnapConfig.serverUrl,
        forceRefresh: Boolean = false,
    ): Result<List<BaseModelItem>> = withContext(Dispatchers.IO) {
        if (!forceRefresh && cachedModels.isNotEmpty()) {
            return@withContext Result.success(cachedModels)
        }
        runCatching {
            val url = "${normalizeBaseUrl(baseUrl)}/api/models"
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}: ${bodyStr.take(120)}")
                }
                val parsed = gson.fromJson(bodyStr, ModelsResponse::class.java)
                val list = parsed?.models ?: emptyList()
                if (list.isNotEmpty()) {
                    cachedModels = list
                }
                list
            }
        }
    }

    suspend fun loadPreviewBitmap(
        previewPath: String,
        baseUrl: String = NovelSnapConfig.serverUrl,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (previewPath.isBlank()) return@withContext null
        val fullUrl = if (previewPath.startsWith("http://") || previewPath.startsWith("https://")) {
            previewPath
        } else {
            "${normalizeBaseUrl(baseUrl)}/${previewPath.trimStart('/')}"
        }
        previewCache.get(fullUrl)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        runCatching {
            val req = Request.Builder().url(fullUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val bytes = resp.body?.bytes() ?: return@runCatching null
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                val maxSide = maxOf(opts.outWidth, opts.outHeight)
                val sample = if (maxSide > 360) (maxSide / 240).coerceAtLeast(1) else 1
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                if (bmp != null) {
                    previewCache.put(fullUrl, bmp)
                }
                bmp
            }
        }.getOrNull()
    }

    suspend fun generate(
        request: GenerateRequest,
        baseUrl: String = NovelSnapConfig.serverUrl,
    ): Result<GenerateResult> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "${normalizeBaseUrl(baseUrl)}/api/generate"
            val payload = JSONObject().apply {
                put("text", request.text)
                put("plan", request.plan)
                put("template", request.template)
                put("face_lora", request.faceLora)
                put("face_weight", request.faceWeight.toDouble())
                put("width", NovelSnapConfig.sanitizeDimension(request.width, NovelSnapConfig.DEFAULT_WIDTH))
                put("height", NovelSnapConfig.sanitizeDimension(request.height, NovelSnapConfig.DEFAULT_HEIGHT))
                put("use_llm", request.useLlm)
                if (request.unetModel.isNotBlank()) {
                    put("unet_model", request.unetModel)
                }
                if (request.characterDesc.isNotBlank()) {
                    put("character_desc", request.characterDesc.trim())
                }
                if (request.seed != null) {
                    put("seed", request.seed)
                }
            }
            val body = payload.toString().toRequestBody(jsonMediaType)
            val httpReq = Request.Builder().url(url).post(body).build()
            httpClient.newCall(httpReq).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                if (!resp.isSuccessful) {
                    val errMsg = bytes.toString(Charsets.UTF_8).take(180)
                    error("网关报错 HTTP ${resp.code}: $errMsg")
                }
                if (bytes.size < 1024) {
                    error("返回图片数据异常 (${bytes.size} bytes)")
                }
                val elapsed = resp.header("X-NovelSnap-Elapsed").orEmpty().ifBlank { "?" }
                val seed = resp.header("X-NovelSnap-Seed")?.toLongOrNull() ?: 0L
                val actualFace = resp.header("X-NovelSnap-FaceLora")
                    ?.takeIf { it.isNotBlank() } ?: request.faceLora
                val actualTemplate = resp.header("X-NovelSnap-Template")
                    ?.takeIf { it.isNotBlank() } ?: request.template
                val sizeHeader = resp.header("X-NovelSnap-Size").orEmpty()
                val sizeParts = sizeHeader.lowercase().split("x")
                val actualW = sizeParts.getOrNull(0)?.toIntOrNull() ?: request.width
                val actualH = sizeParts.getOrNull(1)?.toIntOrNull() ?: request.height
                GenerateResult(
                    jpegBytes = bytes,
                    elapsed = elapsed,
                    seed = seed,
                    faceLora = actualFace,
                    template = actualTemplate,
                    width = actualW,
                    height = actualH,
                )
            }
        }
    }

    suspend fun saveToGallery(context: Context, imageFile: File, displayName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!imageFile.exists()) error("图片文件不存在")
                val safeName = if (displayName.endsWith(".jpg", true)) displayName else "$displayName.jpg"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            "${Environment.DIRECTORY_PICTURES}/YueduHui"
                        )
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("无法创建相册文件")
                    resolver.openOutputStream(uri)?.use { out ->
                        imageFile.inputStream().use { input -> input.copyTo(out) }
                    } ?: error("无法写入相册")
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Pictures/YueduHui/$safeName"
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "YueduHui"
                    ).apply { mkdirs() }
                    val dest = File(dir, safeName)
                    FileOutputStream(dest).use { out ->
                        imageFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    dest.absolutePath
                }
            }
        }
}
