package com.island.quiz.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.quiz.data.DocxParser
import com.island.quiz.data.Jsons
import com.island.quiz.data.PaperDto
import com.island.quiz.data.QuestionParser
import com.island.quiz.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 插件清单：新增插件只需在这里加一条 + 写一个页面 */
private data class PluginEntry(
    val id: String,
    val name: String,
    val desc: String,
    val icon: String,
    val tint: androidx.compose.ui.graphics.Color
)

private val PLUGINS = listOf(
    PluginEntry("converter", "题库转换", "把 Word / 文本 / JSON 转成题库，直接导入", "doc", AccentBlue)
)

@Composable
fun PluginsSection(onBack: () -> Unit) {
    var opened by remember { mutableStateOf<String?>(null) }
    if (opened == "converter") {
        ConverterPluginScreen(onBack = { opened = null })
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("插件", onBack)
        Spacer(Modifier.height(8.dp))
        Text(
            "插件是可单独使用的小工具，不装也不影响正常刷题。",
            color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp
        )
        Spacer(Modifier.height(16.dp))

        PLUGINS.forEach { p ->
            GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, onClick = { opened = p.id }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassGlowIcon(p.icon, p.tint)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(3.dp))
                        Text(p.desc, color = TextSecondary, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                    TabIcon("chevronRight", active = true, size = 15.dp, tint = TextSecondary)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Spacer(Modifier.height(10.dp))
        Text(
            "更多插件在开发中（如：错题打印、语音听写）。",
            color = TextSecondary.copy(alpha = 0.65f), fontSize = 11.sp
        )
        Spacer(Modifier.height(24.dp))
    }
}

// ================= 插件：题库转换 =================

private data class ConvState(
    val fileName: String,
    val paper: PaperDto,
    val rawLines: Int
)

@Composable
private fun ConverterPluginScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ConvState?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        error = ""
        state = null
        GlobalBusy.show("正在解析文档…")
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { convert(context, uri) } }
            GlobalBusy.hide()
            busy = false
            r.onSuccess { state = it }
                .onFailure { error = it.message ?: "解析失败" }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("题库转换", onBack)
        Spacer(Modifier.height(8.dp))
        Text(
            "支持 .docx / .txt / .json。PDF 是扫描件时无法提取文字，请先转成 Word 或文本。",
            color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp
        )
        Spacer(Modifier.height(16.dp))

        GlassCard(Modifier.fillMaxWidth(), corner = 20.dp, onClick = {
            if (!busy) picker.launch(arrayOf("*/*"))
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassGlowIcon("doc", AccentBlue)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("选择文档", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        state?.fileName ?: "点这里从手机里挑一份题库文档",
                        color = TextSecondary, fontSize = 12.sp
                    )
                }
            }
        }

        if (error.isNotBlank()) {
            Spacer(Modifier.height(14.dp))
            GlassCard(Modifier.fillMaxWidth(), corner = 18.dp) {
                Text("解析没成功", color = AccentRed, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(error, color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "常见原因：文档里题目不是「1. 题干 / A. 选项 / 答案：」这种结构；" +
                            "或者选项放在表格里（暂不支持表格）。",
                    color = TextSecondary.copy(alpha = 0.8f), fontSize = 11.sp, lineHeight = 17.sp
                )
            }
        }

        val s = state
        if (s != null) {
            val single = s.paper.questions.count { it.type == "single" }
            val subject = s.paper.questions.count { it.type != "single" }
            Spacer(Modifier.height(14.dp))
            GlassCard(Modifier.fillMaxWidth(), corner = 20.dp) {
                Text("识别结果", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text("共 ${s.paper.questions.size} 题 · 单选 $single · 简答 $subject", color = TextSecondary, fontSize = 13.sp)
                Text("原文 ${s.rawLines} 行", color = TextSecondary.copy(alpha = 0.75f), fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Text("前 3 题预览", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                s.paper.questions.take(3).forEachIndexed { i, q ->
                    Text(
                        "${i + 1}. ${q.stem.take(60)}${if (q.stem.length > 60) "…" else ""}",
                        color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp
                    )
                    if (q.options.isNotEmpty()) {
                        Text(
                            q.options.joinToString("　") { "${it.k}. ${it.t.take(12)}" },
                            color = TextSecondary.copy(alpha = 0.75f), fontSize = 11.sp, lineHeight = 17.sp
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 16.dp, innerPadding = 0.dp,
                    baseAlpha = 0.10f, onClick = {
                        if (s.paper.questions.isEmpty()) {
                            AppToast.show("没有识别到题目")
                        } else {
                            Store.addPaper(s.paper)
                            AppToast.show("已导入：${s.paper.questions.size} 题")
                        }
                    }
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("导入题库", color = AccentGreen, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
                GlassCard(
                    Modifier.weight(1f).height(46.dp), corner = 16.dp, innerPadding = 0.dp,
                    baseAlpha = 0.10f, onClick = {
                        scope.launch {
                            val path = withContext(Dispatchers.IO) { runCatching { export(context, s) }.getOrNull() }
                            AppToast.show(path ?: "导出失败")
                        }
                    }
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("导出 JSON", color = AccentBlue, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text(
            "识别规则：以「一、二、」开头的是大题标题；「1.」「2.」开头的是题目；" +
                    "「A. B. C. D.」是选项；「答案：」「解析：」后面接内容。",
            color = TextSecondary.copy(alpha = 0.7f), fontSize = 11.sp, lineHeight = 17.sp
        )
        Spacer(Modifier.height(24.dp))
    }
}

// ================= 转换逻辑 =================

private fun displayName(context: Context, uri: Uri): String {
    var name = "题库文档"
    runCatching {
        context.contentResolver.query(
            uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { c ->
            if (c.moveToFirst()) name = c.getString(0) ?: name
        }
    }
    return name
}

private fun cleanFileName(name: String): String =
    name.substringBeforeLast('.')
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trim()
        .ifBlank { "导入题库" }

private fun convert(context: Context, uri: Uri): ConvState {
    val name = displayName(context, uri)
    val lower = name.lowercase()
    val cleanName = cleanFileName(name)
    val paperId = "imp-" + cleanName.hashCode().toUInt().toString(16)

    if (lower.endsWith(".json")) {
        val text = context.contentResolver.openInputStream(uri)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: throw Exception("文件读不出来")
        val dto = Jsons.json.decodeFromString(PaperDto.serializer(), text)
        if (dto.questions.isEmpty()) throw Exception("这份 JSON 里没有题目")
        return ConvState(name, dto, 0)
    }

    if (lower.endsWith(".pdf")) {
        throw Exception(
            "PDF 在安卓上只能渲染成图片、取不到文字。" +
                    "如果这份 PDF 是扫描件，任何纯文本方案都提不出字，建议用电脑另存为 .docx 后再转换。"
        )
    }

    val paragraphs = context.contentResolver.openInputStream(uri)?.use { ins ->
        if (lower.endsWith(".docx")) DocxParser.paragraphsFromDocx(ins)
        else ins.bufferedReader().readLines().map { it.trim() }.filter { it.isNotBlank() }
    } ?: throw Exception("文件读不出来")

    if (paragraphs.isEmpty()) throw Exception("文档里没有可识别的文字（可能是图片或加密文档）")

    val paper = QuestionParser.parse(
        paragraphs,
        paperId = paperId,
        title = cleanName,
        source = "插件转换 · $name"
    )
    if (paper.questions.isEmpty()) {
        throw Exception("没有识别出题目，文档结构可能和预期不符")
    }
    return ConvState(name, paper, paragraphs.size)
}

private fun export(context: Context, s: ConvState): String {
    val dir = File(context.getExternalFilesDir(null), "exports").apply { mkdirs() }
    val f = File(dir, "${s.paper.id}.json")
    f.writeText(Jsons.json.encodeToString(PaperDto.serializer(), s.paper))
    return "已导出到 ${f.absolutePath}"
}
