package com.island.quiz.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ================= 抄写笔记数据 =================

/**
 * 一条笔记板块：标题 + 若干行可直接抄写的条目。
 * 内容按考纲板块整理：课本 PDF 是扫描件、无法逐字提取原文，因此不按章节号硬对应，
 * 避免出现「第 N 章笔记」和真实课本内容不符的情况。
 */
data class NoteSection(val title: String, val lines: List<String>)

object BookNotes {

    private val YUWEN = listOf(
        NoteSection(
            "一、易读错的字（20 个）", listOf(
                "惬意 qiè yì　　蓦然 mò rán",
                "称职 chèn zhí　　惩戒 chéng jiè",
                "徘徊 pái huái　　徜徉 cháng yáng",
                "缄默 jiān mò　　恪守 kè shǒu",
                "叱咤 chì zhà　　粗糙 cū cāo",
                "处理 chǔ lǐ　　档案 dàng àn",
                "符合 fú hé　　供给 gōng jǐ",
                "参与 cān yù　　教室 jiào shì",
                "曲折 qū zhé　　强迫 qiǎng pò",
                "单薄 dān bó　　提防 dī fang"
            )
        ),
        NoteSection(
            "二、易写错的字（18 组）", listOf(
                "迫不及待（不是「急」）",
                "一筹莫展（不是「愁」）",
                "谈笑风生（不是「声」）",
                "走投无路（不是「头」）",
                "川流不息（不是「穿」）",
                "人才辈出（不是「倍」）",
                "一鼓作气（不是「股」）",
                "优柔寡断（不是「忧」）",
                "相形见绌（不是「拙」）",
                "不计其数（不是「记」）",
                "再接再厉（不是「励」）",
                "名副其实（不是「符」）",
                "破釜沉舟（不是「斧」）",
                "世外桃源（不是「园」）",
                "墨守成规（不是「默」）",
                "汗流浃背（不是「夹」）",
                "病入膏肓（不是「盲」）",
                "应接不暇（不是「瑕」）"
            )
        ),
        NoteSection(
            "三、常考成语释义（12 个）", listOf(
                "津津有味：形容特别有兴趣、有滋味。",
                "人声鼎沸：人群的声音像水在锅里沸腾，形容喧闹。",
                "茅塞顿开：心里像被堵住的地方忽然通了，指一下子明白过来。",
                "敷衍了事：做事马虎应付，不负责任。",
                "不以为意：不把它放在心上，表示不重视。",
                "漠不关心：态度冷淡，一点也不关心。",
                "鸦雀无声：非常安静，连一点声音都没有。",
                "侃侃而谈：说话从容不迫、理直气壮。",
                "循循善诱：善于有步骤地引导、教育别人。",
                "一丝不苟：做事认真细致，一点也不马虎。",
                "举一反三：从一件事类推出许多同类的事。",
                "因地制宜：根据各地的具体情况制定合适的办法。"
            )
        ),
        NoteSection(
            "四、病句六类（识别要点）", listOf(
                "1. 成分残缺：看到「通过……使……」「由于……使……」先找主语，多半缺主语。",
                "2. 搭配不当：动宾搭配、主宾搭配要能说通，如「提高……水平」而非「提高……速度」。",
                "3. 语序不当：并列成分按逻辑排列；「讨论并听取」应改为「听取并讨论」。",
                "4. 重复多余：「首先」与「第一个」、「大约」与「左右」不能同时出现。",
                "5. 前后矛盾：「傍晚」不能「下了一夜的雨」，「鸦雀无声」不能「热烈讨论」。",
                "6. 两面对一面：「能否」「是否」是两面，后面必须也是两面（成败、好坏）。"
            )
        ),
        NoteSection(
            "五、修辞手法判定（7 种）", listOf(
                "比喻：有本体、喻体，常有「像、好像、仿佛、如同」，两者是不同类事物。",
                "拟人：把物直接当人写，赋予人的动作、神态、感情，如「小草偷偷地钻出来」。",
                "夸张：故意扩大或缩小，如「白发三千丈」。",
                "排比：三个或以上结构相似、语气一致的句子排列。",
                "对偶：字数相等、结构对称的一对句子，如「两个黄鹂鸣翠柳，一行白鹭上青天」。",
                "设问：自己提问、自己回答，作用是引起注意、启发思考。",
                "反问：只问不答，答案就在问句中，作用是加强语气。"
            )
        ),
        NoteSection(
            "六、标点易错六点", listOf(
                "1. 选择问只在句末用一个问号：「是真不知道，还是假不知道？」",
                "2. 陈述句不用问号：「我不知道他今天来不来。」",
                "3. 顿号只用于词语并列，分句并列用逗号：「有北京的，有上海的，有广州的」。",
                "4. 引号内是完整引用，句号放引号内；局部引用句号放引号外。",
                "5. 书名号只用于书名、篇名、报刊名，书名号后不加冒号。",
                "6. 省略号与「等等」不能同时使用。"
            )
        ),
        NoteSection(
            "七、文学常识（12 条）", listOf(
                "《诗经》：我国第一部诗歌总集，收录西周至春秋诗歌 305 篇，分风、雅、颂。",
                "《论语》：记录孔子及其弟子言行的语录体散文集，儒家经典。",
                "《史记》：司马迁著，我国第一部纪传体通史，被鲁迅称为「史家之绝唱，无韵之离骚」。",
                "朱自清：现代散文家，《春》《背影》《荷塘月色》的作者。",
                "老舍：现代作家，《济南的冬天》《骆驼祥子》《茶馆》的作者。",
                "鲁迅：原名周树人，《从百草园到三味书屋》《故乡》《阿Q正传》的作者。",
                "巴金：现代作家，代表作《家》《春》《秋》（激流三部曲）。",
                "冰心：现代女作家，《繁星》《春水》的作者。",
                "四大名著：《红楼梦》曹雪芹、《西游记》吴承恩、《水浒传》施耐庵、《三国演义》罗贯中。",
                "唐诗代表：李白（诗仙）、杜甫（诗圣）、白居易（诗魔）。",
                "宋词代表：苏轼、辛弃疾属豪放派；柳永、李清照属婉约派。",
                "《雷雨》：曹禺的话剧代表作，中国现代话剧成熟的标志。"
            )
        ),
        NoteSection(
            "八、名句默写（20 句）", listOf(
                "少壮不努力，老大徒伤悲。（《长歌行》）",
                "一年之计在于春，一日之计在于晨。",
                "海内存知己，天涯若比邻。（王勃）",
                "欲穷千里目，更上一层楼。（王之涣）",
                "会当凌绝顶，一览众山小。（杜甫）",
                "山重水复疑无路，柳暗花明又一村。（陆游）",
                "长风破浪会有时，直挂云帆济沧海。（李白）",
                "宝剑锋从磨砺出，梅花香自苦寒来。",
                "千里之行，始于足下。（《老子》）",
                "不积跬步，无以至千里；不积小流，无以成江海。（《荀子》）",
                "业精于勤，荒于嬉；行成于思，毁于随。（韩愈）",
                "纸上得来终觉浅，绝知此事要躬行。（陆游）",
                "问渠那得清如许？为有源头活水来。（朱熹）",
                "天生我材必有用，千金散尽还复来。（李白）",
                "沉舟侧畔千帆过，病树前头万木春。（刘禹锡）",
                "落红不是无情物，化作春泥更护花。（龚自珍）",
                "先天下之忧而忧，后天下之乐而乐。（范仲淹）",
                "路漫漫其修远兮，吾将上下而求索。（屈原）",
                "谁言寸草心，报得三春晖。（孟郊）",
                "但愿人长久，千里共婵娟。（苏轼）"
            )
        ),
        NoteSection(
            "九、常用应用文格式", listOf(
                "通知：标题「关于××的通知」＋称呼＋正文（事由、时间、地点、要求）＋落款单位＋日期。",
                "请假条：标题「请假条」＋称呼＋请假原因与起止时间＋「请批准」＋署名＋日期。",
                "申请书：标题「××申请书」＋称呼＋申请事由与理由＋请求语＋署名＋日期。",
                "求职信：称呼＋自我介绍＋能力与经历＋求职意愿＋联系方式＋署名日期。",
                "说明书：标题＋产品名称与用途＋使用方法＋注意事项，语言客观、分条列写。",
                "总结：标题＋基本情况＋主要做法与成绩＋存在问题＋今后打算，用数据和事实说话。"
            )
        )
    )

