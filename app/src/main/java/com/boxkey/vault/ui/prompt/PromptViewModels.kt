package com.boxkey.vault.ui.prompt

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.boxkey.vault.data.GroupRepository
import com.boxkey.vault.data.PromptRepository
import com.boxkey.vault.data.TagRepository
import com.boxkey.vault.data.db.GroupScope
import com.boxkey.vault.data.db.PromptEntry
import com.boxkey.vault.data.db.PromptType
import com.boxkey.vault.data.db.VaultGroup
import com.boxkey.vault.vault.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update as flowUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/** 提示词行（常规类型：名字 + 内容）。 */
data class PromptItemRow(val name: String = "", val content: String = "")

/** 自定义字段行。 */
data class PromptFieldRow(val name: String = "", val value: String = "")

class PromptEditViewModel(
    private val app: Application,
    private val prompts: PromptRepository,
    tags: TagRepository,
    private val groups: GroupRepository
) : ViewModel() {

    companion object {
        const val MAX_IMAGES = 4
        const val MAX_EDGE = 1280
        const val JPEG_QUALITY = 85

        fun factory(vault: VaultSession) = viewModelFactory {
            initializer {
                val app = this[androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                PromptEditViewModel(app, vault.prompts, vault.tags, vault.groups)
            }
        }
    }

    data class Ui(
        val id: Long? = null,
        val type: PromptType = PromptType.REGULAR,
        val typeLocked: Boolean = false,
        val title: String = "",
        val notes: String = "",
        // 常规
        val items: List<PromptItemRow> = listOf(PromptItemRow()),
        // 生图
        val positive: String = "",
        val negative: String = "",
        // 自定义
        val fields: List<PromptFieldRow> = emptyList(),
        // 图片示例（生图/自定义，压缩后的 JPEG bytes）
        val images: List<ByteArray> = emptyList(),
        val tags: Set<String> = emptySet(),
        val allTags: List<String> = emptyList(),
        // 分组
        val groupId: Long? = null,
        val allGroups: List<VaultGroup> = emptyList(),
        val loaded: Boolean = false,
        val titleError: Boolean = false,
        val positiveError: Boolean = false,
        val itemsError: Boolean = false,
        val fieldsError: Boolean = false,
        val imageLimit: Boolean = false,
        val imageLoading: Boolean = false,
        val imageError: String? = null,
        val saved: Boolean = false,
        /** 是否存在未保存的用户改动（由 ViewModel 在每次状态变更后重算）。 */
        val hasUnsavedChanges: Boolean = false
    )

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    /**
     * 可编辑字段快照：只用于「是否有未保存改动」判定，不参与业务逻辑。
     * images 是 ByteArray，直接用引用相等会永远判为「已改动」，
     * 因此只记录「张数 + 每张的 contentHashCode」。
     */
    private data class Snapshot(
        val type: PromptType,
        val title: String,
        val notes: String,
        val items: List<PromptItemRow>,
        val positive: String,
        val negative: String,
        val fields: List<PromptFieldRow>,
        val imageSignatures: List<Int>,
        val tags: Set<String>,
        val groupId: Long?
    )

    private fun Ui.snapshot() = Snapshot(
        type = type,
        title = title,
        notes = notes,
        items = items,
        positive = positive,
        negative = negative,
        fields = fields,
        imageSignatures = images.map { it.contentHashCode() },
        tags = tags,
        groupId = groupId
    )

    /** 基线：新建时为空表单（类型取路由参数），编辑时为载入的既有数据。 */
    private var initialSnapshot = Ui().snapshot()

    /**
     * 唯一的落库入口：写入后立刻重算 [Ui.hasUnsavedChanges]，
     * 任何 setter / 动态行 / 图片 / 标签 / 分组变更都不会漏算。
     */
    private fun MutableStateFlow<Ui>.update(block: (Ui) -> Ui) {
        while (true) {
            val cur = value
            val next = block(cur).let { it.copy(hasUnsavedChanges = it.snapshot() != initialSnapshot) }
            if (compareAndSet(cur, next)) return
        }
    }

    /** 载入既有数据 / 新建初始化完成后记录基线：此刻不算「未保存改动」。 */
    private fun markClean() {
        initialSnapshot = _ui.value.snapshot()
        _ui.update { it.copy(hasUnsavedChanges = false) }
    }

    init {
        viewModelScope.launch {
            tags.observeAll().collect { list ->
                _ui.update { it.copy(allTags = list.map { t -> t.name }) }
            }
        }
        viewModelScope.launch {
            // 只订阅提示词域分组，账号 / AI / 2FA 的分组绝不会混入
            groups.observeByScope(GroupScope.PROMPT).collect { list ->
                _ui.update { it.copy(allGroups = list) }
            }
        }
    }

    fun load(id: Long?, type: PromptType?) {
        if (_ui.value.loaded) return
        if (id == null) {
            // 新建：类型取自路由参数
            if (type != null) _ui.update { it.copy(type = type, typeLocked = false, loaded = true) }
            // 路由带过来的类型是初始状态，不算用户的未保存改动
            markClean()
            return
        }
        viewModelScope.launch {
            val w = prompts.observeFullById(id).first()
            _ui.update {
                if (w == null) it.copy(loaded = true)
                else it.copy(
                    id = id,
                    type = PromptType.from(w.entry.type),
                    typeLocked = true,
                    title = w.entry.title,
                    notes = w.entry.notes.orEmpty(),
                    items = w.items.map { i -> PromptItemRow(i.name, i.content) }
                        .ifEmpty { listOf(PromptItemRow()) },
                    // 生图条目按名称取正/负面，名称缺失时退回顺序位（第 1 / 第 2 条）
                    positive = w.items.firstOrNull { it.name == "正面提示词" }?.content
                        ?: w.items.firstOrNull()?.content.orEmpty(),
                    negative = w.items.firstOrNull { it.name == "负面提示词" }?.content
                        ?: w.items.getOrNull(1)?.content.orEmpty(),
                    fields = w.fields.map { f -> PromptFieldRow(f.name, f.value) },
                    images = w.images.sortedBy { it.sort }.map { it.image },
                    tags = w.tags.map { t -> t.name }.toSet(),
                    groupId = w.entry.groupId,
                    loaded = true
                )
            }
            // 既有数据载入完成即为基线，随后的编辑才算未保存改动
            markClean()
        }
    }

    fun setType(t: PromptType) = _ui.update { it.copy(type = t) }
    fun setTitle(v: String) = _ui.update { it.copy(title = v, titleError = false) }
    fun setNotes(v: String) = _ui.update { it.copy(notes = v) }
    fun setPositive(v: String) = _ui.update { it.copy(positive = v, positiveError = false) }
    fun setNegative(v: String) = _ui.update { it.copy(negative = v) }

    fun setGroupId(id: Long?) = _ui.update { it.copy(groupId = id) }

    /** 新建分组并自动选中；名称为空或失败时保持原选择。 */
    fun createGroup(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val newId = groups.create(GroupScope.PROMPT, trimmed)
            if (newId != null) _ui.update { it.copy(groupId = newId) }
        }
    }

    // 常规：items 动态行
    fun addItem() = _ui.update { it.copy(items = it.items + PromptItemRow(), itemsError = false) }
    fun removeItem(index: Int) =
        _ui.update { it.copy(items = it.items.filterIndexed { i, _ -> i != index }.ifEmpty { listOf(PromptItemRow()) }) }
    fun updateItem(index: Int, row: PromptItemRow) = _ui.update {
        it.copy(items = it.items.mapIndexed { i, r -> if (i == index) row else r }, itemsError = false)
    }

    // 自定义：fields 动态行
    fun addField() = _ui.update { it.copy(fields = it.fields + PromptFieldRow(), fieldsError = false) }
    fun removeField(index: Int) =
        _ui.update { it.copy(fields = it.fields.filterIndexed { i, _ -> i != index }) }
    fun updateField(index: Int, row: PromptFieldRow) = _ui.update {
        it.copy(fields = it.fields.mapIndexed { i, r -> if (i == index) row else r }, fieldsError = false)
    }

    // 图片：经系统相册 / 文档选择器传入 uri，双引擎安全解码并压缩入库
    fun onImagesPicked(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        val remaining = MAX_IMAGES - _ui.value.images.size
        if (remaining <= 0) {
            _ui.update { it.copy(imageLimit = true, imageError = null) }
            return
        }
        val toAdd = uris.take(remaining)
        viewModelScope.launch {
            _ui.update { it.copy(imageLoading = true, imageError = null) }
            val bytesList = toAdd.mapNotNull { uri -> compress(app, uri) }
                .filter { it.isNotEmpty() }
            val failedCount = toAdd.size - bytesList.size
            _ui.update { cur ->
                val merged = (cur.images + bytesList).take(MAX_IMAGES)
                cur.copy(
                    images = merged,
                    imageLoading = false,
                    imageLimit = merged.size >= MAX_IMAGES,
                    imageError = when {
                        bytesList.isEmpty() -> "无法读取所选图片，请换一张重试"
                        failedCount > 0 -> "已添加 ${bytesList.size} 张，有 $failedCount 张格式不支持"
                        else -> null
                    }
                )
            }
        }
    }

    fun removeImage(index: Int) = _ui.update {
        it.copy(
            images = it.images.filterIndexed { i, _ -> i != index },
            imageLimit = false,
            imageError = null
        )
    }

    fun clearImageLimit() = _ui.update { it.copy(imageLimit = false) }

    fun toggleTag(name: String) = _ui.update {
        it.copy(tags = it.tags.toMutableSet().apply { if (!add(name)) remove(name) })
    }

    fun addTag(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        _ui.update { it.copy(tags = it.tags + n, allTags = (it.allTags + n).distinct()) }
    }

    /**
     * 相册图 → 压缩 JPEG（双引擎兜底）：
     * 1. 优先 ImageDecoder（自带 EXIF 方向校正与 decode 阶段降采样，避免原图 OOM）；
     * 2. 部分国产 ROM 图库或特殊内容提供器流可能导致 ImageDecoder 失败，自动回退 BitmapFactory；
     * 3. 两种方式均失败时返回 null，由上层反馈清晰错误提示，绝不静默丢图。
     */
    private suspend fun compress(app: Application, uri: android.net.Uri): ByteArray? =
        withContext(Dispatchers.IO) {
            decodeWithImageDecoder(app, uri) ?: decodeWithBitmapFactory(app, uri)
        }

    private fun decodeWithImageDecoder(app: Application, uri: android.net.Uri): ByteArray? =
        runCatching {
            val source = ImageDecoder.createSource(app.contentResolver, uri)
            val bmp = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val longest = maxOf(w, h)
                if (longest > MAX_EDGE) {
                    val scale = MAX_EDGE.toFloat() / longest
                    decoder.setTargetSize(
                        (w * scale).roundToInt().coerceAtLeast(1),
                        (h * scale).roundToInt().coerceAtLeast(1)
                    )
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            try {
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            } finally {
                bmp.recycle()
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun decodeWithBitmapFactory(app: Application, uri: android.net.Uri): ByteArray? =
        runCatching {
            val resolver = app.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / (sampleSize * 2) >= MAX_EDGE) sampleSize *= 2

            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(
                    it,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                )
            } ?: return null

            val scale = MAX_EDGE.toFloat() / maxOf(decoded.width, decoded.height)
            val finalBmp = if (scale < 1f) {
                val tw = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                val th = (decoded.height * scale).roundToInt().coerceAtLeast(1)
                runCatching { Bitmap.createScaledBitmap(decoded, tw, th, true) }.getOrNull() ?: decoded
            } else decoded

            try {
                val out = ByteArrayOutputStream()
                finalBmp.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            } finally {
                if (finalBmp !== decoded) finalBmp.recycle()
                decoded.recycle()
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() }

    fun save() {
        val s = _ui.value
        if (s.title.isBlank()) {
            _ui.update { it.copy(titleError = true) }
            return
        }
        viewModelScope.launch {
            when (s.type) {
                PromptType.IMAGEGEN -> {
                    if (s.positive.isBlank()) {
                        _ui.update { it.copy(positiveError = true) }
                        return@launch
                    }
                }

                PromptType.REGULAR -> {
                    if (s.items.any { (it.name.isBlank()) != (it.content.isBlank()) }) {
                        _ui.update { it.copy(itemsError = true) }
                        return@launch
                    }
                }

                PromptType.CUSTOM -> {
                    if (s.fields.any { (it.name.isBlank()) != (it.value.isBlank()) }) {
                        _ui.update { it.copy(fieldsError = true) }
                        return@launch
                    }
                }
            }

            // 载荷按类型映射
            val items: List<Pair<String, String>>
            val fields: List<Pair<String, String>>
            when (s.type) {
                PromptType.IMAGEGEN -> {
                    items = buildList {
                        add("正面提示词" to s.positive)
                        if (s.negative.isNotBlank()) add("负面提示词" to s.negative)
                    }
                    fields = emptyList()
                }

                PromptType.REGULAR -> {
                    items = s.items.map { it.name.trim() to it.content }.filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
                    fields = emptyList()
                }

                PromptType.CUSTOM -> {
                    items = emptyList()
                    fields = s.fields.map { it.name.trim() to it.value }.filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
                }
            }

            prompts.save(
                PromptRepository.PromptSave(
                    entry = PromptEntry(
                        id = s.id ?: 0L,
                        title = s.title.trim(),
                        type = s.type.name,
                        notes = s.notes.ifBlank { null },
                        groupId = s.groupId
                    ),
                    items = items,
                    fields = fields,
                    images = s.images.ifEmpty { emptyList() },
                    tags = s.tags.toList()
                )
            )
            _ui.update { it.copy(saved = true) }
        }
    }
}

class PromptDetailViewModel(
    private val app: Application,
    private val prompts: PromptRepository,
    private val groups: GroupRepository
) : ViewModel() {

    data class Ui(
        val data: com.boxkey.vault.data.db.PromptFull? = null,
        val groupName: String? = null,
        val deleted: Boolean = false
    )

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()

    private var currentId: Long = -1

    fun load(id: Long) {
        if (currentId == id && _ui.value.data != null) return
        currentId = id
        viewModelScope.launch {
            prompts.touch(id)
            combine(
                prompts.observeFullById(id),
                groups.observeByScope(GroupScope.PROMPT)
            ) { full, allGroups -> full to allGroups }
                .collect { (full, allGroups) ->
                    _ui.flowUpdate {
                        it.copy(
                            data = full,
                            groupName = full?.entry?.groupId?.let { gid ->
                                allGroups.firstOrNull { g -> g.id == gid }?.name
                            }
                        )
                    }
                }
        }
    }

    fun copy(label: String, value: String) {
        com.boxkey.vault.ui.copyToClipboard(app, label, value)
        viewModelScope.launch { prompts.touch(currentId) }
    }

    fun togglePin() {
        val d = _ui.value.data ?: return
        viewModelScope.launch { prompts.setPinned(d.entry.id, !d.entry.pinned) }
    }

    fun delete() {
        viewModelScope.launch {
            prompts.delete(currentId)
            _ui.flowUpdate { it.copy(deleted = true) }
        }
    }

    companion object {
        fun factory(vault: VaultSession) = viewModelFactory {
            initializer {
                val app = this[androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                PromptDetailViewModel(app, vault.prompts, vault.groups)
            }
        }
    }
}
