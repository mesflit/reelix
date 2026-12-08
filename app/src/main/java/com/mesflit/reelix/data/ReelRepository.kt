package com.mesflit.reelix.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/** Akış reposundaki Discussions'ı reel olarak okur/yazar. */
class ReelRepository(
    private val api: GitHubApi,
    feedRepo: String,
    private val categoryName: String,
) {
    val owner = feedRepo.substringBefore('/')
    val name = feedRepo.substringAfter('/')

    private var repoId: String? = null
    private var categoryId: String? = null
    private val metaLock = Mutex()

    private data class Meta(val repoId: String, val categoryId: String)

    private suspend fun meta(): Meta = metaLock.withLock {
        val r = repoId
        val c = categoryId
        if (r != null && c != null) return Meta(r, c)

        val d = api.graphql(
            """
            query(${'$'}owner: String!, ${'$'}name: String!) {
              repository(owner: ${'$'}owner, name: ${'$'}name) {
                id
                hasDiscussionsEnabled
                discussionCategories(first: 50) { nodes { id name slug } }
              }
            }
            """.trimIndent(),
            mapOf("owner" to owner, "name" to name),
        )
        val repo = d.obj("repository")
            ?: throw ApiException(404, "Akış reposu bulunamadı: $owner/$name")
        if (repo.bool("hasDiscussionsEnabled") == false) {
            throw ApiException(400, "$owner/$name reposunda Discussions kapalı.")
        }
        val cat = repo.obj("discussionCategories")?.arr("nodes").objects().firstOrNull {
            it.str("name").equals(categoryName, ignoreCase = true) ||
                it.str("slug").equals(categoryName, ignoreCase = true)
        } ?: throw ApiException(404, "\"$categoryName\" adlı Discussions kategorisi bulunamadı.")

        val meta = Meta(repo.str("id")!!, cat.str("id")!!)
        repoId = meta.repoId
        categoryId = meta.categoryId
        meta
    }

    suspend fun feed(after: String?, pageSize: Int = 10): FeedPage {
        val m = meta()
        val d = api.graphql(
            """
            query(${'$'}owner: String!, ${'$'}name: String!, ${'$'}cat: ID!, ${'$'}after: String, ${'$'}n: Int!) {
              repository(owner: ${'$'}owner, name: ${'$'}name) {
                discussions(first: ${'$'}n, after: ${'$'}after, categoryId: ${'$'}cat,
                            orderBy: { field: CREATED_AT, direction: DESC }) {
                  pageInfo { hasNextPage endCursor }
                  nodes {
                    id number title body createdAt url
                    author { login avatarUrl }
                    comments { totalCount }
                    reactionGroups { content viewerHasReacted reactors { totalCount } }
                  }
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
            reels = conn.arr("nodes").objects().map(::parseReel),
            cursor = info?.str("endCursor"),
            hasNext = info?.bool("hasNextPage") == true,
        )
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
            url = n.str("url").orEmpty(),
            author = author?.str("login") ?: "ghost",
            avatarUrl = author?.str("avatarUrl"),
            createdAt = n.str("createdAt").orEmpty(),
            likes = heart?.obj("reactors")?.int("totalCount") ?: 0,
            liked = heart?.bool("viewerHasReacted") == true,
            comments = n.obj("comments")?.int("totalCount") ?: 0,
        )
    }

    suspend fun setLiked(subjectId: String, liked: Boolean) {
        val mutation = if (liked) "addReaction" else "removeReaction"
        api.graphql(
            """
            mutation(${'$'}id: ID!) {
              $mutation(input: { subjectId: ${'$'}id, content: HEART }) { reaction { content } }
            }
            """.trimIndent(),
            mapOf("id" to subjectId),
        )
    }

    suspend fun comments(discussionId: String): List<Comment> {
        val d = api.graphql(
            """
            query(${'$'}id: ID!) {
              node(id: ${'$'}id) {
                ... on Discussion {
                  comments(last: 50) {
                    nodes { id body createdAt author { login avatarUrl } }
                  }
                }
              }
            }
            """.trimIndent(),
            mapOf("id" to discussionId),
        )
        return d.obj("node")?.obj("comments")?.arr("nodes").objects().map(::parseComment)
    }

    suspend fun addComment(discussionId: String, body: String): Comment {
        val d = api.graphql(
            """
            mutation(${'$'}id: ID!, ${'$'}body: String!) {
              addDiscussionComment(input: { discussionId: ${'$'}id, body: ${'$'}body }) {
                comment { id body createdAt author { login avatarUrl } }
              }
            }
            """.trimIndent(),
            mapOf("id" to discussionId, "body" to body),
        )
        val c = d.obj("addDiscussionComment")?.obj("comment")
            ?: throw ApiException(200, "Yorum eklenemedi")
        return parseComment(c)
    }

    private fun parseComment(c: JsonObject) = Comment(
        id = c.str("id")!!,
        author = c.obj("author")?.str("login") ?: "ghost",
        avatarUrl = c.obj("author")?.str("avatarUrl"),
        body = c.str("body").orEmpty(),
        createdAt = c.str("createdAt").orEmpty(),
    )

    /** Yeni reel Discussion'ı açar, URL'sini döner. */
    suspend fun createReel(caption: String, videoUrl: String, login: String): String {
        val m = meta()
        val d = api.graphql(
            """
            mutation(${'$'}repo: ID!, ${'$'}cat: ID!, ${'$'}title: String!, ${'$'}body: String!) {
              createDiscussion(input: { repositoryId: ${'$'}repo, categoryId: ${'$'}cat,
                                        title: ${'$'}title, body: ${'$'}body }) {
                discussion { url }
              }
            }
            """.trimIndent(),
            mapOf(
                "repo" to m.repoId,
                "cat" to m.categoryId,
                "title" to ReelFormat.title(caption, login),
                "body" to ReelFormat.body(caption, videoUrl),
            ),
        )
        return d.obj("createDiscussion")?.obj("discussion")?.str("url").orEmpty()
    }
}