    private val SHUXUE = listOf(
        NoteSection(
            "一、集合", listOf(
                "并集 A∪B：属于 A 或属于 B 的元素。",
                "交集 A∩B：既属于 A 又属于 B 的元素。",
                "补集 ∁U A：全集中不属于 A 的元素。",
                "空集 ∅ 是任何集合的子集，是任何非空集合的真子集。",
                "含 n 个元素的集合，子集个数 2ⁿ，真子集个数 2ⁿ-1。",
                "区间：{x|a<x<b}=(a,b)；{x|a≤x≤b}=[a,b]。"
            )
        ),
        NoteSection(
            "二、不等式", listOf(
                "一元一次：移项、合并、系数化 1；除以负数要改变不等号方向。",
                "一元二次口诀：大于取两边，小于取中间（a>0 时）。",
                "绝对值：|x|<a ⇔ -a<x<a；|x|>a ⇔ x<-a 或 x>a。",
                "均值不等式：a>0,b>0 时 a+b≥2√(ab)，当且仅当 a=b 取等号。",
                "不等式两边同乘负数，不等号方向必须改变。"
            )
        ),
        NoteSection(
            "三、函数", listOf(
                "定义域：分母不为 0；偶次根号内≥0；对数真数>0。",
                "单调性：x 增大 y 也增大为增函数，反之为减函数。",
                "奇偶性：f(-x)=f(x) 为偶函数（图象关于 y 轴对称）；f(-x)=-f(x) 为奇函数。",
                "二次函数顶点：(-b/2a, (4ac-b²)/4a)；a>0 开口向上有最小值。",
                "反函数：原函数与反函数图象关于直线 y=x 对称。"
            )
        ),
        NoteSection(
            "四、指数与对数", listOf(
                "aᵐ·aⁿ=aᵐ⁺ⁿ　　aᵐ÷aⁿ=aᵐ⁻ⁿ　　(aᵐ)ⁿ=aᵐⁿ",
                "a⁰=1（a≠0）　　a⁻ⁿ=1/aⁿ",
                "log_a(MN)=log_aM+log_aN",
                "log_a(M/N)=log_aM-log_aN",
                "log_aMⁿ=n·log_aM",
                "换底公式：log_aN=log_bN÷log_ba",
                "log_a1=0　　log_aa=1"
            )
        ),
        NoteSection(
            "五、三角函数", listOf(
                "sin²α+cos²α=1　　tanα=sinα/cosα",
                "特殊角：sin30°=1/2，cos30°=√3/2，tan30°=√3/3",
                "特殊角：sin45°=cos45°=√2/2，tan45°=1",
                "特殊角：sin60°=√3/2，cos60°=1/2，tan60°=√3",
                "周期：y=sin(ωx+φ) 的最小正周期 T=2π/|ω|。",
                "正弦定理：a/sinA=b/sinB=c/sinC=2R",
                "余弦定理：c²=a²+b²-2ab·cosC",
                "三角形面积：S=½ab·sinC"
            )
        ),
        NoteSection(
            "六、平面向量", listOf(
                "坐标运算：a=(x₁,y₁)，b=(x₂,y₂)，a+b=(x₁+x₂, y₁+y₂)",
                "数量积：a·b=x₁x₂+y₁y₂",
                "垂直：a⊥b ⇔ a·b=0 ⇔ x₁x₂+y₁y₂=0",
                "平行：a∥b ⇔ x₁y₂-x₂y₁=0",
                "模：|a|=√(x²+y²)"
            )
        ),
        NoteSection(
            "七、数列", listOf(
                "等差数列通项：aₙ=a₁+(n-1)d",
                "等差数列求和：Sₙ=n(a₁+aₙ)/2 = na₁+n(n-1)d/2",
                "等比数列通项：aₙ=a₁qⁿ⁻¹",
                "等比数列求和：q≠1 时 Sₙ=a₁(1-qⁿ)/(1-q)",
                "等差中项：A=(a+b)/2；等比中项：G²=ab"
            )
        ),
        NoteSection(
            "八、直线与圆", listOf(
                "斜率：k=(y₂-y₁)/(x₂-x₁)（x₁≠x₂）",
                "点斜式：y-y₀=k(x-x₀)；斜截式：y=kx+b",
                "一般式：Ax+By+C=0",
                "点到直线距离：d=|Ax₀+By₀+C|/√(A²+B²)",
                "圆标准方程：(x-a)²+(y-b)²=r²，圆心 (a,b)，半径 r",
                "圆一般方程 x²+y²+Dx+Ey+F=0，圆心 (-D/2, -E/2)"
            )
        ),
        NoteSection(
            "九、立体几何", listOf(
                "柱体体积：V=Sh（S 为底面积，h 为高）",
                "锥体体积：V=Sh/3",
                "球体积：V=4πR³/3；球表面积：S=4πR²",
                "线面平行判定：平面外一条直线与平面内一条直线平行，则该直线与平面平行。",
                "线面垂直判定：一条直线与平面内两条相交直线都垂直，则与平面垂直。"
            )
        ),
        NoteSection(
            "十、概率与统计", listOf(
                "古典概型：P(A)=m/n（m 为有利结果数，n 为等可能结果总数）",
                "互斥事件：P(A+B)=P(A)+P(B)",
                "对立事件：P(Ā)=1-P(A)",
                "相互独立事件：P(AB)=P(A)·P(B)",
                "平均数：x̄=(x₁+x₂+…+xₙ)/n",
                "方差：s²=[(x₁-x̄)²+(x₂-x̄)²+…+(xₙ-x̄)²]/n"
            )
        ),
        NoteSection(
            "十一、公式速查", listOf(
                "平方差：(a+b)(a-b)=a²-b²",
                "完全平方：(a±b)²=a²±2ab+b²",
                "一元二次求根公式：x=(-b±√(b²-4ac))/(2a)",
                "判别式：Δ=b²-4ac；Δ>0 两不等实根，Δ=0 两等根，Δ<0 无实根",
                "十字相乘：x²+(p+q)x+pq=(x+p)(x+q)"
            )
        )
    )

