package com.kyrope.ahr.core

import org.junit.Assert.*
import org.junit.Test

class ChatActivityPresentationTest {
    private fun call(id: String, name: String, args: String = "{}") = ToolCallData(id, name, args)
    private fun assistant(vararg calls: ToolCallData) = ChatMessage(Role.ASSISTANT, toolCalls = calls.toList())
    private fun result(id: String, text: String, error: Boolean = false) = ChatMessage(Role.TOOL, text, toolCallId = id, isError = error)

    @Test fun activityInterleavesThoughtsCommentaryAndRepeatedToolsWithoutIncludingTheAnswer() {
        val first = call("first", "web_search")
        val second = call("second", "web_search")
        val third = call("third", "web_fetch")
        val messages = listOf(
            ChatMessage(Role.ASSISTANT, "Let me search", thinking = "Think first", toolCalls = listOf(first), id = "a"), result("first", "Results"),
            ChatMessage(Role.ASSISTANT, "Compare another source", thinking = "Think again", toolCalls = listOf(second), id = "b"), result("second", "More results"),
            ChatMessage(Role.ASSISTANT, "Let me read the detail", thinking = "Choose a page", toolCalls = listOf(third), id = "c"), result("third", "Page"),
            ChatMessage(Role.ASSISTANT, "Final answer", thinking = "Synthesize", id = "d"))
        val entries = ChatActivityPresentation.timeline(messages)
        assertEquals(listOf("Think first", "Let me search", "web_search", "Think again", "Compare another source", "web_search", "Choose a page", "Let me read the detail", "web_fetch", "Synthesize"), entries.map { entry ->
            when (entry) {
                is ChatActivityPresentation.Entry.Thought -> entry.text
                is ChatActivityPresentation.Entry.Commentary -> entry.text
                is ChatActivityPresentation.Entry.ToolLike -> entry.call.name
            }
        })
        assertEquals(entries.size, entries.map { it.key }.toSet().size)
        assertTrue(entries.filterIsInstance<ChatActivityPresentation.Entry.ToolLike>().all { it.result != null })
    }

    @Test fun inFlightThoughtAndCommentaryPrecedeTheToolWhileItsDatabaseRowIsPending() {
        val pending = call("pending", "web_search")
        val entries = ChatActivityPresentation.timeline(emptyList(), listOf(pending), "Think before searching", "stream", "Let me search")
        assertTrue(entries[0] is ChatActivityPresentation.Entry.Thought)
        assertTrue(entries[1] is ChatActivityPresentation.Entry.Commentary)
        assertEquals(pending, (entries[2] as ChatActivityPresentation.Entry.ToolLike).call)
    }

    @Test fun aSearchIsItsOwnRowCarryingItsResultsAndThePagesItReadItself() {
        val search = call("s", "web_search")
        val text = "1. Example report\n   https://example.com/report\n   snippet\n2. Second report\n   https://www.second.test/story?utm_source=x\n   snippet\n" +
            "Passages from pages read for this search (best matches for the query):\n" +
            "[read 1] Example report\n   https://example.com/report\n   > passage\n[read 2] Third\n   https://third.test/a\n   > passage\n"
        val entries = ChatActivityPresentation.timeline(listOf(
            assistant(search), result("s", text),
            assistant(call("f", "web_fetch", """{"url":"https://third.test/a"}""")), result("f", "Article"),
        ))
        assertEquals(listOf("WebSearch", "PagesRead"), entries.map { it::class.simpleName })
        val found = (entries[0] as ChatActivityPresentation.Entry.WebSearch).also {
            assertEquals(listOf("Example report", "Second report"), it.found.map { source -> source.title })
            assertEquals(listOf("example.com", "second.test"), it.found.map { source -> source.host })
            assertEquals("https://www.second.test/story?utm_source=x", it.found[1].url)
            assertEquals(listOf("example.com", "third.test"), it.read.map { source -> source.host })
            assertTrue(it.read.all { source -> source.read })
        }
        assertEquals("s", found.call.id)
        // A page the search only read itself is still named when a later read opens it.
        assertEquals(listOf("Third"), (entries[1] as ChatActivityPresentation.Entry.PagesRead).pages.map { it.title })
        // A search that failed has nothing to show.
        val failed = ChatActivityPresentation.timeline(listOf(assistant(search), result("s", text, error = true)))
            .single() as ChatActivityPresentation.Entry.WebSearch
        assertTrue(failed.found.isEmpty() && failed.read.isEmpty())
    }

