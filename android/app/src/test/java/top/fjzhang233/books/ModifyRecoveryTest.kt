package top.fjzhang233.books

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ModifyRecoveryTest {
    private val path = "/api/v1/transactions/modify.json"
    private val original = JSONObject("""{"id":"900","type":3,"categoryId":"20","time":1727528340,"utcOffset":480,"sourceAmount":9900,"sourceAccountId":"10","comment":"原备注","hideAmount":false,"tagIds":["60"],"pictureIds":["70"]}""")
    private val latest = JSONObject(original.toString()).apply {
        remove("pictureIds")
        put("pictures", org.json.JSONArray("""[{"pictureId":"70"}]"""))
    }
    private var writes = 0
    private var reads = 0
    private val store = object : TransactionRequestStorage {
        var value: String? = null
        override fun read() = value
        override fun write(value: String) { this.value = value }
        override fun clear() { value = null }
    }
    private fun client(writeFailure: Exception = IOException("lost response"), read: () -> JSONObject = { latest }) =
        TransactionSubmission("fixture", { SubmissionIdentity("1", setOf("10")) }, { store },
            { _, _ -> writes++; throw writeFailure }, readTransaction = { id ->
                assertEquals("900", id)
                reads++
                read()
            })

    private suspend fun loseResponse() {
        try { client().submit(path, original, false); fail() } catch (_: IOException) {}
    }
    @Test fun restoredEditReadsCommittedResultWithoutAnotherWrite() = runBlocking {
        loseResponse()
        val restored = client()
        restored.restore()
        restored.retry()
        assertEquals("900", restored.takeAcknowledgedTransaction()!!.id)
        assertNull(store.value)
        assertEquals(1, reads)
        assertEquals(1, writes)
    }
    @Test fun changedCommentNeedsExplicitAcceptanceWithoutOverwriting() = runBlocking {
        loseResponse()
        latest.put("comment", "来自另一设备")
        val restored = client()
        restored.restore()
        try { restored.retry(); fail() } catch (error: IllegalStateException) { assertTrue(error.message!!.contains("备注")) }
        assertNotNull(store.value)
        restored.retry(acceptLatest = true)
        assertEquals("来自另一设备", restored.takeAcknowledgedTransaction()!!.row.getString("comment"))
        assertNull(store.value)
        assertEquals(1, writes)
    }
    @Test fun initialNothingToUpdateReadsAndCompletes() = runBlocking {
        val client = client(ApiFailure(200004, "unchanged", httpStatus = 400))
        client.submit(path, original, false)
        assertFalse(client.needsConfirmation)
        assertEquals(1, reads)
        assertEquals(1, writes)
    }
    @Test fun confirmationTracksChangesBetweenReads() = runBlocking {
        loseResponse()
        latest.put("comment", "新备注")
        val restored = client()
        try { restored.retry(); fail() } catch (_: EditReview) {}
        latest.put("sourceAmount", 8800)
        try { restored.retry(true); fail() } catch (review: EditReview) {
            assertTrue(review.message!!.contains("金额"))
        }
        assertNotNull(store.value)
        restored.retry(true)
        assertNull(store.value)
        assertEquals(1, writes)
    }

    @Test fun missingOriginalAccountStillAllowsReadOnlyRecovery() = runBlocking {
        loseResponse()
        val restored = TransactionSubmission("fixture", { SubmissionIdentity("1", emptySet()) }, { store },
            { _, _ -> error("unexpected write") }, readTransaction = { throw ApiFailure(205001,"missing",httpStatus=400) })
        restored.restore()
        assertEquals(original.id(), restored.confirmationView()!!.id())
        try { restored.retry(); fail() } catch (review: EditReview) { assertTrue(review.unavailable) }
        restored.retry(true)
        assertNull(store.value)
    }

    @Test fun editingMemoPreservesOriginalSecondsTimezoneAndLocation() {
        val row = JSONObject("""{"id":"1","time":1727528349,"utcOffset":60,"geoLocation":{"latitude":30,"longitude":120}}""")
        val edit = JSONObject().put("time",1727528340L).put("utcOffset",480)
        edit.preserveOriginalEditFields(row)
        assertEquals(row.getLong("time"),edit.getLong("time"))
        assertEquals(60,edit.getInt("utcOffset"))
        assertEquals(120,edit.getJSONObject("geoLocation").getInt("longitude"))
        edit.put("time",1727528400L).put("utcOffset",480).preserveOriginalEditFields(row)
        assertEquals(1727528400L,edit.getLong("time"))
        assertEquals(480,edit.getInt("utcOffset"))
    }
    @Test fun transferComparisonCoversBothSidesAndAttachmentIdentity() {
        val request = JSONObject(original.toString()).put("type", 4)
            .put("destinationAccountId", "11").put("destinationAmount", 1300)
        val row = JSONObject(latest.toString()).put("type", 4)
            .put("destinationAccountId", "12").put("destinationAmount", 1301)
            .put("categoryId", "21").put("time", original.getLong("time") + 1).put("utcOffset", 0)
            .put("sourceAccountId","12").put("sourceAmount", 9901).put("hideAmount", true)
            .put("tagIds", org.json.JSONArray("""["61"]""")).put("pictures",org.json.JSONArray("""[{"pictureId":"71"}]"""))
            .put("geoLocation",JSONObject("""{"latitude":30,"longitude":120}"""))
        assertEquals(setOf("转入账户","转入金额","分类","时间","时区","账户","金额","隐藏金额","标签","图片","位置"),
            transactionDifferences(request,row).toSet())
    }
    @Test fun wrongRowAndExpiredSessionCannotReleasePendingEdit() = runBlocking {
        loseResponse()
        val wrong = client { JSONObject(latest.toString()).put("id","901") }
        try { wrong.retry(); fail() } catch (_:IllegalStateException) {}
        val expired = client { throw ApiFailure(401, "expired", sessionExpired=true, httpStatus=401) }
        try { expired.retry(); fail() } catch (error:ApiFailure) { assertTrue(error.sessionExpired) }
        assertNotNull(store.value)
        client().retry()
        assertNull(store.value)
        assertEquals(1,writes)
    }
    @Test fun readFailureRetainsRequestUntilDeletionIsConfirmed() = runBlocking {
        loseResponse()
        var offline = true
        val restored = client {
            if (offline) throw IOException("offline")
            throw ApiFailure(205001, "deleted", httpStatus = 400)
        }
        restored.restore()
        try { restored.retry(); fail() } catch (_: IOException) {}
        assertNotNull(store.value)
        offline = false
        try { restored.retry(); fail() } catch (review: EditReview) { assertTrue(review.unavailable) }
        restored.retry(acceptLatest = true)
        assertNull(store.value)
        assertNull(restored.takeAcknowledgedTransaction())
        assertEquals(1, writes)
    }
}
