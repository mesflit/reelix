package com.mesflit.reelix.ui

import com.mesflit.reelix.data.str

import com.mesflit.reelix.data.VideoEditor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mesflit.reelix.BuildConfig
import com.mesflit.reelix.R
import com.mesflit.reelix.data.appError
import com.mesflit.reelix.data.Activity
import com.mesflit.reelix.data.AppGraph
import com.mesflit.reelix.data.AudioSummary
import com.mesflit.reelix.data.AudioTrack
import com.mesflit.reelix.data.DeviceFlow
import com.mesflit.reelix.data.DuetMode
import com.mesflit.reelix.data.FeedAlgorithm
import com.mesflit.reelix.data.MediaUploader
import com.mesflit.reelix.data.Reel
import com.mesflit.reelix.data.ReelDraft
import com.mesflit.reelix.data.ReelFormat
import com.mesflit.reelix.data.RemixRef
import com.mesflit.reelix.data.TextOverlaySpec
import com.mesflit.reelix.data.VideoFilter
import com.mesflit.reelix.data.isLegacy
import com.mesflit.reelix.data.repo
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


// ---------------------------------------------------------------- Giriş

data class LoginState(
    val userCode: String? = null,
    val verificationUri: String? = null,
    val busy: Boolean = false,
    val error: Throwable? = null,
)

class LoginViewModel : ViewModel() {
    private val _state = MutableStateFlow(LoginState())
    val state: StateFlow<LoginState> = _state
    private var job: Job? = null

    val deviceFlowAvailable get() = BuildConfig.OAUTH_CLIENT_ID.isNotBlank()

