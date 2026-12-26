package com.island.quiz.data

import android.content.Context
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 数据仓库：
 * - 内置题库已下线（不再从 assets 加载）
 * - 导入题库、记录、收藏、按日统计存 SharedPreferences（JSON）
 */
object Store {
    private const val PREFS = "quiz_store"
    /** 导入/下载的题库按“一份一个文件”存这里，避免大 JSON 塞进 SharedPreferences */
    private const val CLOUD_DIR = "cloud_papers"
    private val json = Jsons.json

    lateinit var appContext: Context
        private set
    /** 主题库占位（内置题库已下线，保留字段向后兼容老引用） */
    var builtin: PaperDto = PaperDto(id = "p0", title = "", source = "", questions = emptyList()); private set
    /** 内置题库：已全部下线，不再从 assets 加载，列表保持为空 */
    val builtins = mutableListOf<PaperDto>()
    val imported = mutableListOf<PaperDto>()

    /**
     * 只展示云端导入/下载的题库；收藏的排在前。
     * 隐藏科目的题库不在首页出现（数据保留在 imported 里）。
     * 加锁：UpdateServer 的网络线程会调 addPaper/removePaper，主线程同时在遍历这个列表，
     * 无锁时可能 ConcurrentModificationException（表现为偶发闪退）。
     */
    val papers: List<PaperDto>
        get() = synchronized(this) {
            imported.sortedByDescending { it.id in favPapers }
        }

    private val records = LinkedHashMap<String, RecordDto>()
    private val daily = LinkedHashMap<String, DayRecordDto>()
    private val favorites = mutableSetOf<String>()     // 收藏题目 uid
    private val favPapers = mutableSetOf<String>()     // 收藏题库 id
    private val strictUids = mutableSetOf<String>()    // 按题开启严格判分
    private val looseUids = mutableSetOf<String>()     // 按题强制宽松（覆盖题库默认）
    private val strictPapers = mutableSetOf<String>()  // 按题库默认严格

    /** 数据变更监听（刷新 UI 用） */
    private val listeners = mutableListOf<() -> Unit>()
    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun notifyChanged() = listeners.forEach { it() }

    fun init(context: Context) {
        appContext = context.applicationContext
        // 内置题库已下线：不再从 assets/questions.json 与 papers/ 加载，首页只展示导入的题库
        builtins.clear()
        imported.clear()
        val p = prefs()
        p.getString("papers", null)?.let { s ->
            runCatching {
                imported.addAll(json.decodeFromString(ListSerializer(PaperDto.serializer()), s))
            }
        }
        // 已下载到本地的云端题库（每份一个文件）
        runCatching {
            cloudDir().listFiles { f -> f.isFile && f.extension == "json" }?.forEach { f ->
                runCatching { json.decodeFromString(PaperDto.serializer(), f.readText()) }
                    .onSuccess { pp -> if (imported.none { it.id == pp.id }) imported.add(pp) }
            }
        }
        // 迁移：旧的导入题库存在 SharedPreferences 里，第一次升级时落到文件并清掉那个键，
        // 否则几百套卷子拼成的大字符串会让每次保存都卡顿。
        // L12：先确认全部落盘成功再删旧键，IO 失败时保留原键，旧题库不静默消失
        if (p.contains("papers")) {
            val allPersisted = imported.all { paper ->
                runCatching { persistPaper(paper) }
                    .onFailure { android.util.Log.w("Store", "迁移落盘失败: ${paper.id}", it) }
                    .isSuccess &&
                        java.io.File(cloudDir(), "${paper.id}.json").let { it.exists() && it.length() > 0L }
            }
            if (allPersisted) p.edit().remove("papers").apply()
        }
        p.getString("records", null)?.let { s ->
            runCatching {
                json.decodeFromString(MapSerializer(String.serializer(), RecordDto.serializer()), s)
                    .forEach { (k, v) -> records[k] = v }
            }
        }
        p.getString("daily", null)?.let { s ->
            runCatching {
                json.decodeFromString(MapSerializer(String.serializer(), DayRecordDto.serializer()), s)
                    .forEach { (k, v) -> daily[k] = v }
            }
        }
        p.getString("favorites", null)?.let { s ->
            runCatching { favorites.addAll(json.decodeFromString(SetSerializer(String.serializer()), s)) }
        }
        p.getString("favPapers", null)?.let { s ->
            runCatching { favPapers.addAll(json.decodeFromString(SetSerializer(String.serializer()), s)) }
        }
        p.getString("strictUids", null)?.let { s ->
            runCatching { strictUids.addAll(json.decodeFromString(SetSerializer(String.serializer()), s)) }
        }
        p.getString("looseUids", null)?.let { s ->
            runCatching { looseUids.addAll(json.decodeFromString(SetSerializer(String.serializer()), s)) }
        }
        p.getString("strictPapers", null)?.let { s ->
            runCatching { strictPapers.addAll(json.decodeFromString(SetSerializer(String.serializer()), s)) }
        }
        // 内置题库已下线，不再预置收藏；历史用户的 favPapers 保持原样
        migrateSubjectAnswers()
    }

