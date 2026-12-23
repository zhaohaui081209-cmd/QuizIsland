package com.island.quiz

import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.island.quiz.ui.MeTab
import com.island.quiz.ui.QuizTheme
import com.island.quiz.ui.QuestionRichText
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RenderShotTest {

    private fun shoot(name: String, content: @Composable () -> Unit) {
        val rule = createComposeRule()
        rule.setContent { QuizTheme { content() } }
        Thread.sleep(1200)
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val f = File("/home/agentuser/shots/$name")
        f.parentFile?.mkdirs()
        FileOutputStream(f).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        println("SHOT ${f.path} ${f.length()}")
    }

    @Test
    fun richTextFormulas() {
        val q3 = "某人在距塔底 100 米的水平地面上测得塔顶的仰角为 \$15^\\circ\$，则塔高约为（ \$\\tan 15^\\circ\\approx 0.268\$，结果精确到 1 米）（）"
        shoot("rich.png") {
            Column(Modifier.fillMaxWidth()) {
                QuestionRichText(q3, baseFontSize = 18, lineH = 30)
            }
        }
    }

    @Test
    fun meTabLayout() {
        shoot("me.png") {
            MeTab(onOpenReport = {}, onOpenSettings = {}, onOpenCourses = {})
        }
    }
}