    fun startDeviceFlow(onCode: (String) -> Unit) {
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = LoginState(busy = true)
            try {
                val http = AppGraph.api.http
                val code = DeviceFlow.start(http, BuildConfig.OAUTH_CLIENT_ID)
                _state.value = LoginState(code.userCode, code.verificationUri, busy = true)
                onCode(code.verificationUri)
                val res = DeviceFlow.poll(http, BuildConfig.OAUTH_CLIENT_ID, code)
                AppGraph.api.rest("GET", "/user", tokenOverride = res.accessToken).obj?.str("login")?.let(AppGraph::onSignedIn)
                AppGraph.tokens.setSession(res.accessToken, res.refreshToken, res.expiresInSec)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = LoginState(error = e)
            }
        }
    }

    fun loginWithToken(token: String) {
        val t = token.trim()
        if (t.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = LoginState(busy = true)
            try {
                val res = AppGraph.api.rest("GET", "/user", tokenOverride = t)
                AppGraph.api.throwIfFailed(res, R.string.err_token_invalid)
                res.obj?.str("login")?.let(AppGraph::onSignedIn)
                AppGraph.tokens.set(t)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = LoginState(error = e)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.value = LoginState()
    }
}

// ---------------------------------------------------------------- Akış

enum class FeedMode { FOLLOWING, FOR_YOU, LATEST }

data class FeedState(
    val reels: List<Reel> = emptyList(),
    val loading: Boolean = false,
    val error: Throwable? = null,
    val cursor: String? = null,
    val hasNext: Boolean = true,
    val mode: FeedMode = FeedMode.FOR_YOU,
    val generation: Int = 0, // her yenilemede artar, ekran başa sarar
)

class FeedViewModel : ViewModel() {
    private val repo = AppGraph.repo
    private val store = AppGraph.interactions
    private val social = AppGraph.social
    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state
    private var job: Job? = null
    var lastPage = 0

    init {
        refresh()
    }

    private fun pageSize(mode: FeedMode) = when (mode) {
        FeedMode.FOR_YOU -> 50   // geniş havuz çekilip cihazda sıralanır
        FeedMode.FOLLOWING -> 100 // takip edilenler süzülür
        FeedMode.LATEST -> 10
    }

    private fun arrange(mode: FeedMode, reels: List<Reel>): List<Reel> = when (mode) {
        FeedMode.FOR_YOU -> FeedAlgorithm.rank(reels, store, System.nanoTime())
        FeedMode.FOLLOWING -> reels.filter { r -> social.following.value.any { it.equals(r.author, true) } }
        FeedMode.LATEST -> reels
    }

    fun setMode(mode: FeedMode) {
        if (mode == _state.value.mode) return
        _state.update { it.copy(mode = mode, reels = emptyList()) }
        refresh()
    }

    fun refresh() {
        job?.cancel()
        val mode = _state.value.mode
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                if (mode == FeedMode.FOLLOWING) {
                    // Takip edilenlerin depoları doğrudan okunur (anlık)
                    social.followingLoaded.first { it }
                    val items = repo.followingFeed(social.following.value)
                    lastPage = 0
                    _state.update {
                        FeedState(reels = items, cursor = null, hasNext = false, mode = mode, generation = it.generation + 1)
                    }
                    return@launch
                }
                var page = repo.feed(null, pageSize(mode), forYou = mode == FeedMode.FOR_YOU)
                var items = arrange(mode, page.reels)
                // Takip akışında yeterli gönderi yoksa biraz daha geriye git
                var extra = 0
                while (mode == FeedMode.FOLLOWING && items.size < 6 && page.hasNext && extra < 2) {
                    page = repo.feed(page.cursor, pageSize(mode))
                    items = items + arrange(mode, page.reels)
                    extra++
                }
                lastPage = 0
                _state.update {
                    FeedState(
                        reels = items,
                        cursor = page.cursor,
                        hasNext = page.hasNext,
                        mode = mode,
                        generation = it.generation + 1,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e) }
            }
        }
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || !s.hasNext || s.cursor == null || job?.isActive == true) return
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val page = repo.feed(s.cursor, pageSize(s.mode))
                _state.update { cur ->
                    val known = cur.reels.mapTo(HashSet()) { it.id }
                    val fresh = arrange(cur.mode, page.reels.filter { it.id !in known })
                    cur.copy(
                        reels = cur.reels + fresh,
                        loading = false,
                        cursor = page.cursor,
                        hasNext = page.hasNext,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e) }
            }
        }
    }

    fun patch(id: String, f: (Reel) -> Reel) =
        _state.update { s -> s.copy(reels = s.reels.map { if (it.id == id) f(it) else it }) }

    fun remove(id: String) = _state.update { s -> s.copy(reels = s.reels.filterNot { it.id == id }) }
}

// ---------------------------------------------------------------- Keşfet

data class ExploreState(
    val trending: List<Reel> = emptyList(),
    val tags: List<String> = emptyList(),
    val trendingAudios: List<AudioSummary> = emptyList(),
    val loading: Boolean = false,
    val error: Throwable? = null,
)

class ExploreViewModel : ViewModel() {
    private val _state = MutableStateFlow(ExploreState())
    val state: StateFlow<ExploreState> = _state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val pool = AppGraph.repo.feed(null, 60).reels
                val audios = runCatching { AppGraph.repo.availableAudios().take(12) }.getOrDefault(emptyList())
                _state.value = ExploreState(
                    trending = FeedAlgorithm.trending(pool),
                    tags = FeedAlgorithm.topHashtags(pool),
                    trendingAudios = audios,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e) }
            }
        }
    }
}

// ---------------------------------------------------------------- Gelen kutusu

data class InboxState(
    val items: List<Activity> = emptyList(),
    val loading: Boolean = false,
    val error: Throwable? = null,
    val loaded: Boolean = false,
)

class InboxViewModel : ViewModel() {
    private val _state = MutableStateFlow(InboxState())
    val state: StateFlow<InboxState> = _state

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                _state.value = InboxState(AppGraph.repo.activity(), loaded = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e, loaded = true) }
            }
        }
    }
}

// ---------------------------------------------------------------- Yükleme

