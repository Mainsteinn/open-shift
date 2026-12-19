package dev.mainstein.convorra

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.mainstein.convorra.ui.Actions
import dev.mainstein.convorra.ui.MainScreen
import dev.mainstein.convorra.ui.ConvorraTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every page in light and dark so the interface can be reviewed without a device. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private fun model(): AppModel {
        val m = AppModel(ApplicationProvider.getApplicationContext<Application>())
        val files = listOf(
            "Annual report.docx" to 2_481_220L, "Contract.pdf" to 812_004L, "Budget 2027.xlsx" to 145_330L,
            "IMG_2041.heic" to 3_920_118L, "Holiday.mov" to 418_221_904L, "Interview.wav" to 61_005_312L,
        )
        files.forEachIndexed { n, (name, size) -> m.items += Item(n.toLong(), Uri.parse("content://x/$n"), name, size) }
        m.items[0].apply { status = Status.Done; progress = 1f }
        m.items[2].apply { status = Status.Running; progress = 0.62f }
        m.items[3].apply { status = Status.Running; progress = 0.35f }
        m.mergeList += MergeFile(Uri.parse("content://x/a"), "Contract.pdf", 812_004L)
        m.mergeList += MergeFile(Uri.parse("content://x/b"), "IMG_2041.heic", 3_920_118L)
        m.history += HistoryEntry("Annual report.pdf", "docx", "pdf", "pdf", Uri.parse("content://x/h"), 1_797_000_000_000L)
        return m
    }

    private fun all(prefix: String) {
        val m = model()
        val a = Actions({}, {}, {}, {}, {}, {}, {}, {}, "1.0.3")
        var dark by mutableStateOf(false)
        compose.setContent { ConvorraTheme(dark) { MainScreen(m, a) } }
        for (d in listOf(false, true)) {
            dark = d
            for (page in listOf("convert", "edit", "pdf", "history", "settings")) {
                m.page = page
                compose.waitForIdle()
                compose.onRoot().captureRoboImage("build/outputs/roborazzi/$prefix-${if (d) "dark" else "light"}-$page.png")
            }
        }
    }

    @Test @Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
    fun phone() = all("phone")

    @Test @Config(sdk = [35], qualifiers = "w1000dp-h700dp-xhdpi")
    fun tablet() = all("tablet")
}
