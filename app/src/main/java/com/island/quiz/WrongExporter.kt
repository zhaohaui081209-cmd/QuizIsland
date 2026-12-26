package com.island.quiz

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.island.quiz.data.QuestionDto
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 错题本导出：长图 PNG / Word docx（均保存到系统下载目录，纯本地无依赖） */
object WrongExporter {

    private fun stamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmm", Locale.CHINA).format(Date())

    // ================= 图片导出 =================
    fun exportImage(context: Context, questions: List<QuestionDto>): Uri? {
        if (questions.isEmpty()) return null
        val width = 1080
        val pad = 64f
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 40f
        }
        val headPaint = TextPaint(textPaint).apply {
            textSize = 46f; typeface = Typeface.DEFAULT_BOLD
        }
        val subPaint = TextPaint(textPaint).apply { textSize = 32f; color = 0xB3FFFFFF.toInt() }

        fun layout(text: String, paint: TextPaint, w: Int): StaticLayout =
            if (Build.VERSION.SDK_INT >= 23)
                StaticLayout.Builder.obtain(text, 0, text.length, paint, w).setLineSpacing(0f, 1.3f).build()
            else @Suppress("DEPRECATION") StaticLayout(
                text, 0, text.length, paint, w,
                Layout.Alignment.ALIGN_NORMAL, 1.3f, 0f, false
            )

        // 先测量高度
        val contentW = (width - pad * 2).toInt()
        val blocks = mutableListOf<Pair<StaticLayout, Int>>() // layout, spacingBefore
        blocks.add(layout("刷题岛 · 错题本（${questions.size} 题）", headPaint, contentW) to 0)
        blocks.add(layout("导出时间 ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())}", subPaint, contentW) to 16)
        questions.forEachIndexed { i, q ->
            blocks.add(layout("${i + 1}. [${q.category}] ${q.stem}", textPaint, contentW) to 40)
            if (!q.answer.isNullOrBlank())
                blocks.add(layout("答案：${q.answer}", TextPaint(headPaint).apply { color = 0xFF7DD3FC.toInt() }, contentW) to 12)
            if (!q.analysis.isNullOrBlank())
                blocks.add(layout("解析：${q.analysis}", subPaint, contentW) to 8)
        }
        val height = (pad * 2 + blocks.sumOf { it.first.height + it.second }).toInt()

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(0xFF0A0E1F.toInt())
        // 顶部渐变点缀
        val p = Paint().apply {
            shader = android.graphics.LinearGradient(
                0f, 0f, width.toFloat(), 0f,
                0x337DD3FC.toInt(), 0x33A78BFA.toInt(), android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), 6f, p)
        var y = pad
        blocks.forEach { (l, sp) ->
            y += sp
            canvas.withTranslation(0f, y) { l.draw(this) }
            y += l.height
        }

        val bytes = ByteArrayOutputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
        bmp.recycle()

        val name = "错题本_${stamp()}.png"
        val uri = insert(context, name, "image/png") ?: return null
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        return uri
    }

    private inline fun Canvas.withTranslation(x: Float, y: Float, block: Canvas.() -> Unit) {
        val count = save()
        translate(x, y)
        block()
        restoreToCount(count)
    }

    // ================= Word 导出 =================
    fun exportDocx(context: Context, questions: List<QuestionDto>): Uri? {
        if (questions.isEmpty()) return null
        val esc = { s: String -> s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") }

        fun para(text: String, bold: Boolean = false, color: String = "E9EDF8", size: Int = 21): String =
            """<w:p><w:pPr><w:spacing w:after="120"/></w:pPr><w:r><w:rPr>""" +
                    """<w:rFonts w:ascii="Arial" w:hAnsi="Arial" w:eastAsia="Microsoft YaHei"/>""" +
                    (if (bold) "<w:b/>" else "") +
                    """<w:color w:val="$color"/><w:sz w:val="$size"/></w:rPr>""" +
                    """<w:t xml:space="preserve">${esc(text)}</w:t></w:r></w:p>"""

        val body = StringBuilder()
        body.append(para("刷题岛 · 错题本（${questions.size} 题）", bold = true, size = 28))
        body.append(
            para(
                "导出时间 ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date())}",
                color = "999999", size = 18
            )
        )
        questions.forEachIndexed { i, q ->
            body.append(para("${i + 1}. [${q.category}] ${q.stem}"))
            if (!q.answer.isNullOrBlank()) body.append(para("答案：${q.answer}", bold = true, color = "7DD3FC"))
            if (!q.analysis.isNullOrBlank()) body.append(para("解析：${q.analysis}", color = "BBBBBB", size = 18))
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:body>$body
<w:sectPr><w:pgSz w:w="11906" w:h="16838"/>
<w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
</w:body></w:document>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write(contentTypes.toByteArray(StandardCharsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("_rels/.rels"))
            zip.write(rels.toByteArray(StandardCharsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(documentXml.toByteArray(StandardCharsets.UTF_8))
            zip.closeEntry()
        }

        val name = "错题本_${stamp()}.docx"
        val uri = insert(context, name, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
            ?: return null
        context.contentResolver.openOutputStream(uri)?.use { it.write(out.toByteArray()) }
        return uri
    }

    private fun insert(context: Context, name: String, mime: String): Uri? = runCatching {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/刷题岛")
            }
            context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val file = java.io.File(dir, name)
            Uri.fromFile(file)
        }
    }.getOrNull()
}
