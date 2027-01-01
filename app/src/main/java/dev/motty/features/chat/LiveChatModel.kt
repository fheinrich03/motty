package dev.motty.features.chat

import org.json.JSONArray
import org.json.JSONObject

/**
 * Where a real Chat View reads from: a host and the tmux or herdr pane its Claude Code runs in.
 * Without a pane, motty-host picks the newest Claude Code in [tmuxSession], or in [herdrSession]
 * the one in the pane herdr has focused (else the newest). With [herdrSession], [pane] is herdr's
 * pane id.
 */
data class ChatTarget(val hostId: String, val tmuxSession: String? = null, val pane: String? = null, val herdrSession: String? = null) {
    init {
        require(tmuxSession != null || pane != null || herdrSession != null) { "a chat needs a session or a pane" }
        require(tmuxSession == null || herdrSession == null) { "a chat is in tmux or in herdr" }
    }
}

/** One entry of a real Chat View, built from the items `motty-host chat` prints (host/README.md). */
sealed interface LiveItem {
    val id: String

    /** RFC 3339, or empty. */
    val time: String

    data class User(override val id: String, override val time: String, val text: String, val images: Int) : LiveItem

    data class Assistant(override val id: String, override val time: String, val text: String, val truncated: Boolean) : LiveItem

    data class Thinking(override val id: String, override val time: String, val text: String) : LiveItem

    data class Marker(override val id: String, override val time: String, val text: String) : LiveItem

    /** A tool call and, once it arrived, its result. */
    data class Tool(
        override val id: String,
        override val time: String,
        val toolUseId: String,
        val name: String,
        val target: String,
        val detail: String,
        val todos: List<Todo>,
        /** Edit, MultiEdit and Write: the change as the agent asked for it. */
        val inputDiff: List<String>,
        /** A multi-line shell command. */
        val inputText: String,
        val result: ToolResult?,
    ) : LiveItem
}

data class Todo(val text: String, val status: String) {
    val done: Boolean get() = status == "completed"
}

data class ToolResult(val isError: Boolean, val output: String, val summary: String, val diff: List<String>, val truncated: Boolean)

/** The tool call waiting for permission. */
data class PendingApproval(val toolUseId: String, val name: String, val target: String, val detail: String)

/** One reply of `motty-host chat`. */
data class ChatPage(
    val found: Boolean,
    val reason: String,
    val agentSession: String,
    val tmuxSession: String,
    /** The herdr session the agent runs in, empty in tmux; [pane] is then herdr's pane id. */
    val herdrSession: String,
    val pane: String,
    val project: String,
    val title: String,
    val model: String,
    val branch: String,
    val permissionMode: String,
    val status: String,
    val statusMessage: String,
    val pending: PendingApproval?,
    val reset: Boolean,
    val cursor: String?,
    val before: String?,
    val items: List<JSONObject>,
) {
    companion object {
        fun parse(text: String): ChatPage {
            val json = JSONObject(text)
            val items = json.optJSONArray("items") ?: JSONArray()
            val pending = json.optJSONObject("pending")
            return ChatPage(
                found = json.optBoolean("found"),
                reason = json.optString("reason"),
                agentSession = json.optString("agent_session"),
                tmuxSession = json.optString("tmux_session"),
                herdrSession = json.optJSONObject("herdr")?.optString("session").orEmpty(),
                pane = json.optString("pane"),
                project = json.optString("project"),
                title = json.optString("title"),
                model = json.optString("model"),
                branch = json.optString("branch"),
                permissionMode = json.optString("permission_mode"),
                status = json.optString("status"),
                statusMessage = json.optString("status_message"),
                pending = pending?.let {
                    PendingApproval(it.optString("tool_use_id"), it.optString("name"), it.optString("target"), it.optString("detail"))
                },
                reset = json.optBoolean("reset"),
                cursor = json.optString("cursor").ifEmpty { null },
                before = json.optString("before").ifEmpty { null },
                items = (0 until items.length()).map { items.getJSONObject(it) },
            )
        }
    }
}

/**
 * The conversation as Chat View shows it: pages from `motty-host chat` merged in order, with each
 * tool result folded into its call. A result can come before its call is loaded (the first page
 * starts mid-turn); it waits until an earlier page brings the call.
 */
class ChatLog private constructor(val items: List<LiveItem>, private val waitingResults: Map<String, ToolResult>) {
    constructor() : this(emptyList(), emptyMap())

    /** Adds a page of newer items at the end. */
    fun append(page: List<JSONObject>): ChatLog = merge(items, page, atStart = false)

    /** Adds a page of older items at the start. */
    fun prepend(page: List<JSONObject>): ChatLog = merge(items, page, atStart = true)

    private fun merge(existing: List<LiveItem>, page: List<JSONObject>, atStart: Boolean): ChatLog {
        val known = existing.mapTo(HashSet()) { it.id }
        val added = mutableListOf<LiveItem>()
        val results = waitingResults.toMutableMap()
        for (json in page) {
            val id = json.optString("id")
            if (id.isEmpty() || id in known) continue
            known += id
            if (json.optString("kind") == "tool_result") {
                results[json.optString("tool_use_id")] = parseResult(json)
                continue
            }
            parseItem(json)?.let(added::add)
        }
        val combined = if (atStart) added + existing else existing + added
        // Fold every result whose call is now loaded into it.
        val merged = combined.map { item ->
            if (item is LiveItem.Tool && item.result == null) {
                results.remove(item.toolUseId)?.let { item.copy(result = it) } ?: item
            } else {
                item
            }
        }
        return ChatLog(merged, results)
    }

