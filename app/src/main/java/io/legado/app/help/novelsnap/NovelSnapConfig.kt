package io.legado.app.help.novelsnap

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import splitties.init.appCtx

data class CharacterFaceBinding(
    val name: String,
    val faceLora: String,
    val weight: Float = 0.7f,
)

data class TemplateOption(
    val id: String,
    val label: String,
    val desc: String,
)

object NovelSnapConfig {

    const val GLOBAL_BOOK_KEY = "__global__"
    const val FACE_RANDOM = "random"
    const val FACE_NONE = "none"
    const val PLAN_FAST = "fast"
    const val PLAN_DETAIL = "detail"

    val DEFAULT_TEMPLATES = listOf(
        TemplateOption("standard", "标准精美", "18岁通透棚拍质感，清晰还原剧情穿搭与神态"),
        TemplateOption("cinematic", "电影光影", "电影级构图与细腻景深，适合氛围大场景"),
        TemplateOption("nsfw", "魅惑亲密", "保留情绪张力与精致质感，适合暧昧私密桥段"),
        TemplateOption("pov_allure", "POV 暧昧", "第一人称近距离视角，眼神直视与心跳氛围"),
    )

    private const val PREFS_NAME = "novelsnap_prefs"
    private const val KEY_SERVER_URL = "server_url"
    private const val KEY_DEFAULT_MODEL = "default_model"
    private const val KEY_DEFAULT_PLAN = "default_plan"
    private const val KEY_DEFAULT_TEMPLATE = "default_template"
    private const val KEY_DEFAULT_FACE = "default_face_lora"
    private const val KEY_DEFAULT_WEIGHT = "default_face_weight"
    private const val KEY_USE_LLM = "use_llm"
    private const val KEY_ENABLE_INLINE = "enable_inline_images"
    private const val KEY_BINDINGS_JSON = "character_bindings_json"

    private val gson = Gson()
    private val prefs: SharedPreferences by lazy {
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun sanitizeUrl(raw: String?): String {
        val cleaned = (raw ?: "")
            .trim()
            .replace(Regex("^[^a-zA-Z0-9]+"), "")
            .trim()
            .trimEnd('/')
        return cleaned.ifEmpty { "http://192.168.1.100:8765" }
    }

    var serverUrl: String
        get() = sanitizeUrl(prefs.getString(KEY_SERVER_URL, "http://192.168.1.100:8765"))
        set(value) {
            prefs.edit().putString(KEY_SERVER_URL, sanitizeUrl(value)).apply()
        }

    var defaultModel: String
        get() = prefs.getString(KEY_DEFAULT_MODEL, "")?.trim() ?: ""
        set(value) {
            prefs.edit().putString(KEY_DEFAULT_MODEL, value.trim()).apply()
        }

    var defaultPlan: String
        get() = prefs.getString(KEY_DEFAULT_PLAN, PLAN_DETAIL) ?: PLAN_DETAIL
        set(value) {
            prefs.edit().putString(KEY_DEFAULT_PLAN, value).apply()
        }

    var defaultTemplate: String
        get() = prefs.getString(KEY_DEFAULT_TEMPLATE, "standard") ?: "standard"
        set(value) {
            prefs.edit().putString(KEY_DEFAULT_TEMPLATE, value).apply()
        }

    var defaultFaceLora: String
        get() = prefs.getString(KEY_DEFAULT_FACE, FACE_RANDOM) ?: FACE_RANDOM
        set(value) {
            prefs.edit().putString(KEY_DEFAULT_FACE, value).apply()
        }

    var defaultFaceWeight: Float
        get() = prefs.getFloat(KEY_DEFAULT_WEIGHT, 0.7f).coerceIn(0f, 1.5f)
        set(value) {
            prefs.edit().putFloat(KEY_DEFAULT_WEIGHT, value.coerceIn(0f, 1.5f)).apply()
        }

    var useLlm: Boolean
        get() = prefs.getBoolean(KEY_USE_LLM, true)
        set(value) {
            prefs.edit().putBoolean(KEY_USE_LLM, value).apply()
        }

    var enableInlineImages: Boolean
        get() = prefs.getBoolean(KEY_ENABLE_INLINE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_ENABLE_INLINE, value).apply()
        }

