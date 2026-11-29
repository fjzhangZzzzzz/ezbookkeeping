package top.fjzhang233.books

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class LedgerAmountTypographyTest {
    @get:Rule val compose = createComposeRule()

    @Test fun entryAndLedgerAmountsShareTypefaceWeightAndTracking() {
        val styles = AtomicReference<Pair<TextStyle, TextStyle>?>(null)
        val bodyLargeLetterSpacing = AtomicReference<TextUnit?>(null)

        compose.setContent {
            FamilyTheme {
                val entry = ledgerAmountTextStyle(24.sp, 30.sp)
                val row = ledgerAmountTextStyle(16.sp, 20.sp)
                val letterSpacing = MaterialTheme.typography.bodyLarge.letterSpacing
                SideEffect {
                    styles.set(entry to row)
                    bodyLargeLetterSpacing.set(letterSpacing)
                }
                Column {
                    Text("123.45", style = entry)
                    Text("123.45", style = row)
                }
            }
        }

        compose.waitForIdle()
        val (entry, row) = requireNotNull(styles.get())
        val expectedLetterSpacing = requireNotNull(bodyLargeLetterSpacing.get())
        for (style in listOf(entry, row)) {
            assertEquals(FontFamily.Default, style.fontFamily)
            assertEquals(FontWeight.Normal, style.fontWeight)
            assertEquals(expectedLetterSpacing, style.letterSpacing)
        }
        assertEquals(24.sp, entry.fontSize)
        assertEquals(30.sp, entry.lineHeight)
        assertEquals(16.sp, row.fontSize)
        assertEquals(20.sp, row.lineHeight)
    }

    @Test fun longAmountsDoNotOverflowEntryOrLedgerRowsWithEnlargedFont() {
        val entryOverflow = ConcurrentHashMap<Float, Boolean>()
        val rowOverflow = ConcurrentHashMap<Float, Boolean>()
        val amount = "12345678.90"
        val fontScales = listOf(1f, 1.3f)

        compose.setContent {
            FamilyTheme {
                val density = LocalDensity.current
                Column(Modifier.width(360.dp)) {
                    fontScales.forEach { fontScale ->
                        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                            Row(
                                Modifier.fillMaxWidth().height(56.dp).padding(start = 8.dp, end = 12.dp),
                            ) {
                                Spacer(Modifier.size(40.dp))
                                BasicTextField(
                                    value = "",
                                    onValueChange = {},
                                    modifier = Modifier.weight(1f),
                                    textStyle = MaterialTheme.typography.bodyLarge,
                                    singleLine = true,
                                )
                                Text(
                                    amount,
                                    Modifier.padding(start = 8.dp),
                                    style = ledgerAmountTextStyle(24.sp, 30.sp),
                                    maxLines = 1,
                                    onTextLayout = { entryOverflow[fontScale] = it.didOverflowWidth },
                                )
                            }
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                                Spacer(Modifier.size(4.dp))
                                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                                    Text("餐饮", fontSize = 14.sp, maxLines = 1)
                                    Text("备注", fontSize = 11.sp, maxLines = 1)
                                }
                                Text(
                                    amount,
                                    style = ledgerAmountTextStyle(16.sp, 20.sp),
                                    maxLines = 1,
                                    textAlign = TextAlign.End,
                                    onTextLayout = { rowOverflow[fontScale] = it.didOverflowWidth },
                                )
                            }
                        }
                    }
                }
            }
        }

        compose.waitForIdle()
        for (fontScale in fontScales) {
            assertEquals(false, entryOverflow[fontScale])
            assertEquals(false, rowOverflow[fontScale])
        }
    }
}
