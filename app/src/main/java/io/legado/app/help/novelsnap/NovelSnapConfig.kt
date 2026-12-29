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
    val aliases: String? = "",
    val regexPattern: String? = "",
    val description: String? = "",
) {
    fun safeAliases(): String = aliases.orEmpty().trim()
    fun safeRegex(): String = regexPattern.orEmpty().trim()
    fun safeDescription(): String = description.orEmpty().trim()

    fun parsedAliases(): List<String> {
        val raw = safeAliases()
        if (raw.isEmpty()) return emptyList()
        return raw.split(',', '，', '、', ';', '；', '|', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(name.trim(), ignoreCase = true) }
            .distinct()
    }
}

data class CharacterMatchResult(
    val binding: CharacterFaceBinding,
    val matchedTerm: String,
    val matchIndex: Int,
)

data class ResolutionPreset(
    val label: String,
    val width: Int,
    val height: Int,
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
    const val SINGLE_TEMPLATE_ID = "standard"

    const val MIN_DIMENSION = 448
    const val MAX_DIMENSION = 2048
    const val DEFAULT_WIDTH = 1024
    const val DEFAULT_HEIGHT = 1024

    val RESOLUTION_PRESETS = listOf(
        ResolutionPreset("1024×1024 方图", 1024, 1024),
        ResolutionPreset("768×1024 竖图", 768, 1024),
        ResolutionPreset("832×1216 竖图", 832, 1216),
        ResolutionPreset("896×1152 竖图", 896, 1152),
        ResolutionPreset("1024×768 横图", 1024, 768),
        ResolutionPreset("1216×832 横图", 1216, 832),
    )

    val DEFAULT_TEMPLATES = listOf(
        TemplateOption(SINGLE_TEMPLATE_ID, "网关默认", "按电脑端网关自定义提示词执行"),
    )

    private const val PREFS_NAME = "novelsnap_prefs"
    private const val KEY_SERVER_URL = "server_url"
    private const val KEY_DEFAULT_MODEL = "default_model"
    private const val KEY_DEFAULT_PLAN = "default_plan"
    private const val KEY_DEFAULT_TEMPLATE = "default_template"
    private const val KEY_DEFAULT_FACE = "default_face_lora"
    private const val KEY_DEFAULT_WEIGHT = "default_face_weight"
    private const val KEY_DEFAULT_WIDTH = "default_width"
    private const val KEY_DEFAULT_HEIGHT = "default_height"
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

    fun sanitizeDimension(raw: Int, fallback: Int = DEFAULT_WIDTH): Int {
        val value = if (raw <= 0) fallback else raw
        val clamped = value.coerceIn(MIN_DIMENSION, MAX_DIMENSION)
        return ((clamped + 8) / 16) * 16
    }

    fun formatResolution(width: Int, height: Int): String {
        val w = sanitizeDimension(width, DEFAULT_WIDTH)
        val h = sanitizeDimension(height, DEFAULT_HEIGHT)
        return "${w}×${h}"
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
        get() = SINGLE_TEMPLATE_ID
        set(_) {
            prefs.edit().putString(KEY_DEFAULT_TEMPLATE, SINGLE_TEMPLATE_ID).apply()
        }

    var defaultWidth: Int
        get() = sanitizeDimension(prefs.getInt(KEY_DEFAULT_WIDTH, DEFAULT_WIDTH), DEFAULT_WIDTH)
        set(value) {
            prefs.edit().putInt(KEY_DEFAULT_WIDTH, sanitizeDimension(value, DEFAULT_WIDTH)).apply()
        }

    var defaultHeight: Int
        get() = sanitizeDimension(prefs.getInt(KEY_DEFAULT_HEIGHT, DEFAULT_HEIGHT), DEFAULT_HEIGHT)
        set(value) {
            prefs.edit().putInt(KEY_DEFAULT_HEIGHT, sanitizeDimension(value, DEFAULT_HEIGHT)).apply()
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
    fun upsertBinding(bookUrl: String, binding: CharacterFaceBinding, replaceOldName: String? = null) {
        val cleanName = binding.name.trim()
        if (cleanName.isEmpty()) return
        val all = getAllBindings()
        val list = all.getOrPut(bookUrl) { mutableListOf() }
        val normalized = CharacterFaceBinding(
            name = cleanName,
            faceLora = binding.faceLora.trim().ifEmpty { FACE_RANDOM },
            weight = binding.weight.coerceIn(0f, 1.5f),
            aliases = binding.safeAliases(),
            regexPattern = binding.safeRegex(),
            description = binding.safeDescription(),
        )
        val targetName = replaceOldName?.trim()?.takeIf { it.isNotEmpty() } ?: cleanName
        val idx = list.indexOfFirst { it.name.equals(targetName, ignoreCase = true) }
        if (idx >= 0) {
            list[idx] = normalized
            if (!targetName.equals(cleanName, ignoreCase = true)) {
                // Remove any duplicate with the new name except at idx
                var i = list.lastIndex
                while (i >= 0) {
                    if (i != idx && list[i].name.equals(cleanName, ignoreCase = true)) {
                        list.removeAt(i)
                    }
                    i--
                }
            }
        } else {
            val sameIdx = list.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
            if (sameIdx >= 0) {
                list[sameIdx] = normalized
            } else {
                list.add(normalized)
            }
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

    private fun findBestMatchForBinding(binding: CharacterFaceBinding, excerpt: String): CharacterMatchResult? {
        var bestTerm: String? = null
        var bestPos = Int.MAX_VALUE

        // 1. Optional custom regex match
        val regexStr = binding.safeRegex()
        if (regexStr.isNotEmpty()) {
            runCatching {
                val m = Regex(regexStr).find(excerpt)
                if (m != null && m.value.isNotEmpty()) {
                    bestTerm = m.value
                    bestPos = m.range.first
                }
            }
        }

        // 2. Exact full name + aliases (longest term preferred on ties, earliest appearance favored)
        val terms = buildList {
            if (binding.name.isNotBlank()) add(binding.name.trim())
            addAll(binding.parsedAliases())
        }.distinct().sortedByDescending { it.length }

        for (term in terms) {
            val pos = excerpt.indexOf(term)
            if (pos >= 0) {
                val better = bestTerm == null ||
                    pos < bestPos ||
                    (pos == bestPos && term.length > bestTerm.length)
                if (better) {
                    bestTerm = term
                    bestPos = pos
                }
            }
        }

        return bestTerm?.let { CharacterMatchResult(binding, it, bestPos) }
    }

    /**
     * Match all character profiles against the selected excerpt using:
     * 1) full name, 2) aliases (e.g. 田静 -> 小静, 静静), 3) optional custom regex.
     * Prioritizes current book profiles over global profiles, ordered by earliest & longest hit.
     */
    fun matchAllCharacterBindings(bookUrl: String, excerpt: String): List<CharacterMatchResult> {
        if (excerpt.isBlank()) return emptyList()
        val seenNames = HashSet<String>()
        val bookHits = mutableListOf<CharacterMatchResult>()
        val globalHits = mutableListOf<CharacterMatchResult>()

        for (binding in getBindingsForBook(bookUrl)) {
            val hit = findBestMatchForBinding(binding, excerpt)
            if (hit != null && seenNames.add(binding.name.lowercase())) {
                bookHits.add(hit)
            }
        }

        if (bookUrl != GLOBAL_BOOK_KEY) {
            for (binding in getBindingsForBook(GLOBAL_BOOK_KEY)) {
                if (seenNames.contains(binding.name.lowercase())) continue
                val hit = findBestMatchForBinding(binding, excerpt)
                if (hit != null && seenNames.add(binding.name.lowercase())) {
                    globalHits.add(hit)
                }
            }
        }

        val comparator = compareBy<CharacterMatchResult>({ it.matchIndex }, { -it.matchedTerm.length })
        bookHits.sortWith(comparator)
        globalHits.sortWith(comparator)
        return bookHits + globalHits
    }

    fun matchCharacterBinding(bookUrl: String, excerpt: String): CharacterFaceBinding? {
        return matchAllCharacterBindings(bookUrl, excerpt).firstOrNull()?.binding
    }

    fun buildCharacterDescriptionPayload(matches: List<CharacterMatchResult>): String {
        val lines = matches.mapNotNull { hit ->
            val b = hit.binding
            val desc = b.safeDescription()
            if (desc.isEmpty()) {
                null
            } else {
                val aliases = b.parsedAliases()
                val aliasSuffix = if (aliases.isNotEmpty()) "（别名：${aliases.joinToString("、")}）" else ""
                "- ${b.name}$aliasSuffix：$desc"
            }
        }
        return lines.joinToString("\n")
    }

    fun formatFaceLabel(faceLora: String): String {
        return when {
            faceLora.isBlank() || faceLora == FACE_RANDOM -> "随机人脸"
            faceLora == FACE_NONE -> "无 LoRA"
            else -> faceLora.removeSuffix(".safetensors")
        }
    }

    fun formatTemplateLabel(templateId: String): String {
        return DEFAULT_TEMPLATES.firstOrNull { it.id == templateId }?.label ?: "网关默认"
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