    @Test fun consecutiveReadsBecomeOneRowAcrossRequestsUntilSomethingElseIntervenes() {
        val search = call("s", "web_search")
        val first = call("f1", "web_fetch", """{"url":"https://example.com/report#section"}""")
        val second = call("f2", "web_fetch", """{"url":"https://third.test/a"}""")
        val browsed = call("b1", "browser_read", """{"url":"https://browser.test/page"}""")
        val last = call("f3", "web_fetch", """{"url":"https://example.com/report"}""")
        fun read(id: String, url: String, text: String) = result(id, text).copy(generation = GenerationMetadata(
            research = ResearchReceipt(pageUrl = url, pageRead = true)))
        val entries = ChatActivityPresentation.timeline(listOf(
            assistant(search), result("s", "1. Example report\n   https://example.com/report\n   snippet"),
            ChatMessage(Role.ASSISTANT, thinking = "Open the report", toolCalls = listOf(first)),
            read("f1", "https://example.com/report", "Article"),
            assistant(second), read("f2", "https://third.test/a", "Third article"),
            assistant(browsed), read("b1", "https://browser.test/page", "Title: Browser page\nBody"),
            assistant(call("other", "read_file")), result("other", "file"),
            assistant(last), read("f3", "https://example.com/report", "Article"),
        ))
        assertEquals(listOf("WebSearch", "Thought", "PagesRead", "Tool", "PagesRead"), entries.map { it::class.simpleName })
        val rows = entries.filterIsInstance<ChatActivityPresentation.Entry.PagesRead>()
        assertEquals(listOf("Example report", "third.test", "Browser page"), rows[0].pages.map { it.title })
        assertEquals(listOf("example.com", "third.test", "browser.test"), rows[0].pages.map { it.host })
        assertEquals(listOf("f1", "f2", "b1"), rows[0].calls.map { it.id })
        assertEquals(listOf("f1", "f2", "b1"), rows[0].results.map { it?.toolCallId })
        assertEquals(listOf("Example report"), rows[1].pages.map { it.title })
        assertEquals("read_file", entries.filterIsInstance<ChatActivityPresentation.Entry.Tool>().single().call.name)
    }

    @Test fun aReadThatFailedOrReturnedNoReadableTextIsNotALink() {
        val never = call("f1", "web_fetch", """{"url":"https://example.com/report"}""")
        val failed = call("f2", "web_fetch", """{"url":"https://third.test/a"}""")
        val unsafe = call("f3", "web_fetch", """{"url":"file:///secret"}""")
        val unknown = call("f4", "web_fetch", "not json")
        val entries = ChatActivityPresentation.timeline(listOf(
            assistant(never), result("f1", "[no readable text]"),
            assistant(failed), result("f2", "HTTP 429", error = true),
            assistant(unsafe), result("f3", "Article"),
            assistant(unknown), result("f4", "Article"),
        ))
        val row = entries.single() as ChatActivityPresentation.Entry.PagesRead
        assertTrue(row.pages.isEmpty())
        assertEquals(3, row.results.count { it != null && !it.isError })
        // One row while the reads are still in flight, and when the turn was cut short.
        val pending = ChatActivityPresentation.timeline(listOf(assistant(never), assistant(failed)), listOf(failed))
        assertEquals(1, pending.filterIsInstance<ChatActivityPresentation.Entry.PagesRead>().size)
        val interrupted = ChatActivityPresentation.timeline(listOf(assistant(never)))
            .single() as ChatActivityPresentation.Entry.PagesRead
        assertTrue(interrupted.pages.isEmpty() && interrupted.result == null)
    }