    @Synchronized
    fun getAllBindings(): MutableMap<String, MutableList<CharacterFaceBinding>> {
        val raw = prefs.getString(KEY_BINDINGS_JSON, null) ?: return mutableMapOf()
        return runCatching {
            val type = object : TypeToken<MutableMap<String, MutableList<CharacterFaceBinding>>>() {}.type
            gson.fromJson<MutableMap<String, MutableList<CharacterFaceBinding>>>(raw, type)
                ?: mutableMapOf()
        }.getOrDefault(mutableMapOf())
    }

    @Synchronized
    private fun saveAllBindings(map: Map<String, List<CharacterFaceBinding>>) {
        prefs.edit().putString(KEY_BINDINGS_JSON, gson.toJson(map)).apply()
    }

    @Synchronized
    fun getBindingsForBook(bookUrl: String): List<CharacterFaceBinding> {
        return getAllBindings()[bookUrl]?.toList() ?: emptyList()
    }

    @Synchronized
    fun upsertBinding(bookUrl: String, binding: CharacterFaceBinding) {
        val cleanName = binding.name.trim()
        if (cleanName.isEmpty()) return
        val all = getAllBindings()
        val list = all.getOrPut(bookUrl) { mutableListOf() }
        val normalized = binding.copy(name = cleanName, weight = binding.weight.coerceIn(0f, 1.5f))
        val idx = list.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
        if (idx >= 0) {
            list[idx] = normalized
        } else {
            list.add(normalized)
        }
        saveAllBindings(all)
    }

    @Synchronized
    fun removeBinding(bookUrl: String, characterName: String) {
        val all = getAllBindings()
        val list = all[bookUrl] ?: return
        list.removeAll { it.name.equals(characterName, ignoreCase = true) }
        if (list.isEmpty()) {
            all.remove(bookUrl)
        }
        saveAllBindings(all)
    }

    /**
     * Auto-match character face binding from selected excerpt.
     * Prioritizes current book bindings (longest name first), then global bindings.
     */
    fun matchCharacterBinding(bookUrl: String, excerpt: String): CharacterFaceBinding? {
        if (excerpt.isBlank()) return null
        val bookBindings = getBindingsForBook(bookUrl)
            .sortedByDescending { it.name.length }
        bookBindings.firstOrNull { it.name.isNotBlank() && excerpt.contains(it.name) }
            ?.let { return it }

        if (bookUrl != GLOBAL_BOOK_KEY) {
            val globalBindings = getBindingsForBook(GLOBAL_BOOK_KEY)
                .sortedByDescending { it.name.length }
            globalBindings.firstOrNull { it.name.isNotBlank() && excerpt.contains(it.name) }
                ?.let { return it }
        }
        return null
    }

    fun formatFaceLabel(faceLora: String): String {
        return when {
            faceLora.isBlank() || faceLora == FACE_RANDOM -> "随机人脸"
            faceLora == FACE_NONE -> "无 LoRA"
            else -> faceLora.removeSuffix(".safetensors")
        }
    }

    fun formatTemplateLabel(templateId: String): String {
        return DEFAULT_TEMPLATES.firstOrNull { it.id == templateId }?.label ?: templateId
    }

    fun formatPlanLabel(plan: String): String {
        return if (plan == PLAN_FAST) "极速版" else "细节版"
    }

    fun formatModelLabel(modelId: String): String {
        val trimmed = modelId.trim()
        if (trimmed.isEmpty() || trimmed.equals("default", ignoreCase = true)) {
            return "工作流默认底模"
        }
        val base = trimmed.replace('\\', '/').substringAfterLast('/')
        var stem = base.substringBeforeLast('.')
        for (suffix in listOf("_int8_convrot", "-int8_convrot", "_int8", "_nvfp4", "-nvfp4")) {
            stem = stem.replace(suffix, "")
        }
        return stem.ifBlank { base }
    }
}