    /** 历史导入的题库：把解析里的「参考答案：」搬到 answers 字段（一次性，写回存储） */
    private fun migrateSubjectAnswers() {
        var changed = false
        val migrated = imported.map { paper ->
            var pChanged = false
            val qs = paper.questions.map { q ->
                if (q.type == "subject" && q.answers.isEmpty() && q.answer.isNullOrBlank()) {
                    val (clean, ref) = AnswerGrader.extractReference(q.analysis)
                    if (ref != null) {
                        pChanged = true
                        q.copy(analysis = clean.ifEmpty { null }, answers = AnswerGrader.variants(listOf(ref)))
                    } else q
                } else q
            }
            if (pChanged) {
                changed = true
                paper.copy(questions = qs)
            } else paper
        }
        if (changed) {
            imported.clear()
            imported.addAll(migrated)
            save()
        }
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())

    fun paperById(id: String): PaperDto? = papers.find { it.id == id }

    fun findQuestion(uid: String): QuestionDto? =
        papers.asSequence().flatMap { it.questions.asSequence() }.find { it.uid == uid }

    /** 题目所在的题库标题 */
    fun paperTitleOf(uid: String): String =
        papers.find { p -> p.questions.any { it.uid == uid } }?.title ?: "未知题库"

    // ============ 记录 ============
    @Synchronized
    fun record(uid: String): RecordDto = records[uid] ?: RecordDto(uid = uid)
    @Synchronized
    fun isWrong(uid: String): Boolean = records[uid]?.lastCorrect == false
    @Synchronized
    fun wrongUids(): List<String> =
        records.values.filter { it.lastCorrect == false }
            .sortedByDescending { it.lastTime }.map { it.uid }

    @Synchronized
    fun commit(uid: String, correct: Boolean, paperId: String = "") {
        val now = System.currentTimeMillis()
        val r = records[uid] ?: RecordDto(uid = uid)
        records[uid] = r.copy(
            attempts = r.attempts + 1,
            correct = r.correct + if (correct) 1 else 0,
            wrong = r.wrong + if (correct) 0 else 1,
            lastCorrect = correct,
            lastTime = now,
            updatedAt = now
        )
        val k = todayKey()
        val d = daily[k] ?: DayRecordDto(k)
        daily[k] = d.copy(
            total = d.total + 1,
            right = d.right + if (correct) 1 else 0,
            wrong = d.wrong + if (correct) 0 else 1,
            papers = d.papers.apply { if (paperId.isNotEmpty()) merge(paperId, 1, Int::plus) },
            updatedAt = now
        )
        save()
        notifyChanged()
    }

    /** 背题模式浏览一题 */
    @Synchronized
    fun reciteView(uid: String) {
        val k = todayKey()
        val d = daily[k] ?: DayRecordDto(k)
        daily[k] = d.copy(recite = d.recite + 1, updatedAt = System.currentTimeMillis())
        save()
    }

    /** 长按移出错题本 */
    @Synchronized
    fun clearWrong(uid: String) {
        records[uid]?.let { records[uid] = it.copy(lastCorrect = true, updatedAt = System.currentTimeMillis()) }
        save(); notifyChanged()
    }

    // ============ 收藏 ============
    fun isFav(uid: String): Boolean = uid in favorites
    @Synchronized
    fun toggleFav(uid: String) {
        if (!favorites.remove(uid)) favorites.add(uid)
        save(); notifyChanged()
    }
    @Synchronized
    fun favQuestions(): List<QuestionDto> = favorites.mapNotNull { findQuestion(it) }