    @Test fun sourcesComeOnlyFromSuccessfulMatchingParentCallsAndDeduplicateReadPages() {
        val search = call("s", "web_search")
        val read = call("r", "web_fetch", """{"url":"https://example.com/report#section"}""")
        val messages = listOf(assistant(search), result("s", "1. Example report\n   https://example.com/report\n   snippet https://unrelated.test\n2. Second report\n   https://second.test/story\n   snippet"),
            assistant(read), result("r", "Article text"),
            assistant(call("failed", "web_search")), result("failed", "1. Failure\nhttps://failure.test", true),
            result("orphan", "1. Orphan\nhttps://orphan.test"),
            assistant(call("binary", "web_fetch", """{"url":"https://binary.test"}""")), result("binary", "[binary content: image/png, 10 bytes]"),
            ChatMessage(Role.ASSISTANT, toolCallId = "child", toolCalls = listOf(call("inner", "web_search"))), result("inner", "1. Nested\nhttps://nested.test"))
        val sources = ChatActivityPresentation.sources(messages)
        assertEquals(listOf("example.com", "second.test"), sources.map { it.host })
        assertEquals("Example report", sources[0].title)
        assertTrue(sources[0].read); assertFalse(sources[1].read)
    }

    @Test fun unsafeOrMalformedUrlsAndUnfinishedCallsNeverBecomeSources() {
        val messages = listOf(assistant(call("s", "web_search")), result("s", "1. Unsafe\n javascript:alert(1)\n2. File\n file:///secret\n3. Credentials\n https://user:password@example.com\n4. Broken\n https://\n5. Valid\n https://valid.test/story\n"),
            assistant(call("pending", "web_fetch", """{"url":"https://pending.test"}""")),
            assistant(call("invalid", "web_fetch", "not json")), result("invalid", "Page"))
        assertEquals(listOf("https://valid.test/story"), ChatActivityPresentation.sources(messages).map { it.url })
    }

    @Test fun phaseKeepsCommittedCallsActiveUntilTheirResultAndDoesNotReviveFinishedCalls() {
        val search = call("s", "web_search"); val read = call("r", "web_fetch")
        val first = listOf(assistant(search))
        assertEquals(search, ChatActivityPresentation.activeCall(first, emptyList()))
        val complete = first + result("s", "No results")
        assertNull(ChatActivityPresentation.activeCall(complete, listOf(search)))
        assertEquals(read, ChatActivityPresentation.activeCall(complete, listOf(read)))
        val failed = complete + assistant(read) + result("r", "Failed", true)
        assertNull(ChatActivityPresentation.activeCall(failed, emptyList()))
        assertEquals(listOf(false, true), ChatActivityPresentation.steps(failed).map { it.failed })
        assertTrue(ChatActivityPresentation.steps(failed).all { it.finished })
    }

    @Test fun memorySavedFeedbackRequiresASuccessfulRememberResult() {
        val remember = call("m", "remember")
        assertTrue(ChatActivityPresentation.savedMemory(listOf(assistant(remember), result("m", "Saved to global memory."))))
        assertFalse(ChatActivityPresentation.savedMemory(listOf(assistant(remember), result("m", "Memory is off", true))))
        assertFalse(ChatActivityPresentation.savedMemory(listOf(assistant(call("s", "web_search")), result("s", "ok"))))
        assertFalse(ChatActivityPresentation.savedMemory(listOf(result("m", "orphan result"))))
    }

    @Test fun memoryReceiptsOnlyExposeIdsFromSuccessfulMatchingRememberCalls() {
        val messages = listOf(assistant(call("m", "remember")), result("m", "Saved.\n[memory_id:abc-123]"),
            assistant(call("f", "remember")), result("f", "[memory_id:failed]", true),
            result("orphan", "[memory_id:orphan]"), assistant(call("s", "web_search")), result("s", "[memory_id:search]"))
        assertEquals(setOf("abc-123"), ChatActivityPresentation.savedMemoryIds(messages))
        assertTrue(ChatActivityPresentation.savedMemoryIds(listOf(assistant(call("old", "remember")), result("old", "Saved to global memory."))).isEmpty())
    }

