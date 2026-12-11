package com.mesflit.reelix.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.io.File

/** Cihazda saklanan yarıda kalmış gönderi taslağı. */
data class ReelDraft(
    val id: String,
    val savedAt: Long,
    val videoPath: String? = null,
    val photoPaths: List<String> = emptyList(),
    val caption: String = "",
    val audio: AudioTrack? = null,
    val audioStartMs: Long = 0L,
    val originalVolume: Float = 0f,
    val addedVolume: Float = 1f,
    val customAudioTitle: String = "",
    val filter: VideoFilter = VideoFilter.NONE,
    val overlayText: String = "",
    val overlayYPos: Float = 0.5f,
    val coverTimeMs: Long = 1_000L,
    val pollQuestion: String = "",
    val pollOptions: List<String> = emptyList(),
)

/**
 * Gönderi taslakları (yalnızca bu cihazda).
 * Seçili video/fotoğraflar uygulamanın `files/drafts/<id>/` klasörüne kopyalanır,
 * böylece galeri izinleri sona erse bile taslak her zaman açılır.
 */
class DraftStore(private val context: Context) {

    private val prefs = context.getSharedPreferences("drafts", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val rootDir = File(context.filesDir, "drafts")

    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<ReelDraft>> = _items

    suspend fun save(
        videoUri: Uri?,
        photoUris: List<Uri>,
        caption: String,
        audio: AudioTrack?,
        audioStartMs: Long,
        originalVolume: Float,
        addedVolume: Float,
        customAudioTitle: String,
        filter: VideoFilter,
        overlayText: String,
        overlayYPos: Float,
        coverTimeMs: Long,
        pollQuestion: String,
        pollOptions: List<String>,
    ): ReelDraft = withContext(Dispatchers.IO) {
        val id = "d" + System.currentTimeMillis()
        val dir = File(rootDir, id).apply { mkdirs() }
        val videoPath = videoUri?.let { copyUri(it, File(dir, "video.mp4"))?.absolutePath }
        val photoPaths = photoUris.mapIndexedNotNull { i, uri ->
            copyUri(uri, File(dir, "photo-$i.jpg"))?.absolutePath
        }
        val draft = ReelDraft(
            id = id,
            savedAt = System.currentTimeMillis(),
            videoPath = videoPath,
            photoPaths = photoPaths,
            caption = caption,
            audio = audio,
            audioStartMs = audioStartMs,
            originalVolume = originalVolume,
            addedVolume = addedVolume,
            customAudioTitle = customAudioTitle,
            filter = filter,
            overlayText = overlayText,
            overlayYPos = overlayYPos,
            coverTimeMs = coverTimeMs,
            pollQuestion = pollQuestion,
            pollOptions = pollOptions.filter { it.isNotBlank() },
        )
        val next = (listOf(draft) + _items.value).take(20)
        _items.value = next
        persist(next)
        draft
    }

    fun delete(id: String) {
        val next = _items.value.filterNot { it.id == id }
        _items.value = next
        persist(next)
        runCatching { File(rootDir, id).deleteRecursively() }
    }

    private fun copyUri(uri: Uri, dest: File): File? = runCatching {
        if (uri.scheme == "file") {
            val src = File(uri.path.orEmpty())
            if (src.absolutePath == dest.absolutePath) return@runCatching dest
            src.copyTo(dest, overwrite = true)
            return@runCatching dest
        }
        context.contentResolver.openInputStream(uri)?.use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
        } ?: return@runCatching null
        dest.takeIf { it.exists() && it.length() > 0 }
    }.getOrNull()

    private fun persist(list: List<ReelDraft>) {
        val arr = JsonArray(list.map { d ->
            buildJsonObject {
                put("id", JsonPrimitive(d.id))
                put("at", JsonPrimitive(d.savedAt))
                d.videoPath?.let { put("v", JsonPrimitive(it)) }
                if (d.photoPaths.isNotEmpty()) put("p", JsonArray(d.photoPaths.map { JsonPrimitive(it) }))
                put("c", JsonPrimitive(d.caption))
                d.audio?.let { a ->
                    put("au", JsonPrimitive(a.url))
                    put("aa", JsonPrimitive(a.author))
                    a.title?.let { put("at", JsonPrimitive(it)) }
                    a.coverUrl?.let { put("ac", JsonPrimitive(it)) }
                }
                put("as", JsonPrimitive(d.audioStartMs))
                put("ov", JsonPrimitive(d.originalVolume))
                put("av", JsonPrimitive(d.addedVolume))
                put("ct", JsonPrimitive(d.customAudioTitle))
                put("f", JsonPrimitive(d.filter.name))
                put("ot", JsonPrimitive(d.overlayText))
                put("oy", JsonPrimitive(d.overlayYPos))
                put("cv", JsonPrimitive(d.coverTimeMs))
                put("pq", JsonPrimitive(d.pollQuestion))
                if (d.pollOptions.isNotEmpty()) put("po", JsonArray(d.pollOptions.map { JsonPrimitive(it) }))
            }
        })
        prefs.edit().putString("items", arr.toString()).apply()
    }

    private fun load(): List<ReelDraft> = runCatching {
        val raw = prefs.getString("items", null) ?: return emptyList()
        val arr = json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        arr.objects().mapNotNull { o ->
            val id = o.str("id") ?: return@mapNotNull null
            val vPath = o.str("v")?.takeIf { File(it).exists() }
            val pPaths = o.arr("p").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.filter { File(it).exists() }
            if (vPath == null && pPaths.isEmpty()) return@mapNotNull null
            val au = o.str("au")
            val audio = if (au != null) {
                AudioTrack(
                    url = au,
                    author = o.str("aa").orEmpty(),
                    title = o.str("at"),
                    coverUrl = o.str("ac"),
                    isOriginal = false,
                )
            } else null
            ReelDraft(
                id = id,
                savedAt = o.long("at") ?: 0L,
                videoPath = vPath,
                photoPaths = pPaths,
                caption = o.str("c").orEmpty(),
                audio = audio,
                audioStartMs = o.long("as") ?: 0L,
                originalVolume = (o["ov"] as? JsonPrimitive)?.content?.toFloatOrNull() ?: 0f,
                addedVolume = (o["av"] as? JsonPrimitive)?.content?.toFloatOrNull() ?: 1f,
                customAudioTitle = o.str("ct").orEmpty(),
                filter = runCatching { VideoFilter.valueOf(o.str("f").orEmpty()) }.getOrDefault(VideoFilter.NONE),
                overlayText = o.str("ot").orEmpty(),
                overlayYPos = (o["oy"] as? JsonPrimitive)?.content?.toFloatOrNull() ?: 0.5f,
                coverTimeMs = o.long("cv") ?: 1_000L,
                pollQuestion = o.str("pq").orEmpty(),
                pollOptions = o.arr("po").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
            )
        }
    }.getOrDefault(emptyList())
}