    fun isBuiltin(paperId: String): Boolean = builtins.any { it.id == paperId }

    /** 收藏题库（内置题库同样可取消收藏） */
    fun isFavPaper(id: String): Boolean = id in favPapers
    @Synchronized
    fun toggleFavPaper(id: String) {
        if (!favPapers.remove(id)) favPapers.add(id)
        save(); notifyChanged()
    }

    // ============ 判分严格度 ============
    /** 默认严格：题库级设置（可在题库详情页切换） */
    fun isStrictPaper(paperId: String): Boolean = paperId in strictPapers
    @Synchronized
    fun toggleStrictPaper(paperId: String) {
        if (!strictPapers.remove(paperId)) strictPapers.add(paperId)
        // 清掉该题库下已有的单题覆盖，避免旧覆盖盖住新默认
        strictUids.removeAll { uid -> findQuestion(uid)?.let { paperOf(it)?.id } == paperId }
        looseUids.removeAll { uid -> findQuestion(uid)?.let { paperOf(it)?.id } == paperId }
        save(); notifyChanged()
    }

    @Synchronized
    private fun paperOf(q: QuestionDto): PaperDto? = papers.find { p -> p.questions.any { it.uid == q.uid } }

    /** 题目本身的默认严格度（单题字段 或 题库默认） */
    private fun baseStrict(q: QuestionDto?): Boolean {
        if (q == null) return false
        if (q.strict) return true
        return paperOf(q)?.let { it.id in strictPapers } == true
    }

    /** 单题最终严格度：单题覆盖 > 单题字段 > 题库默认 */
    @Synchronized
    fun isStrict(uid: String): Boolean {
        if (uid in strictUids) return true
        if (uid in looseUids) return false
        return baseStrict(findQuestion(uid))
    }

    @Synchronized
    fun setStrict(uid: String, strict: Boolean) {
        strictUids.remove(uid); looseUids.remove(uid)
        val base = baseStrict(findQuestion(uid))
        if (strict != base) {
            if (strict) strictUids.add(uid) else looseUids.add(uid)
        }
        save(); notifyChanged()
    }

    // ============ 题库管理 ============
    @Synchronized
    fun addPaper(paper: PaperDto) {
        // H4：替换前先取旧 uid 集，替换后差集做 removePaper 同款孤儿清理，
        // 否则更新题库后旧题的记录/收藏/严格度覆盖残留，错题本里点不开
        val old = imported.firstOrNull { it.id == paper.id }
        val gone = old?.questions?.map { it.uid }?.toSet().orEmpty() -
                paper.questions.map { it.uid }.toSet()
        imported.removeAll { it.id == paper.id }
        imported.add(paper)
        persistPaper(paper)
        if (gone.isNotEmpty()) {
            gone.forEach { records.remove(it) }
            favorites.removeAll(gone)
            strictUids.removeAll(gone)
            looseUids.removeAll(gone)
        }
        save(); notifyChanged()
    }

    @Synchronized
    fun removePaper(id: String) {
        // 先记住这个题库下的题号：删题库必须连带清掉题目级的记录/收藏/严格度覆盖，
        // 否则错题本里会留下点不开的孤儿题、统计里也会挂着一堆无主记录
        val gone = imported.firstOrNull { it.id == id }?.questions?.map { it.uid }?.toSet().orEmpty()
        imported.removeAll { it.id == id }
        deletePersisted(id)
        favPapers.remove(id)
        strictPapers.remove(id)
        if (gone.isNotEmpty()) {
            gone.forEach { records.remove(it) }
            favorites.removeAll(gone)
            strictUids.removeAll(gone)
            looseUids.removeAll(gone)
        }
        // 日报里该题库的计数一并清掉，避免报表按题库存量对不上
        daily.values.forEach { d -> d.papers.remove(id) }
        save(); notifyChanged()
    }