    companion object {
        private fun strings(array: JSONArray?): List<String> =
            if (array == null) emptyList() else (0 until array.length()).map { array.optString(it) }

        private fun parseResult(json: JSONObject) = ToolResult(
            isError = json.optBoolean("is_error"),
            output = json.optString("output"),
            summary = json.optString("summary"),
            diff = strings(json.optJSONArray("diff")),
            truncated = json.optBoolean("truncated"),
        )

        private fun parseItem(json: JSONObject): LiveItem? {
            val id = json.optString("id")
            val time = json.optString("time")
            val text = json.optString("text")
            return when (json.optString("kind")) {
                "user" -> LiveItem.User(id, time, text, json.optInt("images"))
                "assistant" -> LiveItem.Assistant(id, time, text, json.optBoolean("truncated"))
                "thinking" -> LiveItem.Thinking(id, time, text)
                "marker" -> LiveItem.Marker(id, time, text)
                "tool_use" -> {
                    val todos = json.optJSONArray("todos")
                    LiveItem.Tool(
                        id = id,
                        time = time,
                        toolUseId = json.optString("tool_use_id"),
                        name = json.optString("name"),
                        target = json.optString("target"),
                        detail = json.optString("detail"),
                        todos = if (todos == null) {
                            emptyList()
                        } else {
                            (0 until todos.length()).map { todos.getJSONObject(it).let { todo -> Todo(todo.optString("text"), todo.optString("status")) } }
                        },
                        inputDiff = strings(json.optJSONArray("diff")),
                        inputText = json.optString("output"),
                        result = null,
                    )
                }
                // A newer motty-host may send kinds this app does not know yet.
                else -> null
            }
        }
    }
}

enum class PendingState { SENDING, SENT, FAILED }

/**
 * A prompt typed in the composer that the transcript has not shown yet. Chat View draws it greyed
 * at the end at once, in send order, and drops it when the transcript brings that prompt back.
 * [seenBefore] is how many user messages with this text the chat showed when it was queued, plus
 * the equal prompts queued before it: the transcript has brought it back once it shows more.
 */
data class PendingMessage(
    val id: Long,
    val text: String,
    val seenBefore: Int,
    val state: PendingState = PendingState.SENDING,
    /** Photos and files that go with it; they are uploaded to the host before the prompt is typed. */
    val attachments: List<Attachment> = emptyList(),
    /** While one of [attachments] is uploading. */
    val upload: UploadProgress? = null,
    /** Why a [PendingState.FAILED] prompt did not go out. */
    val error: String? = null,
)

object PendingMessages {
    /**
     * Two texts are the same prompt when they match apart from white space; long ones by their start.
     * Claude Code shows an attached image as "[Image #1]" and a file as its path on the host's
     * uploads folder; neither is part of what was typed.
     */
    private fun key(text: String): String =
        text.replace(IMAGE_CHIP, " ").replace(UPLOAD_PATH, " ").trim().replace(WHITESPACE, " ").take(KEY_CHARS)

    private fun shown(items: List<LiveItem>, text: String): Int {
        val wanted = key(text)
        return items.count { it is LiveItem.User && key(it.text) == wanted }
    }

    /** The baseline for a prompt queued now, after [pending] and with [items] on screen. */
    fun seenBefore(pending: List<PendingMessage>, items: List<LiveItem>, text: String): Int {
        val wanted = key(text)
        return shown(items, text) + pending.count { it.state != PendingState.FAILED && key(it.text) == wanted }
    }

    /** [pending] without the prompts [items] has shown; a failed one stays until retried or discarded. */
    fun unresolved(pending: List<PendingMessage>, items: List<LiveItem>): List<PendingMessage> =
        pending.filter { it.state == PendingState.FAILED || shown(items, it.text) <= it.seenBefore }

    /** [pending] after [items] changed to [changed] without new prompts from the host (older ones loaded). */
    fun rebase(pending: List<PendingMessage>, items: List<LiveItem>, changed: List<LiveItem>): List<PendingMessage> =
        pending.map { it.copy(seenBefore = it.seenBefore + shown(changed, it.text) - shown(items, it.text)) }

    /** Marks [id] failed; later equal prompts no longer wait for it. */
    fun fail(pending: List<PendingMessage>, id: Long, error: String? = null): List<PendingMessage> {
        val index = pending.indexOfFirst { it.id == id }
        if (index < 0) return pending
        val wanted = key(pending[index].text)
        return pending.mapIndexed { position, message ->
            when {
                position == index -> message.copy(state = PendingState.FAILED, upload = null, error = error)
                position > index && message.state != PendingState.FAILED && key(message.text) == wanted ->
                    message.copy(seenBefore = message.seenBefore - 1)
                else -> message
            }
        }
    }

    private val WHITESPACE = Regex("\\s+")
    private val IMAGE_CHIP = Regex("\\[Image #\\d+]")
    private val UPLOAD_PATH = Regex("\\S*/motty/uploads/\\S+")
    private const val KEY_CHARS = 2000
}
