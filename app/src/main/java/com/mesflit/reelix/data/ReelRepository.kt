package com.mesflit.reelix.data

import com.mesflit.reelix.R
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

private const val D = '$'

/**
 * Gönderiler artık her kullanıcının kendi `reels-media` deposunun Discussions'ında durur
 * (eski gönderiler reelix-feed'de kalır). Keşif için herkese açık parçalı dizin kullanılır,
 * beğeni/yorum gibi canlı veriler doğrudan GitHub'dan tazelenir.
 */
class ReelRepository(
    private val api: GitHubApi,
    feedRepo: String,
    private val categoryName: String,
    /** Bu cihazda "kaldırılmış" olarak işaretlenen reeller. */
    private val isHidden: (String) -> Boolean = { false },
    /** Herkese açık dizin (GitHub Pages). */
    val publicFeed: PublicFeed? = null,
    private val isGuest: () -> Boolean = { false },
    /** Kullanıcının gizlediği hesaplar */
    private val isMuted: (String) -> Boolean = { false },
) {
    private fun loginRequired(): Nothing = throw appError(401, R.string.err_login_required)

    /** İzlenme sayıları dizinde; canlı verilere eklenir. */
    private fun withViews(list: List<Reel>): List<Reel> {
        val pf = publicFeed ?: return list
        return list.map { r -> pf.views(r.id)?.let { r.copy(views = it) } ?: r }
    }

    val owner = feedRepo.substringBefore('/')
    val name = feedRepo.substringAfter('/')
    private val repoQualifier = "repo:$owner/$name"

    private var repoId: String? = null
    private var categoryId: String? = null
    private var viewer: String? = null
    private val metaLock = Mutex()
    private val targets = HashMap<String, Meta>()

    private data class Meta(val repoId: String, val categoryId: String)

    private val reelFields = """
        id number title body createdAt url closed
        category { name slug }
        author { login avatarUrl }
        comments { totalCount }
        reactionGroups { content viewerHasReacted reactors { totalCount } }
    """.trimIndent()

    fun reset() {
        viewer = null
        targets.clear()
    }

    /** Eski ortak akış deposu (reelix-feed / Reels kategorisi). */
    private suspend fun meta(): Meta = metaLock.withLock {
        val r = repoId
        val c = categoryId
        if (r != null && c != null) return Meta(r, c)

        val d = api.graphql(
            """
            query(${D}owner: String!, ${D}name: String!) {
              repository(owner: ${D}owner, name: ${D}name) {
                id
                hasDiscussionsEnabled
                discussionCategories(first: 50) { nodes { id name slug } }
              }
            }
            """.trimIndent(),
            mapOf("owner" to owner, "name" to name),
        )
        val repo = d.obj("repository")
            ?: throw appError(404, R.string.err_feed_repo_missing, "$owner/$name")
        if (repo.bool("hasDiscussionsEnabled") == false) {
            throw appError(400, R.string.err_discussions_disabled, "$owner/$name")
        }
        val cat = repo.obj("discussionCategories")?.arr("nodes").objects().firstOrNull {
            it.str("name").equals(categoryName, ignoreCase = true) ||
                it.str("slug").equals(categoryName, ignoreCase = true)
        } ?: throw appError(404, R.string.err_category_missing, categoryName)

        val meta = Meta(repo.str("id")!!, cat.str("id")!!)
        repoId = meta.repoId
        categoryId = meta.categoryId
        meta
    }

    /**
     * Gönderinin açılacağı yer: kullanıcının kendi reels-media deposu.
     * Discussions kapalıysa açılır, depo "reelix-media" konusuyla etiketlenir (dizinleyici böyle bulur).
     * "Announcements" kategorisinde sadece depo sahibi gönderi açabilir, herkes yorum yapabilir.
     * Bir adım başarısız olursa eski ortak depoya gönderilir; paylaşım hiç bozulmaz.
     */
    private suspend fun postTarget(login: String): Meta {
        targets[login.lowercase()]?.let { return it }
        val own = runCatching { ownTarget(login) }.getOrNull()
        val m = own ?: meta()
        targets[login.lowercase()] = m
        return m
    }

    private suspend fun ownTarget(login: String): Meta? {
        val repoName = MediaUploader.MEDIA_REPO
        suspend fun query() = api.graphql(
            """
            query(${D}o: String!, ${D}n: String!) {
              repository(owner: ${D}o, name: ${D}n) {
                id hasDiscussionsEnabled
                discussionCategories(first: 25) { nodes { id slug name } }
              }
            }
            """.trimIndent(),
            mapOf("o" to login, "n" to repoName),
        ).obj("repository")

        var repo = query() ?: return null
        if (repo.bool("hasDiscussionsEnabled") != true ||
            repo.obj("discussionCategories")?.arr("nodes").objects().isEmpty()
        ) {
            val res = api.rest(
                "PATCH", "/repos/$login/$repoName",
                buildJsonObject { put("has_discussions", JsonPrimitive(true)) },
            )
            if (!res.ok) return null
            // Varsayılan kategoriler birkaç saniye içinde oluşur
            for (i in 0 until 4) {
                kotlinx.coroutines.delay(1500)
                repo = query() ?: return null
                if (repo.obj("discussionCategories")?.arr("nodes").objects().isNotEmpty()) break
            }
        }
        runCatching { ensureTopic(login, repoName) }
        val cats = repo.obj("discussionCategories")?.arr("nodes").objects()
        val cat = cats.firstOrNull { it.str("slug") == "announcements" }
            ?: cats.firstOrNull { it.str("slug") == "show-and-tell" }
            ?: cats.firstOrNull()
            ?: return null
        return Meta(repo.str("id") ?: return null, cat.str("id") ?: return null)
    }

    private suspend fun ensureTopic(login: String, repoName: String) {
        val res = api.rest("GET", "/repos/$login/$repoName/topics")
        val names = res.obj?.arr("names").orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        if (TOPIC in names) return
        api.rest(
            "PUT", "/repos/$login/$repoName/topics",
            buildJsonObject { put("names", JsonArray((names + TOPIC).map { JsonPrimitive(it) })) },
        )
    }

    suspend fun viewerLogin(): String {
        if (isGuest()) loginRequired()
        viewer?.let { return it }
        val d = api.graphql("query { viewer { login } }")
        return d.obj("viewer")?.str("login")!!.also { viewer = it }
    }

    private fun index(): PublicFeed = publicFeed ?: throw appError(500, R.string.err_public_feed)

    private fun myLang(): String =
        (androidx.appcompat.app.AppCompatDelegate.getApplicationLocales()[0] ?: java.util.Locale.getDefault())
            .language.let { if (it == "in") "id" else it }

    // ------------------------------------------------------------------ akış

    /**
     * Dizinden sayfa sayfa akış (imleç = konum). Giriş yapılmışsa sayfadaki gönderilerin
     * beğeni/yorum durumu GitHub'dan tazelenir. [forYou]: ilk sayfaya kullanıcının dilindeki
     * son gönderiler de eklenir (sıralamayı cihazdaki algoritma yapar).
     */
    suspend fun feed(after: String?, pageSize: Int = 10, forYou: Boolean = false): FeedPage {
        val from = after?.toIntOrNull() ?: 0
        val (all, more) = index().chrono(from + pageSize + 1)
        var page = all.drop(from).take(pageSize)
        if (forYou && from == 0) page = (index().lang(myLang()) + page).distinctBy { it.id }
        page = page.filter(::visible)
        if (!isGuest()) {
            page = live(page)
            // Kendi yeni gönderilerin dizine girmeden de en üstte görünsün
            if (from == 0) {
                val generated = runCatching { index().manifest().generated }.getOrDefault("")
                val mine = runCatching { repoDiscussions(viewerLogin(), 5).map(::parseReel) }.getOrDefault(emptyList())
                    .filter { it.createdAt > generated && visible(it) && page.none { p -> p.id == it.id } }
                page = mine + page
            }
        }
        val next = from + pageSize
        return FeedPage(liveViews(withViews(page)), next.toString(), more || all.size > next)
    }

    // ------------------------------------------------------------------ izlenme

    private val viewCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Map<String, Int>>>()
    private val mediaOwner = Regex("""^https://github\.com/([^/]+)/${MediaUploader.MEDIA_REPO}/releases/download/""")

    private fun mediaUrl(r: Reel) = r.videoUrl ?: r.photos.firstOrNull()

    /**
     * İzlenme = videonun GitHub'daki indirme sayısı. Giriş yapılmışsa doğrudan GitHub'dan
     * (sahip başına tek istek, 2 dk önbellek) okunur; dizini beklemez, yeni gönderilerde de çalışır.
     */
    private suspend fun liveViews(list: List<Reel>): List<Reel> {
        if (isGuest() || list.isEmpty()) return list
        val owners = list.mapNotNull { r -> mediaUrl(r)?.let { mediaOwner.find(it)?.groupValues?.get(1) } }.distinct().take(12)
        val counts = HashMap<String, Int>()
        kotlinx.coroutines.coroutineScope {
            owners.map { o ->
                async {
                    val cached = viewCache[o.lowercase()]
                    if (cached != null && System.currentTimeMillis() - cached.first < 120_000) return@async cached.second
                    val map = HashMap<String, Int>()
                    for (page in 1..3) {
                        val res = runCatching { api.rest("GET", "/repos/$o/${MediaUploader.MEDIA_REPO}/releases?per_page=100&page=$page") }
                            .getOrNull() ?: break
                        if (!res.ok) break
                        val arr = res.body as? JsonArray ?: break
                        arr.objects().forEach { rel ->
                            rel.arr("assets").objects().forEach { a ->
                                val u = a.str("browser_download_url") ?: return@forEach
                                map[u] = a.int("download_count") ?: 0
                            }
                        }
                        if (arr.size < 100) break
                    }
                    if (map.isNotEmpty()) viewCache[o.lowercase()] = System.currentTimeMillis() to map
                    map
                }
            }.forEach { counts.putAll(it.await()) }
        }
        return list.map { r -> mediaUrl(r)?.let { counts[it] }?.let { r.copy(views = it) } ?: r }
    }

    /** Dizindeki (en fazla ~20 dk eski) gönderilerin canlı halini getirir; silinenler düşer. */
    private suspend fun live(list: List<Reel>): List<Reel> {
        if (list.isEmpty()) return list
        val fresh = HashMap<String, Reel>()
        val ok = runCatching {
            list.chunked(50).forEach { chunk ->
                val d = api.graphql(
                    """
                    query(${D}ids: [ID!]!) { nodes(ids: ${D}ids) { ... on Discussion { $reelFields } } }
                    """.trimIndent(),
                    mapOf("ids" to chunk.map { it.id }),
                    partial = true,
                )
                d.arr("nodes").objects().forEach { n -> n.str("id")?.let { fresh[it] = parseReel(n) } }
            }
        }.isSuccess
        if (!ok) return list
        return list.mapNotNull { old -> fresh[old.id]?.copy(views = old.views) }.filter(::visible)
    }

    /**
     * Takip akışı: takip edilenlerin depoları doğrudan okunur (dizini beklemeden, anında),
     * eski düzendeki gönderileri de dizinden eklenir.
     */
    suspend fun followingFeed(logins: Collection<String>): List<Reel> {
        val valid = logins.filter { LOGIN.matches(it) }.take(90)
        val out = HashMap<String, Reel>()
        valid.chunked(15).forEach { chunk ->
            val q = chunk.mapIndexed { i, l ->
                """u$i: repository(owner: "$l", name: "${MediaUploader.MEDIA_REPO}") {
                     discussions(first: 6, orderBy: { field: CREATED_AT, direction: DESC }) { nodes { $reelFields } } }"""
            }.joinToString("\n")
            runCatching { api.graphql("query {\n$q\n}", partial = true) }.getOrNull()?.let { d ->
                d.values.forEach { repo ->
                    (repo as? JsonObject)?.obj("discussions")?.arr("nodes").objects()
                        .filter(::accept).map(::parseReel).filter(::visible).forEach { out[it.id] = it }
                }
            }
        }
        val set = valid.mapTo(HashSet()) { it.lowercase() }
        val fromIndex = runCatching { index().chrono(300).first }.getOrDefault(emptyList())
            .filter { it.author.lowercase() in set && it.id !in out }
        // Takip edilenlerin yeniden paylaşımları (reposts.json, API kotası harcamaz)
        val reposts = kotlinx.coroutines.coroutineScope {
            valid.take(15).map { login ->
                async {
                    runCatching { AppGraph.reposts.loadPublic(login).take(5) }.getOrDefault(emptyList())
                        .map { it.copy(repostedBy = login) }
                }
            }.flatMap { it.await() }
        }.filter { visible(it) && it.id !in out }
        val repostedByMap = reposts.associate { it.id to it.repostedBy }
        val liveReposts = live(reposts.distinctBy { it.id }.take(25))
            .map { it.copy(repostedBy = repostedByMap[it.id]) }
        return liveViews(withViews((out.values + live(fromIndex.take(50)) + liveReposts).distinctBy { it.id }.sortedByDescending { it.createdAt }))
    }

    /** Paylaşılan linkteki reel. [repo] yoksa eski ortak depo (#/r/123). */
    suspend fun reelAt(repo: String?, number: Int): Reel? {
        val (o, n) = (repo ?: "$owner/$name").split('/').let { it[0] to it.getOrElse(1) { MediaUploader.MEDIA_REPO } }
        if (isGuest()) {
            return index().loaded(14).firstOrNull { it.number == number && it.repo.equals("$o/$n", true) }
        }
        val d = api.graphql(
            """
            query(${D}owner: String!, ${D}name: String!, ${D}n: Int!) {
              repository(owner: ${D}owner, name: ${D}name) { discussion(number: ${D}n) { $reelFields } }
            }
            """.trimIndent(),
            mapOf("owner" to o, "name" to n, "n" to number),
        )
        val node = d.obj("repository")?.obj("discussion") ?: return null
        if (!accept(node)) return null
        return parseReel(node).takeIf(::visible)?.let { liveViews(withViews(listOf(it))).first() }
    }

    suspend fun reelByNumber(number: Int): Reel? = reelAt(null, number)

    private fun parseReel(n: JsonObject): Reel {
        val body = n.str("body").orEmpty()
        val groups = n.arr("reactionGroups").objects()
        val heart = groups.firstOrNull { it.str("content") == "HEART" }
        val author = n.obj("author")
        val poll = ReelFormat.extractPollSpec(body)?.let { (q, opts) ->
            ReelPoll(
                question = q,
                options = opts.mapIndexed { i, text ->
                    val code = ReelFormat.POLL_REACTIONS[i]
                    val g = groups.firstOrNull { it.str("content") == code }
                    PollOption(
                        text = text,
                        reaction = code,
                        votes = g?.obj("reactors")?.int("totalCount") ?: 0,
                        voted = g?.bool("viewerHasReacted") == true,
                    )
                },
            )
        }
        return Reel(
            id = n.str("id")!!,
            number = n.int("number") ?: 0,
            title = n.str("title").orEmpty(),
            caption = ReelFormat.caption(body).ifBlank { n.str("title").orEmpty() },
            videoUrl = ReelFormat.extractVideo(body),
            thumbUrl = ReelFormat.extractThumb(body) ?: ReelFormat.extractPhotos(body).firstOrNull(),
            photos = ReelFormat.extractPhotos(body),
            url = n.str("url").orEmpty(),
            author = author?.str("login") ?: "ghost",
            avatarUrl = author?.str("avatarUrl"),
            createdAt = n.str("createdAt").orEmpty(),
            likes = heart?.obj("reactors")?.int("totalCount") ?: 0,
            liked = heart?.bool("viewerHasReacted") == true,
            comments = n.obj("comments")?.int("totalCount") ?: 0,
            closed = n.bool("closed") == true || ReelFormat.isDeleted(body),
            audioUrl = ReelFormat.extractAudio(body),
            audioAuthor = ReelFormat.extractAudioAuthor(body),
            audioTitle = ReelFormat.extractAudioTitle(body),
            audioStartMs = ReelFormat.extractAudioStart(body),
            poll = poll,
            remix = ReelFormat.extractRemix(body),
        )
    }

    /** Kapatılmış, ölü, moderatörce engellenmiş veya kullanıcının gizlediği hesaptan gelenler gösterilmez. */
    private fun visible(r: Reel) = !r.closed && !isHidden(r.id) && !isMuted(r.author) &&
        publicFeed?.isBlocked(r) != true

    /**
     * Gönderi mi? Eski depoda "Reels" kategorisi; kullanıcı depolarında medya işareti taşıyan
     * ve depo sahibinin açtığı Discussion'lar.
     */
    private fun accept(n: JsonObject): Boolean {
        val url = n.str("url").orEmpty()
        val repo = url.substringAfter("github.com/", "").split('/').take(2).joinToString("/")
        if (repo.equals("$owner/$name", true)) {
            return n.obj("category")?.str("name")?.equals(categoryName, ignoreCase = true) != false
        }
        val body = n.str("body").orEmpty()
        val ownerLogin = repo.substringBefore('/')
        val author = n.obj("author")?.str("login").orEmpty()
        return author.equals(ownerLogin, true) &&
            (ReelFormat.extractVideo(body) != null || ReelFormat.extractPhotos(body).isNotEmpty())
    }

    // ------------------------------------------------------------------ arama

    private suspend fun searchDiscussions(query: String, first: Int, extra: String = ""): JsonArray? {
        val d = api.graphql(
            """
            query(${D}q: String!, ${D}n: Int!) {
              search(type: DISCUSSION, query: ${D}q, first: ${D}n) {
                nodes { ... on Discussion { $reelFields $extra } }
              }
            }
            """.trimIndent(),
            mapOf("q" to "$repoQualifier $query", "n" to first),
        )
        return d.obj("search")?.arr("nodes")
    }

    /** Bir kullanıcının kendi deposundaki gönderiler (en yeniler). */
    private suspend fun repoDiscussions(login: String, first: Int, byUpdate: Boolean = false, extra: String = ""): List<JsonObject> {
        if (!LOGIN.matches(login)) return emptyList()
        val d = runCatching {
            api.graphql(
                """
                query(${D}o: String!, ${D}n: String!, ${D}k: Int!) {
                  repository(owner: ${D}o, name: ${D}n) {
                    discussions(first: ${D}k, orderBy: { field: ${if (byUpdate) "UPDATED_AT" else "CREATED_AT"}, direction: DESC }) {
                      nodes { $reelFields $extra }
                    }
                  }
                }
                """.trimIndent(),
                mapOf("o" to login, "n" to MediaUploader.MEDIA_REPO, "k" to first),
                partial = true,
            )
        }.getOrNull() ?: return emptyList()
        return d.obj("repository")?.obj("discussions")?.arr("nodes").objects().filter(::accept)
    }

    /** Metin veya #etiket ile reel arama (dizin + eski depo). */
    suspend fun searchReels(text: String): List<Reel> {
        val q = text.trim()
        val tag = q.removePrefix("#").takeIf { q.startsWith("#") }?.lowercase()
        val term = q.removePrefix("#").removePrefix("@").lowercase()
        val local = index().loaded(14).filter(::visible).filter { r ->
            if (tag != null) tag in ReelFormat.hashtags(r.caption)
            else r.caption.lowercase().contains(term) || r.author.lowercase().contains(term)
        }
        if (isGuest()) return local
        val legacy = runCatching {
            searchDiscussions((tag ?: q).replace("\"", ""), 30).objects().filter(::accept).map(::parseReel)
                .filter { tag == null || tag in ReelFormat.hashtags(it.caption) }
        }.getOrDefault(emptyList())
        val merged = (live(local.take(50)) + legacy.filter(::visible)).distinctBy { it.id }
        return liveViews(withViews(merged))
    }

    suspend fun userReels(login: String): List<Reel> {
        if (isGuest()) return index().loaded(30).filter { it.author.equals(login, true) }.filter(::visible)
        val own = repoDiscussions(login, 60).map(::parseReel)
        val legacy = runCatching {
            searchDiscussions("author:$login sort:created-desc", 60).objects().filter(::accept).map(::parseReel)
        }.getOrDefault(emptyList())
        return liveViews(withViews((own + legacy).distinctBy { it.id }.filter(::visible).sortedByDescending { it.createdAt }))
    }

    /** Aynı sesi kullanan tüm gönderileri getirir (orijinal gönderi en başta). */
    suspend fun reelsByAudio(audioUrl: String): List<Reel> {
        val fromIndex = runCatching { index().loaded(30) }.getOrDefault(emptyList())
        val mine = if (!isGuest()) {
            runCatching { repoDiscussions(viewerLogin(), 20).map(::parseReel) }.getOrDefault(emptyList())
        } else emptyList()
        val matched = (mine + fromIndex)
            .distinctBy { it.id }
            .filter { visible(it) && it.audio?.url == audioUrl }
        val refreshed = if (!isGuest() && matched.isNotEmpty()) {
            liveViews(withViews(live(matched.take(60))))
        } else matched
        return refreshed.sortedWith(
            compareByDescending<Reel> { it.audio?.isOriginal == true }
                .thenByDescending { it.createdAt },
        )
    }

    /** Akışta mevcut tüm kullanılabilir sesleri (kullanım sayısıyla birlikte) listeler. */
    suspend fun availableAudios(query: String = ""): List<AudioSummary> {
        val fromIndex = runCatching { index().loaded(14) }.getOrDefault(emptyList())
        val mine = if (!isGuest()) {
            runCatching { repoDiscussions(viewerLogin(), 20).map(::parseReel) }.getOrDefault(emptyList())
        } else emptyList()
        val all = (mine + fromIndex)
            .distinctBy { it.id }
            .filter { visible(it) && it.audio != null }
        val term = query.trim().lowercase()
        return all.groupBy { it.audio!!.url }
            .mapNotNull { (_, reels) ->
                val orig = reels.firstOrNull { it.audio?.isOriginal == true }
                val sample = orig ?: reels.firstOrNull() ?: return@mapNotNull null
                val base = orig?.audio ?: sample.audio ?: return@mapNotNull null
                val title = base.title ?: reels.firstNotNullOfOrNull { it.audio?.title }
                val cover = orig?.avatarUrl ?: orig?.thumbUrl ?: base.coverUrl
                val track = base.copy(title = title, coverUrl = cover, startMs = 0L)
                AudioSummary(track = track, useCount = reels.size, sampleReel = sample)
            }
            .filter { s ->
                term.isEmpty() ||
                    s.track.author.lowercase().contains(term) ||
                    s.track.title?.lowercase()?.contains(term) == true ||
                    s.sampleReel.caption.lowercase().contains(term)
            }
            .sortedWith(
                compareByDescending<AudioSummary> { it.useCount }
                    .thenByDescending { it.sampleReel.createdAt },
            )
    }

    suspend fun searchUsers(text: String): List<UserHit> {
        if (isGuest()) {
            val term = text.trim().removePrefix("@").lowercase()
            val users = index().users()
            return index().loaded(14).map { it.author to it.avatarUrl }.distinctBy { it.first }
                .filter { (login, _) ->
                    login.lowercase().contains(term) ||
                        users[login]?.str("name")?.lowercase()?.contains(term) == true
                }
                .map { (login, avatar) -> UserHit(login, users[login]?.str("name"), avatar) }
        }
        val d = api.graphql(
            """
            query(${D}q: String!) {
              search(type: USER, query: ${D}q, first: 25) {
                nodes { ... on User { login name avatarUrl } }
              }
            }
            """.trimIndent(),
            mapOf("q" to text.trim().removePrefix("@")),
        )
        return d.obj("search")?.arr("nodes").objects()
            .mapNotNull { u -> u.str("login")?.let { UserHit(it, u.str("name"), u.str("avatarUrl")) } }
            .filterNot { isMuted(it.login) || publicFeed?.isBlockedUser(it.login) == true }
    }

    // ------------------------------------------------------------------ profil & takip

    suspend fun profile(login: String): Profile {
        if (isGuest()) {
            val users = index().users()
            val key = users.keys.firstOrNull { it.equals(login, true) }
            val u = key?.let { users[it] }
            return Profile(
                login = key ?: login,
                name = u?.str("name")?.takeIf { it.isNotBlank() },
                avatarUrl = u?.str("avatarUrl") ?: "https://github.com/$login.png",
                bio = u?.str("bio")?.takeIf { it.isNotBlank() },
                url = u?.str("url") ?: "https://github.com/$login",
                followers = u?.obj("followers")?.int("totalCount") ?: u?.int("followers") ?: 0,
                following = u?.obj("following")?.int("totalCount") ?: u?.int("following") ?: 0,
                viewerIsFollowing = false,
                isViewer = false,
            )
        }
        val d = api.graphql(
            """
            query(${D}login: String!) {
              user(login: ${D}login) {
                login name avatarUrl bio url
                followers { totalCount }
                following { totalCount }
                viewerIsFollowing isViewer
              }
            }
            """.trimIndent(),
            mapOf("login" to login),
        )
        val u = d.obj("user") ?: throw appError(404, R.string.err_user_missing, login)
        return Profile(
            login = u.str("login")!!,
            name = u.str("name")?.takeIf { it.isNotBlank() },
            avatarUrl = u.str("avatarUrl"),
            bio = u.str("bio")?.takeIf { it.isNotBlank() },
            url = u.str("url").orEmpty(),
            followers = u.obj("followers")?.int("totalCount") ?: 0,
            following = u.obj("following")?.int("totalCount") ?: 0,
            viewerIsFollowing = u.bool("viewerIsFollowing") == true,
            isViewer = u.bool("isViewer") == true,
        )
    }

    /** Bir kullanıcının takipçileri veya takip ettikleri (sayfa başı 50). Giriş gerekmez. */
    suspend fun follows(login: String, followers: Boolean, page: Int): List<UserHit> {
        val kind = if (followers) "followers" else "following"
        val res = api.rest("GET", "/users/${java.net.URLEncoder.encode(login, "UTF-8")}/$kind?per_page=50&page=$page")
        api.throwIfFailed(res, R.string.err_follow_list)
        return (res.body as? JsonArray).objects().mapNotNull { u ->
            u.str("login")?.let { UserHit(it, null, u.str("avatar_url")) }
        }
    }

    /** Gerçek GitHub takibi (user:follow izni gerekir). */
    suspend fun setFollowing(login: String, follow: Boolean) {
        if (isGuest()) loginRequired()
        val res = api.rest(if (follow) "PUT" else "DELETE", "/user/following/$login")
        if (res.code == 404 || res.code == 403) {
            throw appError(res.code, R.string.err_follow_permission)
        }
        api.throwIfFailed(res, R.string.err_follow_failed)
    }

    suspend fun followingLogins(): Set<String> {
        if (isGuest()) return emptySet()
        val out = HashSet<String>()
        for (page in 1..5) {
            val res = api.rest("GET", "/user/following?per_page=100&page=$page")
            api.throwIfFailed(res, R.string.err_follow_failed)
            val arr = res.body as? JsonArray ?: break
            arr.objects().mapNotNullTo(out) { it.str("login") }
            if (arr.size < 100) break
        }
        return out
    }

    // ------------------------------------------------------------------ etkileşim

    suspend fun setLiked(subjectId: String, liked: Boolean) {
        if (isGuest()) loginRequired()
        val mutation = if (liked) "addReaction" else "removeReaction"
        api.graphql(
            """
            mutation(${D}id: ID!) {
              $mutation(input: { subjectId: ${D}id, content: HEART }) { reaction { content } }
            }
            """.trimIndent(),
            mapOf("id" to subjectId),
        )
    }

    /** Ankette oy verir veya oyunu değiştirir (GitHub Discussion tepkileriyle). */
    suspend fun votePoll(subjectId: String, oldReaction: String?, newReaction: String?) {
        if (isGuest()) loginRequired()
        if (oldReaction != null && oldReaction in ReelFormat.POLL_REACTIONS) {
            runCatching {
                api.graphql(
                    """
                    mutation(${D}id: ID!) {
                      removeReaction(input: { subjectId: ${D}id, content: $oldReaction }) { reaction { content } }
                    }
                    """.trimIndent(),
                    mapOf("id" to subjectId),
                )
            }
        }
        if (newReaction != null && newReaction in ReelFormat.POLL_REACTIONS) {
            api.graphql(
                """
                mutation(${D}id: ID!) {
                  addReaction(input: { subjectId: ${D}id, content: $newReaction }) { reaction { content } }
                }
                """.trimIndent(),
                mapOf("id" to subjectId),
            )
        }
    }

    private val commentFields = """
        id body createdAt author { login avatarUrl }
        reactionGroups { content viewerHasReacted reactors { totalCount } }
    """.trimIndent()

    suspend fun comments(discussionId: String): List<Comment> {
        if (isGuest()) return publicFeed?.comments(discussionId).orEmpty()
        val d = api.graphql(
            """
            query(${D}id: ID!) {
              node(id: ${D}id) {
                ... on Discussion { comments(last: 60) { nodes {
                  $commentFields
                  replies(first: 30) { totalCount nodes { $commentFields } }
                } } }
              }
            }
            """.trimIndent(),
            mapOf("id" to discussionId),
        )
        return d.obj("node")?.obj("comments")?.arr("nodes").objects().map { c ->
            val top = parseComment(c)
            val r = c.obj("replies")
            top.copy(
                replies = r?.arr("nodes").objects().map { parseComment(it).copy(parentId = top.id) },
                replyCount = r?.int("totalCount") ?: 0,
            )
        }
    }

    /** replyTo verilirse, o üst düzey yorumun altına yanıt olarak eklenir. */
    suspend fun addComment(discussionId: String, body: String, replyTo: String? = null): Comment {
        if (isGuest()) loginRequired()
        val d = api.graphql(
            """
            mutation(${D}id: ID!, ${D}body: String!, ${D}reply: ID) {
              addDiscussionComment(input: { discussionId: ${D}id, body: ${D}body, replyToId: ${D}reply }) {
                comment { $commentFields }
              }
            }
            """.trimIndent(),
            mapOf("id" to discussionId, "body" to body, "reply" to replyTo),
        )
        val c = d.obj("addDiscussionComment")?.obj("comment")
            ?: throw appError(200, R.string.err_comment_failed)
        return parseComment(c).copy(parentId = replyTo)
    }

    private fun parseComment(c: JsonObject): Comment {
        val heart = c.arr("reactionGroups").objects().firstOrNull { it.str("content") == "HEART" }
        return Comment(
            id = c.str("id")!!,
            author = c.obj("author")?.str("login") ?: "ghost",
            avatarUrl = c.obj("author")?.str("avatarUrl"),
            body = c.str("body").orEmpty(),
            createdAt = c.str("createdAt").orEmpty(),
            likes = heart?.obj("reactors")?.int("totalCount") ?: 0,
            liked = heart?.bool("viewerHasReacted") == true,
        )
    }

    /** Reellerine gelen son beğeni ve yorumlar. */
    suspend fun activity(): List<Activity> {
        if (isGuest()) loginRequired()
        val me = viewerLogin()
        val extra = """
            recentComments: comments(last: 8) { nodes { body createdAt author { login avatarUrl } } }
            recentReactions: reactions(last: 15) { nodes { content createdAt user { login avatarUrl } } }
        """.trimIndent()
        val own = repoDiscussions(me, 20, byUpdate = true, extra = extra)
        val legacy = runCatching {
            searchDiscussions("author:$me sort:updated-desc", 15, extra = extra).objects()
        }.getOrDefault(emptyList())
        val nodes = own + legacy
        val out = ArrayList<Activity>()
        for (n in nodes.filter(::accept)) {
            val reel = parseReel(n)
            if (!visible(reel)) continue
            n.obj("recentComments")?.arr("nodes").objects().forEach { c ->
                val who = c.obj("author")?.str("login") ?: return@forEach
                if (who.equals(me, true)) return@forEach
                out += Activity(
                    Activity.Kind.COMMENT, who, c.obj("author")?.str("avatarUrl"),
                    c.str("body").orEmpty().let { b ->
                        val text = ReelFormat.commentText(b).take(120)
                        if (ReelFormat.commentImages(b).isNotEmpty()) "📷 $text".trim() else text
                    },
                    c.str("createdAt").orEmpty(), reel,
                )
            }
            n.obj("recentReactions")?.arr("nodes").objects().forEach { r ->
                val who = r.obj("user")?.str("login") ?: return@forEach
                if (who.equals(me, true)) return@forEach
                val content = r.str("content")
                out += Activity(
                    if (content == "HEART") Activity.Kind.LIKE else Activity.Kind.REACTION,
                    who, r.obj("user")?.str("avatarUrl"),
                    if (content == "HEART") "" else emoji(content),
                    r.str("createdAt").orEmpty(), reel,
                )
            }
        }
        return out.sortedByDescending { it.createdAt }
    }

    private fun emoji(c: String?) = when (c) {
        "THUMBS_UP" -> "👍"; "THUMBS_DOWN" -> "👎"; "LAUGH" -> "😄"; "HOORAY" -> "🎉"
        "CONFUSED" -> "😕"; "ROCKET" -> "🚀"; "EYES" -> "👀"; else -> "❤️"
    }

    /**
     * Gönderiyi siler. Repo yöneticisi doğrudan siler; diğer kullanıcılar GitHub'da
     * Discussion silemediği için içerik "silindi" işaretiyle değiştirilip kapatılır,
     * reelix-feed'deki bot da sonra GitHub'dan tamamen siler.
     */
    suspend fun deleteReel(reel: Reel) {
        if (isGuest()) loginRequired()
        val direct = runCatching {
            api.graphql(
                "mutation(${D}id: ID!) { deleteDiscussion(input: { id: ${D}id }) { discussion { id } } }",
                mapOf("id" to reel.id),
            )
        }
        if (direct.isSuccess) return
        api.graphql(
            "mutation(${D}id: ID!, ${D}b: String!) { updateDiscussion(input: { discussionId: ${D}id, body: ${D}b }) { discussion { id } } }",
            mapOf("id" to reel.id, "b" to ReelFormat.DELETED_BODY),
        )
        runCatching {
            api.graphql(
                "mutation(${D}id: ID!) { closeDiscussion(input: { discussionId: ${D}id, reason: OUTDATED }) { discussion { id } } }",
                mapOf("id" to reel.id),
            )
        }
    }

    /** Kendi yorumunu siler (GitHub buna izin veriyor). */
    suspend fun deleteComment(commentId: String) {
        if (isGuest()) loginRequired()
        api.graphql(
            "mutation(${D}id: ID!) { deleteDiscussionComment(input: { id: ${D}id }) { comment { id } } }",
            mapOf("id" to commentId),
        )
    }

    /**
     * Dizinleyiciyi hemen çalıştırır: reelix-feed'deki "Reelix ping" tartışmasına kısa bir yorum.
     * Action yorumu okuyup bu kullanıcının deposunu önce işler, sonra yorumu siler.
     */
    private suspend fun ping() {
        runCatching {
            val id = index().manifest().ping ?: return
            api.graphql(
                "mutation(${D}id: ID!, ${D}b: String!) { addDiscussionComment(input: { discussionId: ${D}id, body: ${D}b }) { comment { id } } }",
                mapOf("id" to id, "b" to "🔔"),
            )
        }
    }

    /** Fotoğraf gönderisi (1-10 fotoğraf, isteğe bağlı ses ve anketle) açar. */
    suspend fun createPhotoPost(
        caption: String,
        photos: List<String>,
        login: String,
        audioUrl: String? = null,
        audioAuthor: String? = null,
        audioTitle: String? = null,
        audioStartMs: Long = 0L,
        pollQuestion: String? = null,
        pollOptions: List<String> = emptyList(),
    ): String {
        if (isGuest()) loginRequired()
        val m = postTarget(login)
        val d = api.graphql(
            """
            mutation(${D}repo: ID!, ${D}cat: ID!, ${D}title: String!, ${D}body: String!) {
              createDiscussion(input: { repositoryId: ${D}repo, categoryId: ${D}cat,
                                        title: ${D}title, body: ${D}body }) {
                discussion { url }
              }
            }
            """.trimIndent(),
            mapOf(
                "repo" to m.repoId,
                "cat" to m.categoryId,
                "title" to ReelFormat.title(caption, login),
                "body" to ReelFormat.photoBody(caption, photos, audioUrl, audioAuthor, audioTitle, audioStartMs, pollQuestion, pollOptions),
            ),
        )
        ping()
        return d.obj("createDiscussion")?.obj("discussion")?.str("url").orEmpty()
    }

    /** Yeni reel Discussion'ı açar, URL'sini döner. */
    suspend fun createReel(
        caption: String,
        videoUrl: String,
        thumbUrl: String?,
        login: String,
        audioUrl: String? = null,
        audioAuthor: String? = null,
        audioTitle: String? = null,
        pollQuestion: String? = null,
        pollOptions: List<String> = emptyList(),
        remix: RemixRef? = null,
    ): String {
        if (isGuest()) loginRequired()
        val m = postTarget(login)
        val d = api.graphql(
            """
            mutation(${D}repo: ID!, ${D}cat: ID!, ${D}title: String!, ${D}body: String!) {
              createDiscussion(input: { repositoryId: ${D}repo, categoryId: ${D}cat,
                                        title: ${D}title, body: ${D}body }) {
                discussion { url }
              }
            }
            """.trimIndent(),
            mapOf(
                "repo" to m.repoId,
                "cat" to m.categoryId,
                "title" to ReelFormat.title(caption, login),
                "body" to ReelFormat.body(caption, videoUrl, thumbUrl, audioUrl, audioAuthor, audioTitle, pollQuestion, pollOptions, remix),
            ),
        )
        ping()
        return d.obj("createDiscussion")?.obj("discussion")?.str("url").orEmpty()
    }

    companion object {
        /** Dizinleyicinin kullanıcı depolarını bulduğu konu etiketi */
        const val TOPIC = "reelix-media"
        private val LOGIN = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$")
    }
}