    // ============ 搜索 ============
    /** 全文搜索题目（题干/选项/解析），供错题本、统计页搜索 */
    fun searchQuestions(query: String): List<QuestionDto> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return papers.flatMap { p -> p.questions }.filter { x ->
            x.stem.contains(q) ||
                    x.options.any { it.t.contains(q) } ||
                    (x.analysis?.contains(q) == true)
        }
    }

    // ============ 统计 ============
    class Stats {
        var attempts = 0; var correct = 0; var wrong = 0
        val accuracy: Float get() = if (attempts == 0) 0f else correct.toFloat() / attempts
    }

    @Synchronized
    fun stats(): Stats {
        val s = Stats()
        records.values.forEach { s.attempts += it.attempts; s.correct += it.correct; s.wrong += it.wrong }
        return s
    }

    /** 按知识点统计 (知识点, 答题数, 正确数) */
    @Synchronized
    fun categoryStats(): List<Triple<String, Int, Int>> {
        val catOf = HashMap<String, String>()
        papers.forEach { p -> p.questions.forEach { catOf[it.uid] = it.category } }
        val byCat = LinkedHashMap<String, IntArray>()
        records.values.forEach { r ->
            val c = catOf[r.uid] ?: "其他"
            val arr = byCat.getOrPut(c) { IntArray(2) }
            arr[0] += r.attempts; arr[1] += r.correct
        }
        return byCat.entries.sortedByDescending { it.value[0] }
            .map { Triple(it.key, it.value[0], it.value[1]) }
    }

    /** 按题库统计 (题库标题, 答题数, 正确数) */
    @Synchronized
    fun paperStats(): List<Triple<String, Int, Int>> {
        val uidPaper = HashMap<String, String>()
        papers.forEach { p -> p.questions.forEach { uidPaper[it.uid] = p.title } }
        val byPaper = LinkedHashMap<String, IntArray>()
        records.values.forEach { r ->
            val c = uidPaper[r.uid] ?: return@forEach
            val arr = byPaper.getOrPut(c) { IntArray(2) }
            arr[0] += r.attempts; arr[1] += r.correct
        }
        return byPaper.entries.sortedByDescending { it.value[0] }
            .map { Triple(it.key, it.value[0], it.value[1]) }
    }

    // ============ 天报 / 周报 ============
    /** 最近 n 天（含今天）的日报数据，旧→新 */
    @Synchronized
    fun recentDays(n: Int): List<DayRecordDto> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
        val out = mutableListOf<DayRecordDto>()
        val cal = java.util.Calendar.getInstance()
        for (i in (n - 1) downTo 0) {
            val key = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(cal.time)
            out.add(daily[key] ?: DayRecordDto(key))
            cal.add(java.util.Calendar.DAY_OF_MONTH, -1)
        }
        return out
    }


    // ============ 云端学习数据同步（整块 JSON 上推/下拉） ============

    /** 导出学习数据（答题记录+每日统计+收藏+严格宽松设置）为 JSON */
    @Synchronized
    fun exportState(): String {
        val S = String.serializer()
        val o = kotlinx.serialization.json.buildJsonObject {
            put("records", json.parseToJsonElement(json.encodeToString(MapSerializer(S, RecordDto.serializer()), records)))
            put("daily", json.parseToJsonElement(json.encodeToString(MapSerializer(S, DayRecordDto.serializer()), daily)))
            put("favorites", json.parseToJsonElement(json.encodeToString(SetSerializer(S), favorites)))
            put("favPapers", json.parseToJsonElement(json.encodeToString(SetSerializer(S), favPapers)))
            put("strictUids", json.parseToJsonElement(json.encodeToString(SetSerializer(S), strictUids)))
            put("looseUids", json.parseToJsonElement(json.encodeToString(SetSerializer(S), looseUids)))
            put("strictPapers", json.parseToJsonElement(json.encodeToString(SetSerializer(S), strictPapers)))
        }
        return o.toString()
    }

    /**
     * 云端学习数据合并到本地（登录/重装恢复）。
     * records 与 daily 按条目 LWW（updatedAt 新者胜；旧数据无 updatedAt 时以云端为准补齐），
     * 其余集合做并集——不再整块覆盖，避免云端旧快照抹掉本地新答题记录。
     */
    @Synchronized
    fun applyState(stateJson: String) {
        runCatching {
            val o = json.parseToJsonElement(stateJson).jsonObject
            val S = String.serializer()
            o["records"]?.let { e ->
                runCatching {
                    json.decodeFromString(MapSerializer(S, RecordDto.serializer()), e.toString())
                        .forEach { (k, v) ->
                            val local = records[k]
                            records[k] = if (local == null || v.updatedAt >= local.updatedAt) v else local
                        }
                }
            }
            o["daily"]?.let { e ->
                runCatching {
                    json.decodeFromString(MapSerializer(S, DayRecordDto.serializer()), e.toString())
                        .forEach { (k, v) ->
                            val local = daily[k]
                            daily[k] = if (local == null || v.updatedAt >= local.updatedAt) v else local
                        }
                }
            }
            o["favorites"]?.let { e -> runCatching { favorites.addAll(json.decodeFromString(SetSerializer(S), e.toString())) } }
            o["favPapers"]?.let { e -> runCatching { favPapers.addAll(json.decodeFromString(SetSerializer(S), e.toString())) } }
            o["strictUids"]?.let { e -> runCatching { strictUids.addAll(json.decodeFromString(SetSerializer(S), e.toString())) } }
            o["looseUids"]?.let { e -> runCatching { looseUids.addAll(json.decodeFromString(SetSerializer(S), e.toString())) } }
            o["strictPapers"]?.let { e -> runCatching { strictPapers.addAll(json.decodeFromString(SetSerializer(S), e.toString())) } }
            save()
            notifyChanged()
        }
    }

    /**
     * 保存后自动推云（已登录才推；失败静默）。
     * M5：debounce 5s + 单飞行 + dirty 标记——答题高频落盘时不再每题全量上推；
     * 推送进行中的新变更记 dirty，本轮结束后续推，保证最终一致。
     */
    private val pushMutex = kotlinx.coroutines.sync.Mutex()
    @Volatile private var pushDirty = false
    @Volatile private var pushInFlight = false

    fun pushStateIfSignedIn() {
        if (!com.island.quiz.CloudSync.isSignedIn()) return
        pushDirty = true
        if (pushInFlight) return
        pushInFlight = true
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                while (true) {
                    kotlinx.coroutines.delay(5_000L)   // debounce：静默 5s 后才推
                    val snap = pushMutex.withLock {
                        if (pushDirty) { pushDirty = false; exportState() } else null
                    } ?: break
                    runCatching { com.island.quiz.CloudSync.pushState(snap) }
                }
            } finally {
                pushInFlight = false
            }
        }
    }

    @Synchronized
    private fun save() {
        prefs().edit()
            .putString("records", json.encodeToString(MapSerializer(String.serializer(), RecordDto.serializer()), records))
            .putString("daily", json.encodeToString(MapSerializer(String.serializer(), DayRecordDto.serializer()), daily))
            .putString("favorites", json.encodeToString(SetSerializer(String.serializer()), favorites))
            .putString("favPapers", json.encodeToString(SetSerializer(String.serializer()), favPapers))
            .putString("strictUids", json.encodeToString(SetSerializer(String.serializer()), strictUids))
            .putString("looseUids", json.encodeToString(SetSerializer(String.serializer()), looseUids))
            .putString("strictPapers", json.encodeToString(SetSerializer(String.serializer()), strictPapers))
            .apply()
        pushStateIfSignedIn()
    }

    // ============ 导入题库落盘（云端题库几百套，不能塞进 SharedPreferences） ============

    private fun cloudDir(): java.io.File =
        java.io.File(appContext.filesDir, CLOUD_DIR).apply { if (!exists()) mkdirs() }

    /** 单份题库写到 filesDir/cloud_papers/{id}.json */
    private fun persistPaper(paper: PaperDto) {
        runCatching {
            java.io.File(cloudDir(), "${paper.id}.json")
                .writeText(json.encodeToString(PaperDto.serializer(), paper))
        }
    }

    private fun deletePersisted(id: String) {
        runCatching { java.io.File(cloudDir(), "$id.json").delete() }
    }

    /** 已下载到本地的云端题库份数（供设置页展示） */
    fun localPaperFileCount(): Int =
        cloudDir().listFiles { f -> f.isFile && f.extension == "json" }?.size ?: 0

    /**
     * 删除全部云端下载题库（filesDir/cloud_papers 全清 + 内存列表同步清），
     * 返回删除的份数。手动导入（picker）的题库不在 cloud_ 源内，保留。
     */
    fun deleteAllCloudPapers(): Int = synchronized(this) {
        val files = cloudDir().listFiles { f -> f.isFile && f.extension == "json" } ?: emptyArray()
        files.forEach { runCatching { it.delete() } }
        val removed = imported.count { it.source.startsWith("cloud_") }
        imported.removeAll { it.source.startsWith("cloud_") }
        notifyChanged()
        removed
    }
}