data class UploadState(
    val uri: Uri? = null,
    /** Fotoğraf gönderisi (video yerine) */
    val photos: List<Uri> = emptyList(),
    val photoIndex: Int = 0,
    val info: String? = null,
    val caption: String = "",
    val progress: Float? = null,
    val stage: Stage? = null,
    val error: Throwable? = null,
    val done: Boolean = false,
    /** Video süresi ve kırpma aralığı (ms) */
    val durationMs: Long = 0,
    val trimStart: Long = 0,
    val trimEnd: Long = 0,
    /** Yüklemeden önce 720p'ye sıkıştır */
    val compress: Boolean = true,
    val sizeBytes: Long = -1,
    /** Başka bir gönderiden seçilen ses (video veya fotoğraf gönderisi için) */
    val selectedAudio: AudioTrack? = null,
    val audioDurationMs: Long = 0L,
    val audioStartMs: Long = 0L,
    /** Ses mikseri (video + seçili ses): orijinal video sesi ve eklenen ses (0..1) */
    val originalVolume: Float = 0f,
    val addedVolume: Float = 1f,
    /** Orijinal video paylaşılırken sese verilecek isteğe bağlı özel ad */
    val customAudioTitle: String = "",
    /** Renk filtresi, metin bindirme ve kapak karesi */
    val filter: VideoFilter = VideoFilter.NONE,
    val overlayText: String = "",
    val overlayTextColor: Int = android.graphics.Color.WHITE,
    val overlayBgColor: Int = 0xAA000000.toInt(),
    val overlayYPos: Float = 0.5f,
    val coverTimeMs: Long = 1_000L,
    /** Düet / Remix kaynak gönderi ve yerleşim modu */
    val duetSource: Reel? = null,
    val duetMode: DuetMode = DuetMode.SIDE_BY_SIDE,
    /** Gönderi içi anket */
    val pollEnabled: Boolean = false,
    val pollQuestion: String = "",
    val pollOptions: List<String> = listOf("", ""),
    /** Yüklü taslak kimliği (paylaşılınca otomatik silinir) */
    val loadedDraftId: String? = null,
    val savingDraft: Boolean = false,
) {
    val trimmed: Boolean get() = durationMs > 0 && (trimStart > 0 || trimEnd < durationMs)
}

enum class Stage { PREPARING, PROCESSING, UPLOADING, POSTING, DONE }

class UploadViewModel(app: Application) : AndroidViewModel(app) {
    private val uploader = AppGraph.uploader(app)
    private val _state = MutableStateFlow(UploadState())
    val state: StateFlow<UploadState> = _state