    @Test fun emptyBlockedAndDuplicatePageAttemptsNeverBecomeAdditionalReads() {
        val messages = listOf(assistant(call("s", "web_search")), result("s", "[sources this turn: 10/20, 10 remaining; pages read: 0/2 required]"),
            assistant(call("a", "web_fetch", """{"url":"https://read.test/a#one"}""")), result("a", "Article"),
            assistant(call("b", "browser_read", """{"url":"https://read.test/a#two"}""")), result("b", "Article"),
            assistant(call("empty", "web_fetch", """{"url":"https://read.test/empty"}""")), result("empty", "[no readable text]"),
            assistant(call("blocked", "browser_read", """{"url":"https://read.test/blocked"}""")), result("blocked", "Just a moment..."),
            assistant(call("failed", "web_fetch", """{"url":"https://read.test/failed"}""")), result("failed", "HTTP 429", true))
        assertEquals(1, ChatActivityPresentation.sources(messages).count { it.read })
    }

    @Test fun researchReceiptsSurviveSavedHistory() {
        val receipt = ResearchReceipt(88, 100, 4, 8, "https://read.test/a", true, "Tavily Extract")
        val metadata = GenerationMetadata(research = receipt)
        assertEquals(receipt, GenerationMetadata.decode(GenerationMetadata.encode(metadata)).research)
    }

    @Test fun orderedActivitySegmentsSurviveSavedHistory() {
        val segments = listOf(
            ActivitySegment(ActivitySegmentKind.REASONING, "First thought", 120),
            ActivitySegment(ActivitySegmentKind.TEXT, "Visible commentary"),
            ActivitySegment(ActivitySegmentKind.REASONING, "Renewed thought", 80),
        )
        val metadata = GenerationMetadata(activitySegments = segments)
        assertEquals(segments, GenerationMetadata.decode(GenerationMetadata.encode(metadata)).activitySegments)
    }

    @Test fun adjacentLiveChunksMergeWithoutCrossingACommentaryBoundary() {
        val merged = mergeActivitySegments(listOf(
            ActivitySegment(ActivitySegmentKind.REASONING, "First "),
            ActivitySegment(ActivitySegmentKind.REASONING, "thought", 20),
            ActivitySegment(ActivitySegmentKind.TEXT, "Commentary"),
            ActivitySegment(ActivitySegmentKind.REASONING, "Renewed thought", 30),
        ))

        assertEquals(
            listOf(
                ActivitySegment(ActivitySegmentKind.REASONING, "First thought", 20),
                ActivitySegment(ActivitySegmentKind.TEXT, "Commentary"),
                ActivitySegment(ActivitySegmentKind.REASONING, "Renewed thought", 30),
            ),
            merged,
        )
    }

    @Test fun renewedReasoningGetsItsOwnBlockWithoutRepullingCommentary() {
        val search = call("search", "web_search")
        val parent = ChatMessage(
            role = Role.ASSISTANT,
            text = "Visible commentary",
            thinking = "legacy flat thought",
            toolCalls = listOf(search),
            id = "parent",
            generation = GenerationMetadata(activitySegments = listOf(
                ActivitySegment(ActivitySegmentKind.REASONING, "First thought", 120),
                ActivitySegment(ActivitySegmentKind.TEXT, "Visible commentary"),
                ActivitySegment(ActivitySegmentKind.REASONING, "Renewed thought", 80),
            )),
        )
        val entries = ChatActivityPresentation.timeline(listOf(parent))
        assertEquals(
            listOf("First thought", "Visible commentary", "Renewed thought", "web_search"),
            entries.map { entry ->
                when (entry) {
                    is ChatActivityPresentation.Entry.Thought -> entry.text
                    is ChatActivityPresentation.Entry.Commentary -> entry.text
                    is ChatActivityPresentation.Entry.ToolLike -> entry.call.name
                }
            },
        )
        assertEquals(
            listOf(120L, 80L),
            entries.filterIsInstance<ChatActivityPresentation.Entry.Thought>().map { it.milliseconds },
        )
    }

