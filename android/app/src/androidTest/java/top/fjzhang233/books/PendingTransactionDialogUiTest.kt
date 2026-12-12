package top.fjzhang233.books

import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PendingTransactionDialogUiTest {
    @get:Rule val compose=createComposeRule()
    @Test fun originalAmountAccountMemoAndAttachmentCountAreExplicitRegardlessOfNewEditor(){
        val original=JSONObject("""{"type":3,"sourceAmount":1,"time":1700000000,"sourceAccount":{"name":"原账户","currency":"CNY"},"comment":"原备注","pictureIds":["50"],"tagIds":[]}""")
        var confirmed=0
        compose.setContent{FamilyTheme{Box{Text("新草稿：999.00");PendingTransactionDialog(original,false,"",{}, {confirmed++},null,{fail()})}}}
        compose.onNodeWithText("金额：0.01 CNY").assertIsDisplayed();compose.onNodeWithText("账户：原账户").assertIsDisplayed()
        compose.onNodeWithText("备注：原备注").assertIsDisplayed();compose.onNodeWithText("图片：1 张 · 标签：0 个").assertIsDisplayed()
        compose.onNodeWithTag("confirm-pending-transaction").performClick();compose.runOnIdle{assertEquals(1,confirmed)}
    }
    @Test fun unavailableIdentityAllowsOnlyRefreshAndNeverPosts(){
        var refreshed=0;var posted=0
        compose.setContent{FamilyTheme{PendingTransactionDialog(null,false,"",{refreshed++},{posted++},null,{fail()})}}
        compose.onNodeWithTag("confirm-pending-transaction").assertDoesNotExist()
        compose.onNodeWithTag("refresh-pending-identity").performClick();compose.runOnIdle{assertEquals(1,refreshed);assertEquals(0,posted)}
    }

    @Test fun legacyPendingEditCanBeConfirmedAfterAnOfflineRead() {
        val body = JSONObject("""{"id":"90","type":3,"categoryId":"2","sourceAccountId":"10","sourceAmount":9900,"utcOffset":480,"time":1727528340,"tagIds":[],"pictureIds":[],"comment":"历史账单","hideAmount":false}""")
        val origin = "https://fixture.invalid"
        val store = object : TransactionRequestStorage {
            var value: String? = JSONObject().put("schema", 1).put("origin", origin).put("uid","7")
                .put("path","/api/v1/transactions/modify.json").put("body",body.toString()).put("keepOpen",false).toString()
            override fun read() = value
            override fun write(value:String) = error("恢复不应再写入请求")
            override fun clear() { value = null }
        }
        var reads = 0
        val submission = TransactionSubmission(origin, { SubmissionIdentity("7",setOf("10"),mapOf("10" to SubmissionAccount("默认","CNY"))) },
            {store}, {_,_->error("恢复不应提交修改")}, readTransaction = {
                if (++reads == 1) throw java.io.IOException("offline")
                JSONObject(body.toString()).apply { remove("pictureIds") }
            })
        kotlinx.coroutines.runBlocking { submission.restore() }
        val status = androidx.compose.runtime.mutableStateOf("")
        compose.setContent { FamilyTheme {
            if (submission.needsConfirmation) PendingTransactionDialog(submission.confirmationView(),false,status.value,{},{
                kotlinx.coroutines.runBlocking {
                    try { submission.retry() } catch (_:java.io.IOException) { status.value = "离线" }
                }
            },submission.editReview,{fail()})
        } }
        compose.onNodeWithText("核对线上账单").performClick()
        compose.onNodeWithText("离线").assertIsDisplayed()
        assertNotNull(store.value)
        compose.onNodeWithText("核对线上账单").performClick()
        compose.onNodeWithText("核对上次保存的记录").assertDoesNotExist()
        assertNull(store.value)
        assertEquals(2,reads)
    }
}
