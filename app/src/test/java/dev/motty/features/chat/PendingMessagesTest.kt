package dev.motty.features.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class PendingMessagesTest {
    private fun user(id: String, text: String) = LiveItem.User(id, "", text, 0)

    private fun assistant(id: String, text: String) = LiveItem.Assistant(id, "", text, false)

    /** Queues [text] like the composer does: its baseline comes from what is shown and waiting. */
    private fun List<PendingMessage>.queue(items: List<LiveItem>, id: Long, text: String) =
        this + PendingMessage(id, text, PendingMessages.seenBefore(this, items, text))

    @Test
    fun twoQuickSendsStayInOrderAndLeaveOneByOne() {
        var items = listOf<LiveItem>(user("u0", "earlier"), assistant("a0", "ok"))
        var pending = emptyList<PendingMessage>().queue(items, 1, "first").queue(items, 2, "second")
        assertEquals(listOf("first", "second"), pending.map { it.text })

        // Nothing has come back: both wait, in send order.
        assertEquals(listOf(1L, 2L), PendingMessages.unresolved(pending, items).map { it.id })

        // The transcript shows the first prompt: its bubble goes, the second stays where it was.
        items = items + user("u1", "first")
        pending = PendingMessages.unresolved(pending, items)
        assertEquals(listOf(2L), pending.map { it.id })

        items = items + user("u2", "second")
        assertEquals(emptyList<PendingMessage>(), PendingMessages.unresolved(pending, items))
    }

    @Test
    fun equalPromptsAreMatchedOneForOne() {
        var items = listOf<LiveItem>(user("u0", "continue"))
        var pending = emptyList<PendingMessage>().queue(items, 1, "continue").queue(items, 2, "  continue ")
        items = items + user("u1", "continue")
        pending = PendingMessages.unresolved(pending, items)
        assertEquals(listOf(2L), pending.map { it.id })
        items = items + user("u2", "continue")
        assertEquals(emptyList<PendingMessage>(), PendingMessages.unresolved(pending, items))
    }

    @Test
    fun aPromptAlreadyInTheChatDoesNotCountAsItsArrival() {
        val items = listOf<LiveItem>(user("u0", "run the tests"))
        val pending = emptyList<PendingMessage>().queue(items, 1, "run the tests")
        assertEquals(listOf(1L), PendingMessages.unresolved(pending, items).map { it.id })
    }

    @Test
    fun olderMessagesLoadedLaterDoNotResolveAWaitingPrompt() {
        val items = listOf<LiveItem>(user("u5", "later"))
        val pending = emptyList<PendingMessage>().queue(items, 1, "hello")
        val older = listOf<LiveItem>(user("u1", "hello")) + items
        val rebased = PendingMessages.rebase(pending, items, older)
        assertEquals(listOf(1L), PendingMessages.unresolved(rebased, older).map { it.id })
        // Its own arrival still counts afterwards.
        assertEquals(emptyList<PendingMessage>(), PendingMessages.unresolved(rebased, older + user("u6", "hello")))
    }

    @Test
    fun aFailedSendStaysAndLaterEqualPromptsStopWaitingForIt() {
        val items = emptyList<LiveItem>()
        var pending = emptyList<PendingMessage>().queue(items, 1, "again").queue(items, 2, "again")
        pending = PendingMessages.fail(pending, 1)
        assertEquals(listOf(PendingState.FAILED, PendingState.SENDING), pending.map { it.state })
        // One "again" arrives: it is the second prompt's, the failed one never reached the host.
        val arrived = listOf<LiveItem>(user("u1", "again"))
        assertEquals(listOf(1L), PendingMessages.unresolved(pending, arrived).map { it.id })
    }

    @Test
    fun longPromptsMatchTheirCutTranscriptText() {
        val long = "word ".repeat(5000)
        val items = emptyList<LiveItem>()
        val pending = emptyList<PendingMessage>().queue(items, 1, long)
        val cut = listOf<LiveItem>(user("u1", long.take(16000).trim()))
        assertEquals(emptyList<PendingMessage>(), PendingMessages.unresolved(pending, cut))
    }
}

class PendingAttachmentsTest {
    private fun user(id: String, text: String) = LiveItem.User(id, "", text, 0)

    private val uploaded = "/home/dev/.cache/motty/uploads/2027-01-01/1a2b3c4d/notes.txt"

    @Test
    fun aPromptWithAnImageMatchesItsChipInTheTranscript() {
        val items = emptyList<LiveItem>()
        val pending = listOf(PendingMessage(1, "what is this?", PendingMessages.seenBefore(emptyList(), items, "what is this?")))
        // Claude Code writes the attached image as "[Image #n]" in front of the typed text.
        val shown = listOf<LiveItem>(user("u1", "[Image #3] what is this?"))
        assertEquals(emptyList<PendingMessage>(), PendingMessages.unresolved(pending, shown))
    }

    @Test
    fun aPromptWithAFileMatchesItsPathInTheTranscript() {
        val pending = listOf(PendingMessage(1, "summarize", 0))
        val shown = listOf<LiveItem>(user("u1", "$uploaded summarize"))
        assertEquals(emptyList<PendingMessage>(), PendingMessages.unresolved(pending, shown))
    }

    @Test
    fun anImageOnlyPromptMatchesItsChipAlone() {
        val pending = listOf(PendingMessage(1, "", 0, attachments = listOf(Attachment("content://x/1", "a.png", 10, true))))
        assertEquals(listOf(1L), PendingMessages.unresolved(pending, emptyList()).map { it.id })
        assertEquals(emptyList<PendingMessage>(), PendingMessages.unresolved(pending, listOf(user("u1", "[Image #1]"))))
    }

    @Test
    fun aPromptThatMentionsUploadsInItsTextStillNeedsItsOwnArrival() {
        val items = listOf<LiveItem>(user("u0", "how big is ~/.cache/motty/uploads?"))
        val pending = listOf(PendingMessage(1, "how big is ~/.cache/motty/uploads?", PendingMessages.seenBefore(emptyList(), items, "how big is ~/.cache/motty/uploads?")))
        assertEquals(listOf(1L), PendingMessages.unresolved(pending, items).map { it.id })
    }

    @Test
    fun aFailedUploadKeepsItsReason() {
        val pending = PendingMessages.fail(listOf(PendingMessage(1, "look", 0, upload = UploadProgress(0, 1, "a.png", 5, 10))), 1, "Too large")
        assertEquals(PendingState.FAILED, pending.single().state)
        assertEquals("Too large", pending.single().error)
        assertEquals(null, pending.single().upload)
    }
}