    /** 计算机板块按中职《计算机应用基础》通用考纲整理（用户尚未导入计算机课本） */
    private val JISUANJI = listOf(
        NoteSection(
            "一、计算机基础", listOf(
                "冯·诺依曼体系五大部分：运算器、控制器、存储器、输入设备、输出设备。",
                "CPU＝运算器＋控制器，是计算机的核心部件。",
                "内存断电后数据丢失；外存（硬盘、U 盘）断电后数据保留。",
                "1 字节（Byte）=8 位（bit）；1KB=1024B，1MB=1024KB，1GB=1024MB。",
                "计算机内部一律采用二进制；ASCII 码用 7 位二进制表示 128 个字符。",
                "计算机病毒是程序，具有传染性、破坏性、潜伏性、隐蔽性。"
            )
        ),
        NoteSection(
            "二、操作系统 Windows", listOf(
                "常见操作系统：Windows、Linux、macOS、Android、iOS。",
                "文件命名不能包含 \\ / : * ? \" < > | 九个字符。",
                "快捷键：Ctrl+C 复制、Ctrl+X 剪切、Ctrl+V 粘贴、Ctrl+Z 撤销、Ctrl+A 全选。",
                "Alt+F4 关闭当前窗口；Ctrl+Shift+Esc 打开任务管理器。",
                "扩展名：.exe 可执行文件、.docx 文档、.xlsx 表格、.pptx 演示文稿、.txt 文本。"
            )
        ),
        NoteSection(
            "三、Word 文字处理", listOf(
                "页面设置包括纸张大小、页边距、方向、页眉页脚。",
                "段落格式：对齐方式、行距、段前段后间距、首行缩进。",
                "样式可以统一管理标题与正文格式，便于自动生成目录。",
                "表格操作：合并单元格、拆分单元格、设置边框底纹。",
                "查找替换快捷键：Ctrl+F 查找，Ctrl+H 替换。"
            )
        ),
        NoteSection(
            "四、Excel 电子表格", listOf(
                "单元格地址由列标＋行号组成，如 A1、B3；列标行号前加 \$ 为绝对引用（\$A\$1）。",
                "求和 =SUM(A1:A10)；平均 =AVERAGE(A1:A10)；最大 =MAX()；最小 =MIN()；计数 =COUNT()",
                "条件判断 =IF(条件, 真值, 假值)",
                "排序、筛选、分类汇总都针对数据清单（连续区域）。",
                "图表类型：柱形图比大小、折线图看趋势、饼图看比例。"
            )
        ),
        NoteSection(
            "五、PowerPoint 演示文稿", listOf(
                "幻灯片由文字、图片、图表、音频、视频等对象组成。",
                "视图：普通视图、幻灯片浏览视图、放映视图。",
                "切换效果作用于幻灯片之间；动画效果作用于幻灯片内对象。",
                "放映快捷键：F5 从头放映，Shift+F5 从当前页放映，Esc 退出。"
            )
        ),
        NoteSection(
            "六、网络基础", listOf(
                "IP 地址用于标识网络中的主机；IPv4 为 32 位，分四段，每段 0~255。",
                "域名与 IP 通过 DNS 解析；http 默认端口 80，https 默认端口 443。",
                "局域网（LAN）覆盖范围小，广域网（WAN）覆盖范围大。",
                "常用协议：HTTP 网页、FTP 文件传输、SMTP 发邮件、POP3 收邮件。",
                "搜索引擎、电子邮件、即时通信、云存储都属于互联网应用。"
            )
        )
    )