    @Test fun finalAnswerTextStaysOutsideTheActivityEvenWhenReasoningIsSegmented() {
        val parent = ChatMessage(
            role = Role.ASSISTANT,
            text = "The final answer",
            id = "answer",
            generation = GenerationMetadata(activitySegments = listOf(
                ActivitySegment(ActivitySegmentKind.REASONING, "Last thought", 75),
                ActivitySegment(ActivitySegmentKind.TEXT, "The final answer"),
            )),
        )
        val entries = ChatActivityPresentation.timeline(listOf(parent))
        assertEquals(1, entries.size)
        assertEquals("Last thought", (entries.single() as ChatActivityPresentation.Entry.Thought).text)
    }

    @Test fun liveRenewedReasoningStaysSeparateFromEarlierLiveCommentary() {
        val pending = call("pending", "shell", """{"command":"pwd"}""")
        val entries = ChatActivityPresentation.timeline(
            messages = emptyList(),
            running = listOf(pending),
            streamingSegments = listOf(
                ActivitySegment(ActivitySegmentKind.REASONING, "First thought"),
                ActivitySegment(ActivitySegmentKind.TEXT, "Visible commentary"),
                ActivitySegment(ActivitySegmentKind.REASONING, "Renewed thought"),
            ),
        )
        assertEquals(
            listOf("First thought", "Visible commentary", "Renewed thought", "shell"),
            entries.map { entry ->
                when (entry) {
                    is ChatActivityPresentation.Entry.Thought -> entry.text
                    is ChatActivityPresentation.Entry.Commentary -> entry.text
                    is ChatActivityPresentation.Entry.ToolLike -> entry.call.name
                }
            },
        )
    }

