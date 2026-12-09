package com.mesflit.reelix.data

import com.mesflit.reelix.R
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

private const val D = '$'

/** Akış reposundaki Discussions'ı reel olarak okur/yazar; profil, takip ve arama işlemleri. */
class ReelRepository(
    private val api: GitHubApi,
    feedRepo: String,
    private val categoryName: String,
    /** Bu cihazda "kaldırılmış" olarak işaretlenen reeller. */
    private val isHidden: (String) -> Boolean = { false },
    /** Giriş yapılmamışsa herkese açık feed.json kullanılır. */
    private val publicFeed: PublicFeed? = null,
    private val isGuest: () -> Boolean = { false },
) {
    private fun loginRequired(): Nothing = throw appError(401, R.string.err_login_required)

    /** İzlenme sayıları herkese açık feed.json'da; canlı verilere eklenir (hata olursa yok sayılır). */
    private suspend fun withViews(list: List<Reel>): List<Reel> {
        if (list.isEmpty()) return list
        val views = runCatching { publicFeed?.get()?.views }.getOrNull() ?: return list
        return list.map { r -> views[r.id]?.let { r.copy(views = it) } ?: r }
    }

    val owner = feedRepo.substringBefore('/')
    val name = feedRepo.substringAfter('/')
    private val repoQualifier = "repo:$owner/$name"

    private var repoId: String? = null
    private var categoryId: String? = null
    private var viewer: String? = null
    private val metaLock = Mutex()

    private data class Meta(val repoId: String, val categoryId: String)

    private val reelFields = """
        id number title body createdAt url closed
        category { name }
        author { login avatarUrl }
        comments { totalCount }
        reactionGroups { content viewerHasReacted reactors { totalCount } }
    """.trimIndent()

    fun reset() {
        viewer = null
    }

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

    suspend fun viewerLogin(): String {
        if (isGuest()) loginRequired()
        viewer?.let { return it }
        val d = api.graphql("query { viewer { login } }")
        return d.obj("viewer")?.str("login")!!.also { viewer = it }
    }

    // ------------------------------------------------------------------ akış

    suspend fun feed(after: String?, pageSize: Int = 10): FeedPage {
        if (isGuest()) {
            val all = guest().reels
            val from = after?.toIntOrNull() ?: 0
            val to = minOf(all.size, from + pageSize)
            return FeedPage(all.subList(minOf(from, to), to), to.toString(), to < all.size)
        }
        val m = meta()
        val d = api.graphql(
            """
            query(${D}owner: String!, ${D}name: String!, ${D}cat: ID!, ${D}after: String, ${D}n: Int!) {
              repository(owner: ${D}owner, name: ${D}name) {
                discussions(first: ${D}n, after: ${D}after, categoryId: ${D}cat,
                            orderBy: { field: CREATED_AT, direction: DESC }) {
                  pageInfo { hasNextPage endCursor }
                  nodes { $reelFields }
                }
              }
            }
            """.trimIndent(),
            mapOf("owner" to owner, "name" to name, "cat" to m.categoryId, "after" to after, "n" to pageSize),
        )
        val conn = d.obj("repository")?.obj("discussions")
            ?: return FeedPage(emptyList(), null, false)
        val info = conn.obj("pageInfo")
        return FeedPage(
            reels = withViews(conn.arr("nodes").objects().map(::parseReel).filter(::visible)),
            cursor = info?.str("endCursor"),
            hasNext = info?.bool("hasNextPage") == true,
        )
    }

    /** Paylaşılan linkteki reel (#/r/123). Bulunamazsa veya kaldırıldıysa null. */
    suspend fun reelByNumber(number: Int): Reel? {
        if (isGuest()) return guest().reels.firstOrNull { it.number == number }
        val d = api.graphql(
            """
            query(${D}owner: String!, ${D}name: String!, ${D}n: Int!) {
              repository(owner: ${D}owner, name: ${D}name) { discussion(number: ${D}n) { $reelFields } }
            }
            """.trimIndent(),
            mapOf("owner" to owner, "name" to name, "n" to number),
        )
        val n = d.obj("repository")?.obj("discussion") ?: return null
        if (!inCategory(n)) return null
        return parseReel(n).takeIf(::visible)?.let { withViews(listOf(it)).first() }
    }

    private fun parseReel(n: JsonObject): Reel {
        val body = n.str("body").orEmpty()
        val heart = n.arr("reactionGroups").objects().firstOrNull { it.str("content") == "HEART" }
        val author = n.obj("author")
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
        )
    }

    /** Kapatılmış (video silinmiş) veya bu cihazda ölü bulunan reeller gösterilmez. */
    private fun visible(r: Reel) = !r.closed && !isHidden(r.id)

    private fun inCategory(n: JsonObject) =
        n.obj("category")?.str("name")?.equals(categoryName, ignoreCase = true) != false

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

    private suspend fun guest(): PublicFeed.Snapshot {
        val snap = (publicFeed ?: loginRequired()).get()
        return snap.copy(reels = snap.reels.filter(::visible))
    }

    /** Metin veya #etiket ile reel arama. */
    suspend fun searchReels(text: String): List<Reel> {
        val q = text.trim()
        val tag = q.removePrefix("#").takeIf { q.startsWith("#") }?.lowercase()
        if (isGuest()) {
            val term = q.removePrefix("#").removePrefix("@").lowercase()
            return guest().reels.filter { r ->
                if (tag != null) tag in ReelFormat.hashtags(r.caption)
                else r.caption.lowercase().contains(term) || r.author.lowercase().contains(term)
            }
        }
        val nodes = searchDiscussions((tag ?: q).replace("\"", ""), 50)
        return withViews(nodes.objects().filter(::inCategory).map(::parseReel).filter(::visible))
            .filter { tag == null || tag in ReelFormat.hashtags(it.caption) }
    }

    suspend fun userReels(login: String): List<Reel> =
        if (isGuest()) guest().reels.filter { it.author.equals(login, true) }
        else withViews(
            searchDiscussions("author:$login sort:created-desc", 60)
                .objects().filter(::inCategory).map(::parseReel).filter(::visible)
                .sortedByDescending { it.createdAt },
        )

    suspend fun searchUsers(text: String): List<UserHit> {
        if (isGuest()) {
            val term = text.trim().removePrefix("@").lowercase()
            val snap = guest()
            return snap.reels.map { it.author to it.avatarUrl }.distinctBy { it.first }
                .filter { (login, _) ->
                    login.lowercase().contains(term) ||
                        snap.users[login]?.str("name")?.lowercase()?.contains(term) == true
                }
                .map { (login, avatar) -> UserHit(login, snap.users[login]?.str("name"), avatar) }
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
    }

    // ------------------------------------------------------------------ profil & takip

    suspend fun profile(login: String): Profile {
        if (isGuest()) {
            val snap = guest()
            val key = snap.users.keys.firstOrNull { it.equals(login, true) }
            val u = key?.let { snap.users[it] }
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

    private val commentFields = """
        id body createdAt author { login avatarUrl }
        reactionGroups { content viewerHasReacted reactors { totalCount } }
    """.trimIndent()

    suspend fun comments(discussionId: String): List<Comment> {
        if (isGuest()) return publicFeed?.get()?.comments?.get(discussionId).orEmpty()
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
        val nodes = searchDiscussions(
            "author:$me sort:updated-desc", 20,
            extra = """
                recentComments: comments(last: 8) { nodes { body createdAt author { login avatarUrl } } }
                recentReactions: reactions(last: 15) { nodes { content createdAt user { login avatarUrl } } }
            """.trimIndent(),
        )
        val out = ArrayList<Activity>()
        for (n in nodes.objects().filter(::inCategory)) {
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

    /** Fotoğraf gönderisi (1-10 fotoğraf) açar. */
    suspend fun createPhotoPost(caption: String, photos: List<String>, login: String): String {
        if (isGuest()) loginRequired()
        val m = meta()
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
                "body" to ReelFormat.photoBody(caption, photos),
            ),
        )
        return d.obj("createDiscussion")?.obj("discussion")?.str("url").orEmpty()
    }

    /** Yeni reel Discussion'ı açar, URL'sini döner. */
    suspend fun createReel(caption: String, videoUrl: String, thumbUrl: String?, login: String): String {
        if (isGuest()) loginRequired()
        val m = meta()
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
                "body" to ReelFormat.body(caption, videoUrl, thumbUrl),
            ),
        )
        return d.obj("createDiscussion")?.obj("discussion")?.str("url").orEmpty()
    }
}