    fun pickPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _state.update { it.copy(photos = uris.take(MAX_PHOTOS), uri = null, info = null, error = null) }
    }

    fun removePhoto(uri: Uri) = _state.update { it.copy(photos = it.photos - uri) }

    fun pick(uri: Uri) {
        val i = uploader.info(uri)
        val mb = if (i.size > 0) String.format(java.util.Locale.ROOT, "%.1f MB", i.size / 1024f / 1024f) else "? MB"
        val d = VideoEditor.meta(getApplication(), uri)?.durationMs ?: 0L
        _state.update {
            val s = it.copy(
                uri = uri,
                photos = emptyList(),
                info = "${i.name} · $mb",
                sizeBytes = i.size,
                durationMs = d,
                trimStart = 0,
                trimEnd = d,
                coverTimeMs = minOf(1_000L, d / 2),
            )
            s.copy(error = sizeError(s))
        }
    }

    /** Sıkıştırma/kırpma/ses miksleme/düzenleme kapalıyken dosya sınırı aşıyorsa hata */
    private fun sizeError(s: UploadState): Throwable? =
        if (!s.compress && !s.trimmed && s.selectedAudio == null &&
            s.filter == VideoFilter.NONE && s.overlayText.isBlank() && s.duetSource == null &&
            s.sizeBytes > MediaUploader.MAX_BYTES
        ) {
            appError(400, R.string.err_video_too_big, MediaUploader.MAX_BYTES / 1024 / 1024)
        } else null

    fun setCompress(on: Boolean) = _state.update { val s = it.copy(compress = on); s.copy(error = sizeError(s)) }

    fun setTrim(start: Long, end: Long) = _state.update {
        val a = start.coerceIn(0, it.durationMs)
        val b = end.coerceIn(a, it.durationMs)
        val s = it.copy(trimStart = a, trimEnd = b, coverTimeMs = it.coverTimeMs.coerceIn(a, b))
        s.copy(error = sizeError(s))
    }

    fun setFilter(filter: VideoFilter) = _state.update { val s = it.copy(filter = filter); s.copy(error = sizeError(s)) }

    fun setOverlayText(text: String) = _state.update { val s = it.copy(overlayText = text.take(120)); s.copy(error = sizeError(s)) }

    fun setOverlayStyle(textColor: Int, bgColor: Int) = _state.update {
        it.copy(overlayTextColor = textColor, overlayBgColor = bgColor)
    }

    fun setOverlayYPos(y: Float) = _state.update { it.copy(overlayYPos = y.coerceIn(0.15f, 0.85f)) }

    fun setCoverTimeMs(ms: Long) = _state.update {
        val max = if (it.trimmed) it.trimEnd else it.durationMs
        val min = if (it.trimmed) it.trimStart else 0L
        it.copy(coverTimeMs = ms.coerceIn(min, max.coerceAtLeast(min)))
    }

    fun setDuet(source: Reel?) = _state.update {
        val s = it.copy(
            duetSource = source,
            photos = if (source != null) emptyList() else it.photos,
            selectedAudio = if (source != null) null else it.selectedAudio,
        )
        s.copy(error = sizeError(s))
    }

    fun setDuetMode(mode: DuetMode) = _state.update { it.copy(duetMode = mode) }

    fun togglePoll(on: Boolean) = _state.update {
        it.copy(pollEnabled = on, pollOptions = if (it.pollOptions.size < 2) listOf("", "") else it.pollOptions)
    }

    fun setPollQuestion(q: String) = _state.update { it.copy(pollQuestion = q.replace("\n", " ").take(80)) }

    fun setPollOption(index: Int, text: String) = _state.update {
        if (index !in it.pollOptions.indices) it
        else it.copy(pollOptions = it.pollOptions.mapIndexed { i, v -> if (i == index) text.replace("\n", " ").take(45) else v })
    }

    fun addPollOption() = _state.update {
        if (it.pollOptions.size >= ReelFormat.POLL_REACTIONS.size) it
        else it.copy(pollOptions = it.pollOptions + "")
    }

    fun removePollOption(index: Int) = _state.update {
        if (it.pollOptions.size <= 2 || index !in it.pollOptions.indices) it
        else it.copy(pollOptions = it.pollOptions.filterIndexed { i, _ -> i != index })
    }

    fun saveDraft() {
        val s = _state.value
        if (s.savingDraft || (s.uri == null && s.photos.isEmpty())) return
        viewModelScope.launch {
            _state.update { it.copy(savingDraft = true) }
            try {
                AppGraph.drafts.save(
                    videoUri = s.uri,
                    photoUris = s.photos,
                    caption = s.caption,
                    audio = s.selectedAudio,
                    audioStartMs = s.audioStartMs,
                    originalVolume = s.originalVolume,
                    addedVolume = s.addedVolume,
                    customAudioTitle = s.customAudioTitle,
                    filter = s.filter,
                    overlayText = s.overlayText,
                    overlayYPos = s.overlayYPos,
                    coverTimeMs = s.coverTimeMs,
                    pollQuestion = if (s.pollEnabled) s.pollQuestion else "",
                    pollOptions = if (s.pollEnabled) s.pollOptions else emptyList(),
                )
                AppGraph.social.message(R.string.msg_draft_saved)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppGraph.social.error(e)
            } finally {
                _state.update { it.copy(savingDraft = false) }
            }
        }
    }

    fun loadDraft(draft: ReelDraft) {
        val videoUri = draft.videoPath?.let { Uri.fromFile(File(it)) }
        val photoUris = draft.photoPaths.map { Uri.fromFile(File(it)) }
        val meta = videoUri?.let { VideoEditor.meta(getApplication(), it) }
        val info = videoUri?.let {
            val i = uploader.info(it)
            val mb = if (i.size > 0) String.format(java.util.Locale.ROOT, "%.1f MB", i.size / 1024f / 1024f) else "? MB"
            "${i.name} · $mb" to i.size
        }
        val d = meta?.durationMs ?: 0L
        val hasPoll = draft.pollQuestion.isNotBlank() && draft.pollOptions.size >= 2
        _state.value = UploadState(
            uri = videoUri,
            photos = photoUris,
            info = info?.first,
            sizeBytes = info?.second ?: -1,
            durationMs = d,
            trimStart = 0,
            trimEnd = d,
            caption = draft.caption,
            selectedAudio = draft.audio,
            audioStartMs = draft.audioStartMs,
            originalVolume = draft.originalVolume,
            addedVolume = draft.addedVolume,
            customAudioTitle = draft.customAudioTitle,
            filter = draft.filter,
            overlayText = draft.overlayText,
            overlayYPos = draft.overlayYPos,
            coverTimeMs = draft.coverTimeMs.coerceIn(0L, d.coerceAtLeast(1_000L)),
            pollEnabled = hasPoll,
            pollQuestion = draft.pollQuestion,
            pollOptions = if (hasPoll) draft.pollOptions else listOf("", ""),
            loadedDraftId = draft.id,
        )
    }

    fun selectAudio(track: AudioTrack?) = _state.update {
        val s = it.copy(
            selectedAudio = track?.copy(startMs = 0L),
            audioDurationMs = 0L,
            audioStartMs = 0L,
            originalVolume = 0f,
            addedVolume = 1f,
        )
        s.copy(error = sizeError(s))
    }

    fun setAudioDuration(durationMs: Long) = _state.update {
        val d = durationMs.coerceAtLeast(0L)
        val maxStart = (d - 1000L).coerceAtLeast(0L)
        it.copy(audioDurationMs = d, audioStartMs = it.audioStartMs.coerceIn(0L, maxStart))
    }

    fun setAudioStart(startMs: Long) = _state.update {
        val maxStart = (it.audioDurationMs - 1000L).coerceAtLeast(0L)
        it.copy(audioStartMs = startMs.coerceIn(0L, maxStart))
    }

    fun setOriginalVolume(v: Float) = _state.update { it.copy(originalVolume = v.coerceIn(0f, 1f)) }

    fun setAddedVolume(v: Float) = _state.update { it.copy(addedVolume = v.coerceIn(0f, 1f)) }

    fun setCustomAudioTitle(text: String) = _state.update {
        it.copy(customAudioTitle = text.replace("\n", " ").replace("\r", "").take(60))
    }

    fun setCaption(text: String) = _state.update { it.copy(caption = text.take(1000)) }

    fun addTag(tag: String) = _state.update {
        val sep = if (it.caption.isBlank() || it.caption.endsWith(" ") || it.caption.endsWith("\n")) "" else " "
        it.copy(caption = (it.caption + sep + "#" + tag + " ").take(1000))
    }

    fun upload() {
        val s = _state.value
        if (s.progress != null) return
        if (s.photos.isNotEmpty()) return uploadPhotos(s)
        val uri = s.uri ?: return
        viewModelScope.launch {
            _state.update { it.copy(progress = 0f, stage = Stage.PREPARING, error = null) }
            try {
                val login = uploader.login()
                val audio = s.selectedAudio
                val duet = s.duetSource
                val textOverlay = s.overlayText.trim().takeIf { it.isNotEmpty() }?.let {
                    TextOverlaySpec(it, s.overlayTextColor, s.overlayBgColor, s.overlayYPos)
                }
                val pollQ = if (s.pollEnabled) s.pollQuestion else null
                val pollOpts = if (s.pollEnabled) s.pollOptions else emptyList()
                val effectiveCoverMs = if (s.trimmed) (s.coverTimeMs - s.trimStart).coerceAtLeast(0L) else s.coverTimeMs

                if (duet != null && duet.videoUrl != null) {
                    // Düet / Remix: kaynak videoyu indir ve yan yana / PiP olarak birleştir
                    _state.update { it.copy(progress = 0.05f, stage = Stage.PREPARING) }
                    val localSource = VideoEditor.downloadAudio(getApplication(), duet.videoUrl, AppGraph.api.http)
                    _state.update { it.copy(stage = Stage.PROCESSING) }
                    val source = VideoEditor.exportDuet(
                        context = getApplication(),
                        userVideoUri = uri,
                        sourceVideoUri = localSource,
                        mode = s.duetMode,
                        startMs = s.trimStart,
                        endMs = if (s.trimmed) s.trimEnd else 0L,
                        filter = s.filter,
                        textOverlay = textOverlay,
                    ) { p ->
                        _state.update { it.copy(progress = 0.05f + p * 0.35f) }
                    }
                    val extractedAudio = VideoEditor.extractAudio(getApplication(), source)
                    val up = uploader.upload(source, login, audioUri = extractedAudio, coverTimeMs = effectiveCoverMs) { p ->
                        _state.update { it.copy(progress = 0.4f + p * 0.55f, stage = Stage.UPLOADING) }
                    }
                    _state.update { it.copy(progress = 0.97f, stage = Stage.POSTING) }
                    val remixRef = RemixRef(
                        author = duet.author,
                        repo = if (duet.isLegacy) null else duet.repo,
                        number = duet.number,
                    )
                    AppGraph.repo.createReel(
                        caption = s.caption,
                        videoUrl = up.videoUrl,
                        thumbUrl = up.thumbUrl,
                        login = login,
                        audioUrl = if (extractedAudio == null) ReelFormat.AUDIO_NONE else up.audioUrl,
                        audioAuthor = null,
                        audioTitle = if (extractedAudio != null) s.customAudioTitle else null,
                        pollQuestion = pollQ,
                        pollOptions = pollOpts,
                        remix = remixRef,
                    )
                } else if (audio != null) {
                    // Seçili harici sesi indirip videoyla miksle (+ filtre / yazı)
                    _state.update { it.copy(progress = 0.05f, stage = Stage.PREPARING) }
                    val localAudio = VideoEditor.downloadAudio(getApplication(), audio.url, AppGraph.api.http)
                    _state.update { it.copy(stage = Stage.PROCESSING) }
                    val overlay = VideoEditor.OverlayAudio(
                        localUri = localAudio,
                        startMs = s.audioStartMs,
                        originalVolume = s.originalVolume,
                        overlayVolume = s.addedVolume,
                    )
                    val source = VideoEditor.export(
                        getApplication(),
                        uri,
                        s.trimStart,
                        if (s.trimmed) s.trimEnd else 0L,
                        s.compress,
                        overlayAudio = overlay,
                        filter = s.filter,
                        textOverlay = textOverlay,
                    ) { p ->
                        _state.update { it.copy(progress = 0.05f + p * 0.35f) }
                    }
                    val up = uploader.upload(source, login, audioUri = null, coverTimeMs = effectiveCoverMs) { p ->
                        _state.update { it.copy(progress = 0.4f + p * 0.55f, stage = Stage.UPLOADING) }
                    }
                    _state.update { it.copy(progress = 0.97f, stage = Stage.POSTING) }
                    AppGraph.repo.createReel(
                        caption = s.caption,
                        videoUrl = up.videoUrl,
                        thumbUrl = up.thumbUrl,
                        login = login,
                        audioUrl = audio.url,
                        audioAuthor = audio.author,
                        audioTitle = audio.title,
                        pollQuestion = pollQ,
                        pollOptions = pollOpts,
                    )
                } else {
                    // Orijinal video: gerekirse kırp/sıkıştır/filtrele/yazı ekle, ses kanalını (.m4a) ayırıp paylaş
                    val edit = s.compress || s.trimmed || s.filter != VideoFilter.NONE || textOverlay != null
                    val source = if (edit) {
                        _state.update { it.copy(stage = Stage.PROCESSING) }
                        VideoEditor.export(
                            getApplication(),
                            uri,
                            s.trimStart,
                            if (s.trimmed) s.trimEnd else 0L,
                            s.compress,
                            filter = s.filter,
                            textOverlay = textOverlay,
                        ) { p ->
                            _state.update { it.copy(progress = p * 0.4f) }
                        }
                    } else uri
                    val extractedAudio = VideoEditor.extractAudio(getApplication(), source)
                    val base = if (edit) 0.4f else 0f
                    val up = uploader.upload(source, login, audioUri = extractedAudio, coverTimeMs = effectiveCoverMs) { p ->
                        _state.update { it.copy(progress = base + p * (0.95f - base), stage = Stage.UPLOADING) }
                    }
                    _state.update { it.copy(progress = 0.97f, stage = Stage.POSTING) }
                    val audioMarker = if (extractedAudio == null) ReelFormat.AUDIO_NONE else up.audioUrl
                    val audioTitle = if (extractedAudio != null) s.customAudioTitle else null
                    AppGraph.repo.createReel(
                        caption = s.caption,
                        videoUrl = up.videoUrl,
                        thumbUrl = up.thumbUrl,
                        login = login,
                        audioUrl = audioMarker,
                        audioAuthor = null,
                        audioTitle = audioTitle,
                        pollQuestion = pollQ,
                        pollOptions = pollOpts,
                    )
                }
                s.loadedDraftId?.let { AppGraph.drafts.delete(it) }
                _state.update { it.copy(progress = 1f, stage = Stage.DONE, done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(progress = null, stage = null, error = e) }
            }
        }
    }

    private fun uploadPhotos(s: UploadState) {
        viewModelScope.launch {
            _state.update { it.copy(progress = 0f, stage = Stage.PREPARING, error = null) }
            try {
                val login = uploader.login()
                val n = s.photos.size
                val urls = s.photos.mapIndexed { i, uri ->
                    _state.update { it.copy(stage = Stage.UPLOADING, photoIndex = i + 1) }
                    uploader.uploadImage(uri, login, shrink = true) { p ->
                        _state.update { it.copy(progress = (i + p) / n * 0.95f) }
                    }
                }
                _state.update { it.copy(progress = 0.97f, stage = Stage.POSTING) }
                val audio = s.selectedAudio
                AppGraph.repo.createPhotoPost(
                    caption = s.caption,
                    photos = urls,
                    login = login,
                    audioUrl = audio?.url,
                    audioAuthor = audio?.author,
                    audioTitle = audio?.title,
                    audioStartMs = if (audio != null) s.audioStartMs else 0L,
                    pollQuestion = if (s.pollEnabled) s.pollQuestion else null,
                    pollOptions = if (s.pollEnabled) s.pollOptions else emptyList(),
                )
                s.loadedDraftId?.let { AppGraph.drafts.delete(it) }
                _state.update { it.copy(progress = 1f, stage = Stage.DONE, done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(progress = null, stage = null, error = e) }
            }
        }
    }

    fun reset() {
        _state.value = UploadState()
    }

    companion object {
        const val MAX_PHOTOS = 10
    }
}
