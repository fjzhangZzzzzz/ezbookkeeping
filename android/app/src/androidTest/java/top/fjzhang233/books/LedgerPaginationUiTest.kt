package top.fjzhang233.books

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.net.InetAddress
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class LedgerPaginationUiTest {
    @get:Rule val compose = createEmptyComposeRule()

    private class PausedPage {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        val responseReleased = CountDownLatch(1)
    }

    @Test fun mainLedgerAppendsRetriesAndRejectsResponsesFromAnEarlierSnapshot() {
        assumeTrue(BuildConfig.DEBUG && BuildConfig.API_BASE_URL == "http://127.0.0.1:18096")
        val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
        val month = YearMonth.from(today)
        val time = BooksApi.dayBounds(today.toString()).first
        val previousMonthTime = BooksApi.monthBounds(month.minusMonths(1).toString()).first + 10
        val monthStart = BooksApi.monthBounds(month.toString()).first * 1_000
        val previousMonthStart = BooksApi.monthBounds(month.minusMonths(1).toString()).first * 1_000
        val cursor2 = time * 1_000 + 70
        val cursor3 = time * 1_000 + 40
        val cursor4 = time * 1_000 + 25
        val cursor5 = time * 1_000 + 10
        val previousMonthCursor = previousMonthTime * 1_000 + 10
        val cursors = CopyOnWriteArrayList<Long>()
        val shouldFail = AtomicBoolean(true)
        val expireNextAppend = AtomicBoolean(false)
        val saved = AtomicBoolean(false)
        val slowFailure = PausedPage()
        val heldPage = AtomicReference<PausedPage?>(slowFailure)
        val interruptedByMonth = PausedPage()
        val interruptedBySave = PausedPage()
        val terminalPage = PausedPage()
        val account = JSONObject().put("id", "1").put("name", "测试账户").put("currency", "CNY")
        val category = JSONObject().put("id", "3").put("parentId", "2").put("name", "午餐").put("type", 2)
        val categories = JSONObject().put("2", JSONArray().put(
            JSONObject().put("id", "2").put("parentId", "0").put("name", "餐饮").put("type", 2)
                .put("subCategories", JSONArray().put(category)),
        ))
        fun entryAt(id: Int, timestamp: Long) = JSONObject().put("id", id.toString()).put("time", timestamp).put("type", 3)
            .put("sourceAmount", 100).put("sourceAccountId", "1").put("sourceAccount", account)
            .put("categoryId", "3").put("category", category)
        fun entry(id: Int) = entryAt(id, time)
        fun pageRows(rows: List<JSONObject>, cursor: Long? = null) =
            JSONObject().put("items", JSONArray(rows)).apply {
                if (cursor != null) put("nextTimeSequenceId", cursor.toString())
            }
        fun page(ids: IntRange, cursor: Long? = null) =
            pageRows(ids.map(::entry), cursor)
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = requireNotNull(request.requestUrl)
                    val result = when (url.encodedPath) {
                        "/api/authorize.json" -> JSONObject().put("token", "synthetic")
                        "/api/v1/accounts/list.json" -> JSONArray().put(account)
                        "/api/v1/transaction/categories/revision.json" -> JSONObject().put("revision", "1")
                        "/api/v1/transaction/categories/list.json" -> categories
                        "/api/v1/family/overview.json" -> JSONObject().put("accounts",
                            JSONArray().put(JSONObject().put("id", "1").put("ownerId", "7")))
                        "/api/v1/users/profile/get.json" -> JSONObject()
                        "/api/v1/transaction/tags/list.json", "/api/v1/transaction/tags/groups/list.json",
                        "/api/v1/users/external_auth/list.json" -> JSONArray()
                        "/api/v1/transactions/amounts/daily.json" -> JSONArray().put(
                            JSONObject().put("date", today.toString()).put("amounts", JSONArray().put(
                                JSONObject().put("currency", "CNY").put("incomeAmount", 0).put("expenseAmount", 6500),
                            )),
                        )
                        "/api/v1/transactions/list.json" -> {
                            val after = url.queryParameter("max_time")?.toLong()
                            if (after != null && after in listOf(cursor2, cursor3, cursor4, cursor5, previousMonthCursor)) cursors.add(after)
                            if (after == cursor5) {
                                terminalPage.arrived.countDown()
                                terminalPage.release.await(15, TimeUnit.SECONDS)
                                terminalPage.responseReleased.countDown()
                            }
                            when {
                                url.queryParameter("min_time")?.toLong() == previousMonthStart && after == previousMonthCursor -> page(331..360)
                                url.queryParameter("min_time")?.toLong() == previousMonthStart -> pageRows((301..330).map { entryAt(it, previousMonthTime) }, previousMonthCursor)
                                url.queryParameter("min_time")?.toLong() != monthStart -> page(IntRange.EMPTY)
                                after == cursor2 -> {
                                    heldPage.getAndSet(null)?.let { pause ->
                                        pause.arrived.countDown()
                                        pause.release.await(15, TimeUnit.SECONDS)
                                        pause.responseReleased.countDown()
                                    }
                                    if (expireNextAppend.getAndSet(false)) {
                                        return MockResponse().setResponseCode(401)
                                            .setBody("""{"success":false,"errorCode":202002}""")
                                    }
                                    if (shouldFail.getAndSet(false)) {
                                        return MockResponse().setResponseCode(500).setBody("""{"success":false}""")
                                    }
                                    page(131..160, cursor3)
                                }
                                after == cursor3 -> page(IntRange.EMPTY, cursor4)
                                after == cursor4 -> page(161..165, cursor5)
                                after == cursor5 -> page(IntRange.EMPTY)
                                saved.get() -> page(999..999)
                                else -> page(101..130, cursor2)
                            }
                        }
                        "/api/v1/transactions/add.json" -> entry(999).also { saved.set(true) }
                        "/api/logout.json" -> true
                        else -> return MockResponse().setResponseCode(404).setBody("""{"success":false}""")
                    }
                    return MockResponse().setBody(JSONObject().put("success", true).put("result", result).toString())
                }
            }
            server.start(InetAddress.getByName("127.0.0.1"), 18096)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var model: BooksModel
                scenario.onActivity {
                    model = ViewModelProvider(it)[BooksModel::class.java]
                    model.updateInstantEntry(false)
                    if (model.token != null) model.forgetLocal()
                    model.login("synthetic", "synthetic", "")
                }
                val list = compose.onNodeWithTag("ledger-list")
                fun waitRows(size: Int) {
                    try {
                        compose.waitUntil(12_000) { !model.busy && model.transactions.size == size }
                    } catch (failure: Throwable) {
                        throw AssertionError("Timed out waiting for $size ledger rows: rows=${model.transactions.size}, cursor=${model.ledgerNextCursor}, appending=${model.ledgerAppending}, appendFailed=${model.ledgerAppendFailed}, busy=${model.busy}, cursors=${cursors.toList()}", failure)
                    }
                }
                fun scrollTo(id: Int) = list.performScrollToNode(hasTestTag("transaction-$id"))
                try {
                    waitRows(30)
                    compose.onNodeWithTag("ledger-month-expense").assertTextEquals("65.00")
                    assertTrue(cursors.isEmpty())
                    scrollTo(127)
                    assertTrue(slowFailure.arrived.await(5, TimeUnit.SECONDS))
                    val pendingAppendGeneration = model.ledgerAppendGeneration
                    scenario.onActivity { model.resume() }
                    assertTrue("A foreground resume inside the session refresh cooldown must keep the active page request", model.ledgerAppending)
                    assertEquals(pendingAppendGeneration, model.ledgerAppendGeneration)
                    repeat(3) { list.performTouchInput { swipeUp(durationMillis = 150) } }
                    assertEquals(listOf(cursor2), cursors.toList())
                    slowFailure.release.countDown()
                    compose.waitUntil(12_000) { model.ledgerAppendFailed }
                    val anchor = compose.onNodeWithTag("transaction-127")
                    anchor.assertIsDisplayed()
                    assertEquals(listOf(cursor2), cursors.toList())
                    val retry = compose.onNodeWithText("加载失败，重试")
                    list.performScrollToNode(hasText("加载失败，重试"))
                    val anchorTop = anchor.fetchSemanticsNode().boundsInRoot.top
                    retry.performClick()
                    waitRows(60)
                    assertEquals(anchorTop, anchor.fetchSemanticsNode().boundsInRoot.top, 1f)
                    scrollTo(159)
                    waitRows(65)
                    heldPage.set(terminalPage)
                    scrollTo(165)
                    assertTrue(terminalPage.arrived.await(5, TimeUnit.SECONDS))
                    val lastRow = compose.onNodeWithTag("transaction-165")
                    val lastRowTop = lastRow.fetchSemanticsNode().boundsInRoot.top
                    compose.onNodeWithTag("ledger-appending").assertIsDisplayed()
                    terminalPage.release.countDown()
                    assertTrue(terminalPage.responseReleased.await(5, TimeUnit.SECONDS))
                    compose.waitUntil(12_000) { !model.ledgerAppending && !model.hasMoreTransactions }
                    assertEquals("The last visible row stays anchored when an empty terminal page removes the spinner", lastRowTop,
                        lastRow.fetchSemanticsNode().boundsInRoot.top, 1f)
                    assertEquals(listOf(cursor2, cursor2, cursor3, cursor4, cursor5), cursors.toList())
                    assertEquals((101..165).map(Int::toString), model.transactions.map { it.id() })
                    compose.onNodeWithText("加载失败，重试").assertDoesNotExist()
                    list.performScrollToNode(hasTestTag("ledger-month-expense"))
                    compose.onNodeWithTag("ledger-month-expense").assertTextEquals("65.00")

                    heldPage.set(interruptedByMonth)
                    scenario.onActivity { model.retryLedgerRefresh() }
                    waitRows(30)
                    scrollTo(127)
                    assertTrue(interruptedByMonth.arrived.await(5, TimeUnit.SECONDS))
                    val monthAppendCompletion = model.ledgerAppendCompletionCount
                    val cursorsBeforeMonthSwitch = cursors.toList()
                    val otherMonth = month.minusMonths(1).toString()
                    scenario.onActivity { model.changeLedgerMonth(otherMonth) }
                    compose.waitUntil(12_000) { model.ledgerMonth == otherMonth && !model.busy && model.transactions.size == 30 }
                    compose.waitUntil(5_000) { model.ledgerAppendCompletionCount > monthAppendCompletion }
                    interruptedByMonth.release.countDown()
                    assertTrue(interruptedByMonth.responseReleased.await(5, TimeUnit.SECONDS))
                    compose.waitForIdle()
                    assertEquals((301..330).map(Int::toString), model.transactions.map { it.id() })
                    assertFalse(model.ledgerAppending)
                    assertEquals("The previous month's near-end layout must not prefetch the newly published month", cursorsBeforeMonthSwitch, cursors.toList())

                    heldPage.set(interruptedBySave)
                    scenario.onActivity { model.changeLedgerMonth(month.toString()) }
                    waitRows(30)
                    scrollTo(127)
                    assertTrue(interruptedBySave.arrived.await(5, TimeUnit.SECONDS))
                    val saveAppendCompletion = model.ledgerAppendCompletionCount
                    compose.onNodeWithTag("add-transaction").performClick()
                    compose.onNodeWithTag("entry-key-1").performClick()
                    compose.onNodeWithTag("entry-key-保存").performClick()
                    compose.waitUntil(12_000) { saved.get() && model.transactions.singleOrNull()?.id() == "999" }
                    compose.waitUntil(5_000) { model.ledgerAppendCompletionCount > saveAppendCompletion }
                    interruptedBySave.release.countDown()
                    assertTrue(interruptedBySave.responseReleased.await(5, TimeUnit.SECONDS))
                    compose.waitForIdle()
                    assertEquals(listOf("999"), model.transactions.map { it.id() })
                    assertFalse(model.hasMoreTransactions)
                    assertFalse(model.ledgerAppendFailed)

                    saved.set(false)
                    scenario.onActivity { model.retryLedgerRefresh() }
                    waitRows(30)
                    expireNextAppend.set(true)
                    scenario.onActivity {
                        assertTrue(model.canAppendLedger)
                        model.loadMore()
                    }
                    compose.waitUntil(12_000) { model.token == null && model.error.contains("重新登录") }
                } finally {
                    slowFailure.release.countDown()
                    interruptedByMonth.release.countDown()
                    interruptedBySave.release.countDown()
                    terminalPage.release.countDown()
                    scenario.onActivity { model.forgetLocal() }
                }
            }
        }
    }
}