    @Test fun aTurnReadsAsProseThenWorkThenProse() {
        val search = call("search", "web_search")
        val messages = listOf(
            ChatMessage(Role.ASSISTANT, "Let me check the repo.", toolCalls = listOf(search), id = "a"), result("search", "ok"),
            ChatMessage(Role.ASSISTANT, "Done, here is the summary.", id = "b"),
        )
        val rounds = ChatActivityPresentation.roundEntries(messages)
        assertEquals(setOf("a", "b"), rounds.keys)
        assertEquals(listOf("Let me check the repo."), rounds["a"].orEmpty()
            .filterIsInstance<ChatActivityPresentation.Entry.Commentary>().map { it.text })
        // The final answer is drawn on its own below the turn, not as prose inside it.
        assertTrue(rounds["b"].orEmpty().none { it is ChatActivityPresentation.Entry.Commentary })
        // The blocks of the whole turn alternate between the work and the prose.
        val blocks = ChatActivityPresentation.blocks(rounds.values.flatten())
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is ChatActivityPresentation.Block.Prose)
        assertTrue(blocks[1] is ChatActivityPresentation.Block.Activity)
    }

    @Test fun withinOneRoundTheWordsComeBeforeTheWork() {
        val search = call("search", "web_search")
        val messages = listOf(
            ChatMessage(Role.ASSISTANT, "Let me check the repo.", toolCalls = listOf(search), id = "a"), result("search", "ok"),
        )
        val blocks = ChatActivityPresentation.roundBlocks(ChatActivityPresentation.roundEntries(messages)["a"].orEmpty())
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is ChatActivityPresentation.Block.Prose)
        assertTrue(blocks[1] is ChatActivityPresentation.Block.Activity)
        assertEquals("Let me check the repo.", (blocks[0] as ChatActivityPresentation.Block.Prose).text)
    }

    @Test fun theFinalAnswerStaysOutOfTheProseBlocks() {
        val messages = listOf(ChatMessage(Role.ASSISTANT, "The final answer", id = "answer"))
        val blocks = ChatActivityPresentation.blocks(ChatActivityPresentation.roundEntries(messages).values.flatten())
        assertTrue(blocks.isEmpty())
        assertEquals("answer", ChatActivityPresentation.answerMessageId(messages))
    }

    @Test fun aFinalAnswerWithSegmentedReasoningKeepsOnlyItsThinking() {
        val answer = ChatMessage(
            role = Role.ASSISTANT,
            text = "The final answer",
            id = "answer",
            generation = GenerationMetadata(activitySegments = listOf(
                ActivitySegment(ActivitySegmentKind.REASONING, "Last thought", 75),
                ActivitySegment(ActivitySegmentKind.TEXT, "The final answer"),
            )),
        )
        val entries = ChatActivityPresentation.roundEntries(listOf(answer))["answer"].orEmpty()
        // The words are the answer, which is drawn on its own; only the thinking is a block.
        assertEquals(1, entries.size)
        assertTrue(entries.single() is ChatActivityPresentation.Entry.Thought)
        val blocks = ChatActivityPresentation.roundBlocks(entries)
        assertEquals(1, blocks.size)
        assertTrue(blocks.single() is ChatActivityPresentation.Block.Activity)
    }

    @Test fun aToolStillRunningBelongsToTheLiveBlockNotToTheSavedRound() {
        val search = call("search", "web_search")
        val messages = listOf(ChatMessage(Role.ASSISTANT, "Let me check.", toolCalls = listOf(search), id = "a"))
        val saved = ChatActivityPresentation.roundEntries(messages, listOf(search))["a"].orEmpty()
        assertTrue(saved.none { it is ChatActivityPresentation.Entry.ToolLike })
    }

    @Test fun theAnswerOfATurnWithEarlierRoundsIsStillFound() {
        val search = call("search", "web_search")
        val messages = listOf(
            ChatMessage(Role.ASSISTANT, "Let me check.", toolCalls = listOf(search), id = "a"), result("search", "ok"),
            ChatMessage(Role.ASSISTANT, "Here is the summary.", id = "b"),
        )
        assertEquals("b", ChatActivityPresentation.answerMessageId(messages))
        // The earlier round keeps its prose; the answer does not.
        val rounds = ChatActivityPresentation.roundEntries(messages)
        assertEquals(1, rounds["a"].orEmpty().filterIsInstance<ChatActivityPresentation.Entry.Commentary>().size)
        assertTrue(rounds["b"].orEmpty().none { it is ChatActivityPresentation.Entry.Commentary })
    }

    @Test fun sourceLedgerLimitCapsTheAggregate() {
        val search = call("s", "web_search")
        val text = (1..5).joinToString("\n") { "$it. T$it\n   https://e$it.test/a\n   x" }
        val messages = listOf(assistant(search), result("s", text))
        assertEquals(5, ChatActivityPresentation.sources(messages).size)
        assertEquals(2, ChatActivityPresentation.sources(messages, limit = 2).size)
    }

    @Test fun imageSourcesMapEachDirectImageToItsPage() {
        val fetched = call("f", "web_fetch", """{"url":"https://site.test/red-panda","images":true}""")
        val browsed = call("b", "browser_read", """{"url":"https://site.test/gallery","images":true}""")
        val fetchedText = """
            [images on this page]
            1. Red panda
               image: https://site.test/hero.jpg
               page: https://site.test/red-panda
               source: site.test
        """.trimIndent()
        val browsedText = """
            [images on this page]
            1. Gallery photo
               image: https://cdn.test/photo.jpg
               page: https://site.test/gallery
               source: site.test
        """.trimIndent()
        val messages = listOf(
            assistant(fetched), result("f", fetchedText),
            assistant(browsed), result("b", browsedText),
        )
        assertEquals(
            mapOf(
                "https://site.test/hero.jpg" to "https://site.test/red-panda",
                "https://cdn.test/photo.jpg" to "https://site.test/gallery",
            ),
            ChatActivityPresentation.imageSources(messages),
        )
    }
}
