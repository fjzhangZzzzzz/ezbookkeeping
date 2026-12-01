package top.fjzhang233.books

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EntryCategoryPickerUiOfflineTest {
    @get:Rule val compose = createComposeRule()

    @Test fun browsingAndInterruptedTransitionsNeverChangeTheSelectedCategory() {
        val categories = buildList {
            repeat(40) { index ->
                val parent = "p${index + 1}"
                add(JSONObject().put("id", parent).put("parentId", "0").put("type", 2).put("name", "大类${index + 1}").put("displayOrder", index))
                add(JSONObject().put("id", "c${index + 1}").put("parentId", parent).put("type", 2).put("name", "子类${index + 1}"))
            }
        }
        val selected = mutableStateOf("c1")
        val enabled = mutableStateOf(true)
        var selections = 0
        compose.setContent {
            FamilyTheme {
                EntryCategoryPicker(categories, 3, selected.value, enabled.value, onSelect = {
                    selected.value = it.id()
                    selections++
                }, modifier = Modifier.fillMaxWidth().height(500.dp).padding(vertical = 24.dp))
            }
        }
        compose.onNodeWithTag("entry-category-p1")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已展开"))
        compose.onNodeWithTag("entry-category-c1").assertIsSelected()
        compose.onNodeWithTag("entry-category-p6").performClick()
        compose.onNodeWithTag("entry-selected-category").assertTextEquals("已选：大类1 / 子类1")
        compose.runOnIdle { assertEquals(0, selections) }
        compose.onNodeWithTag("entry-category-c6").performClick().assertIsSelected()
        compose.onNodeWithTag("entry-category-c6").performClick()
        compose.runOnIdle { assertEquals(1, selections) }
        compose.onNodeWithTag("entry-selected-category").assertTextEquals("已选：大类6 / 子类6")

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("entry-category-p2").performClick()
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithTag("entry-category-p1").performClick()
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithTag("entry-category-p6").performClick()
        compose.mainClock.advanceTimeBy(300)
        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("entry-category-c6").assertIsSelected()
        compose.onNodeWithTag("entry-category-c1").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, selections) }

        // A scroll that starts over a tile must cancel its click.
        compose.onNodeWithTag("entry-category-p1").performTouchInput {
            down(center)
            moveBy(Offset(0f, -150f), delayMillis = 100)
            up()
        }
        compose.runOnIdle { assertEquals(1, selections) }
        compose.onNodeWithTag("entry-selected-category").assertTextEquals("已选：大类6 / 子类6")
        compose.onNodeWithTag("entry-category-p6")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已展开"))
        compose.onNodeWithTag("entry-category-c6").assertIsDisplayed()
        compose.onNodeWithTag("entry-category-c1").assertDoesNotExist()
        compose.onNodeWithTag("entry-category-grid").performScrollToNode(hasTestTag("entry-category-p6"))
        compose.runOnIdle { enabled.value = false }
        compose.onNodeWithTag("entry-category-p6").assertIsNotEnabled()
    }

    @Test fun absentOriginalCategoryKeepsItsNameInTheSelectionSummary() {
        compose.setContent {
            FamilyTheme {
                EntryCategoryPicker(emptyList(), 3, "42", true, {}, preservedCategoryName = "旧餐饮")
            }
        }
        compose.onNodeWithTag("entry-hidden-original-category").assertTextContains("旧餐饮", substring = true)
        compose.onNodeWithText("请选择分类").assertDoesNotExist()
    }

    @Test fun childrenPanelIsInsertedAfterExpandedParentRow() {
        val categories = buildList {
            repeat(10) { index ->
                val parent = "p${index + 1}"
                add(JSONObject().put("id", parent).put("parentId", "0").put("type", 2).put("name", "大类${index + 1}").put("displayOrder", index))
                add(JSONObject().put("id", "c${index + 1}").put("parentId", parent).put("type", 2).put("name", "子类"))
            }
        }
        compose.setContent {
            FamilyTheme {
                EntryCategoryPicker(
                    categories,
                    transactionType = 3,
                    selectedId = "",
                    enabled = true,
                    onSelect = {},
                    // The production host applies WindowInsets.safeDrawing; reserve the same visual band in this fixture.
                    modifier = Modifier.fillMaxSize().padding(top = 24.dp, bottom = 24.dp)
                )
            }
        }

        compose.onNodeWithTag("entry-category-p6").assertIsDisplayed()
        compose.onNodeWithTag("entry-category-c1").assertIsDisplayed()
        val firstChildTop = compose.onNodeWithTag("entry-category-c1").fetchSemanticsNode().boundsInRoot.top
        val secondRowTop = compose.onNodeWithTag("entry-category-p6").fetchSemanticsNode().boundsInRoot.top
        assertTrue("first row child panel must precede the second parent row", firstChildTop < secondRowTop)

        compose.onNodeWithTag("entry-category-p6").performClick()
        compose.onNodeWithTag("entry-category-c6").assertIsDisplayed()
        val selectedParentTop = compose.onNodeWithTag("entry-category-p6").fetchSemanticsNode().boundsInRoot.top
        val secondChildTop = compose.onNodeWithTag("entry-category-c6").fetchSemanticsNode().boundsInRoot.top
        assertTrue("expanded second row child panel must follow its parent row", secondChildTop > selectedParentTop)
    }
}