    fun of(bookId: String): List<NoteSection> = when (bookId) {
        "yw" -> YUWEN
        "jsj" -> JISUANJI
        else -> SHUXUE
    }

    /** 笔记对应的科目名：计算机没有课本 PDF，但笔记照样能看 */
    fun titleOf(bookId: String): String = when (bookId) {
        "yw" -> "语文"
        "jsj" -> "计算机"
        else -> "数学"
    }

    /** 整本书笔记转成纯文本，供一键复制 */
    fun plain(bookId: String): String = buildString {
        of(bookId).forEach { sec ->
            appendLine(sec.title)
            sec.lines.forEach { appendLine(it) }
            appendLine()
        }
    }.trim()
}

// ================= 笔记页面 =================

@Composable
fun BookNotesScreen(bookId: String, onBack: () -> Unit) {
    val sections = remember(bookId) { BookNotes.of(bookId) }
    val subjectName = remember(bookId) { BookNotes.titleOf(bookId) }
    val clipboard = LocalClipboardManager.current
    var copiedAll by remember { mutableStateOf(false) }

    // 标注重点：点某条笔记即标记/取消，状态存本地
    val ctx = LocalContext.current
    val marksPrefs = remember { ctx.getSharedPreferences("note_marks", Context.MODE_PRIVATE) }
    var marks by remember(bookId) {
        mutableStateOf(marksPrefs.getStringSet(bookId, emptySet())?.toSet() ?: emptySet())
    }
    var onlyMarked by remember { mutableStateOf(false) }

    fun toggleMark(key: String) {
        val s = marks.toMutableSet()
        if (!s.add(key)) s.remove(key)
        marks = s
        marksPrefs.edit().putStringSet(bookId, s).apply()
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TopBar("抄写笔记", onBack)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$subjectName · 共 ${sections.sumOf { it.lines.size }} 条",
                color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f)
            )
            GlassCard(
                corner = 14.dp,
                innerPadding = 0.dp,
                baseAlpha = if (onlyMarked) 0.22f else 0.12f,
                onClick = { onlyMarked = !onlyMarked }
            ) {
                Text(
                    if (onlyMarked) "★ 只看标记" else "标记筛选",
                    color = if (onlyMarked) AccentGreen else TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            GlassCard(corner = 14.dp, innerPadding = 0.dp, baseAlpha = 0.12f, onClick = {
                clipboard.setText(AnnotatedString(BookNotes.plain(bookId)))
                copiedAll = true
            }) {
                Text(
                    if (copiedAll) "已复制整本" else "复制整本",
                    color = if (copiedAll) AccentGreen else TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "点某条笔记可标记★重点，再点取消；“标记筛选”只看标过的",
            color = TextSecondary.copy(alpha = 0.7f), fontSize = 10.5.sp
        )
        Spacer(Modifier.height(12.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            itemsIndexed(sections) { si, sec ->
                NoteCard(
                    sec = sec,
                    secIdx = si,
                    marks = marks,
                    onlyMarked = onlyMarked,
                    onToggle = ::toggleMark,
                    onCopy = {
                        val text = buildString {
                            appendLine(sec.title)
                            sec.lines.forEach { appendLine(it) }
                        }.trim()
                        clipboard.setText(AnnotatedString(text))
                    }
                )
            }
            item {
                Text(
                    "笔记按考纲板块整理，与课本页码无固定对应关系；可直接复制粘贴到备忘录或抄写本。",
                    color = TextSecondary, fontSize = 11.sp, lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun NoteCard(
    sec: NoteSection,
    secIdx: Int,
    marks: Set<String>,
    onlyMarked: Boolean,
    onToggle: (String) -> Unit,
    onCopy: () -> Unit
) {
    var copied by remember(sec.title) { mutableStateOf(false) }
    GlassCard(Modifier.fillMaxWidth(), corner = 18.dp, innerPadding = 0.dp) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    sec.title, color = TextPrimary, fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                GlassCard(corner = 12.dp, innerPadding = 0.dp, baseAlpha = 0.10f, onClick = {
                    onCopy(); copied = true
                }) {
                    Text(
                        if (copied) "已复制" else "复制",
                        color = if (copied) AccentGreen else TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            sec.lines.forEachIndexed { li, line ->
                val key = "$secIdx:$li"
                val marked = key in marks
                if (onlyMarked && !marked) return@forEachIndexed
                Text(
                    if (marked) "★ $line" else line,
                    color = TextPrimary, fontSize = 12.5.sp, lineHeight = 20.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (marked) AccentGreen.copy(alpha = 0.12f) else Color.Transparent
                        )
                        .clickable { onToggle(key) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
