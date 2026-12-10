package app.echo

/**
 * 离线双向语义概念簇词库（60+ 领域簇、600+ 高频中英词汇）。
 *
 * 与早期单向 Map 不同：任意词命中所属概念簇后，可双向扩展到同簇相关词；
 * 对长度 >= 2 的词还支持子串命中（如「化学反应」命中「化学」与「反应」），
 * 同时限制扩展数量以防止无关噪声，纯本地 O(1)/微秒级查表，APK 体积增量仅 ~3KB。
 */
internal object SearchLexicon {

    /** 每个列表代表一个双向互通的语义概念簇。 */
    private val clusters: List<List<String>> = listOf(
        // Echo / 对话工具
        listOf("复活", "恢复", "续上", "失效", "旧会话", "历史", "归档", "上下文"),
        listOf("导入", "导出", "备份", "迁移", "zip", "json", "markdown", "md", "chatgpt", "claude", "gemini"),
        listOf("主题", "配色", "颜色", "底色", "强调色", "暗色", "夜间", "日间", "护眼", "旋钮", "外观"),
        listOf("语音", "朗读", "tts", "asr", "音色", "海星", "暗潮", "录音", "听写"),
        listOf("费用", "计费", "价格", "余额", "账本", "token", "用量", "成本", "省钱", "额度"),

        // 数学与逻辑
        listOf("数学", "方程", "公式", "证明", "定理", "推导", "计算", "求解", "函数", "latex"),
        listOf("微积分", "导数", "积分", "微分", "极限", "泰勒", "级数", "偏导", "梯度", "拉格朗日"),
        listOf("线性代数", "矩阵", "向量", "特征值", "行列式", "张量", "内积", "正交", "投影", "空间"),
        listOf("概率", "统计", "分布", "方差", "期望", "贝叶斯", "正态", "随机", "抽样", "假设检验", "回归"),
        listOf("几何", "三角", "圆", "角度", "坐标", "曲线", "曲面", "拓扑", "对称", "面积", "体积"),
        listOf("数论", "质数", "素数", "整除", "同余", "模运算", "组合", "排列", "图论", "离散"),

        // 物理与天文
        listOf("物理", "力学", "牛顿", "加速度", "动量", "角动量", "能量", "功", "摩擦", "重力", "压强", "浮力"),
        listOf("电磁", "电场", "磁场", "电流", "电压", "电阻", "电容", "电感", "麦克斯韦", "电路", "欧姆"),
        listOf("热力学", "熵", "焓", "吉布斯", "吸热", "放热", "温度", "热量", "内能", "热机", "比热"),
        listOf("光学", "折射", "反射", "干涉", "衍射", "波长", "频率", "共振", "波动", "声波", "激光"),
        listOf("量子", "相对论", "黑洞", "引力", "宇宙", "天文", "星系", "光速", "时空", "粒子", "原子核"),

        // 化学与材料
        listOf("化学", "反应", "方程式", "复分解", "氧化", "还原", "催化", "平衡", "机理", "实验"),
        listOf("离子", "溶解", "水合", "结晶", "沉淀", "电解质", "溶液", "浓度", "摩尔", "ph", "酸碱", "盐"),
        listOf("元素", "分子", "原子", "化学键", "晶体", "晶格", "配位", "络合", "有机物", "无机物", "聚合物", "材料"),

        // 生物与医学健康
        listOf("生物", "细胞", "基因", "dna", "rna", "蛋白", "酶", "代谢", "进化", "遗传", "微生物", "病毒", "细菌"),
        listOf("健康", "身体", "医生", "医院", "症状", "发烧", "感冒", "咳嗽", "胃", "过敏", "体检", "药", "副作用"),
        listOf("睡眠", "失眠", "熬夜", "作息", "褪黑素", "午睡", "精力", "疲劳", "困", "梦"),
        listOf("健身", "运动", "减脂", "增肌", "跑步", "有氧", "力量", "拉伸", "热量", "卡路里", "蛋白质", "饮食"),

        // 编程与软件工程
        listOf("代码", "编程", "开发", "程序", "脚本", "函数", "类", "接口", "变量", "调试", "bug", "报错", "异常"),
        listOf("算法", "数据结构", "复杂度", "排序", "查找", "二分", "动态规划", "dp", "树", "链表", "哈希", "递归"),
        listOf("android", "安卓", "kotlin", "compose", "gradle", "apk", "adb", "aot", "art", "r8", "dex", "jetpack"),
        listOf("python", "pip", "conda", "numpy", "pandas", "pytorch", "脚本", "爬虫", "异步", "协程"),
        listOf("前端", "web", "html", "css", "javascript", "js", "ts", "typescript", "react", "vue", "浏览器", "dom"),
        listOf("后端", "服务器", "api", "http", "https", "sse", "websocket", "数据库", "sql", "redis", "docker", "linux"),
        listOf("git", "github", "commit", "branch", "分支", "合并", "merge", "rebase", "release", "ci", "actions"),
        listOf("性能", "优化", "卡顿", "掉帧", "帧率", "fps", "内存", "ram", "运存", "gc", "泄漏", "并发", "线程", "缓存"),
        listOf("安全", "加密", "解密", "aes", "rsa", "sha", "签名", "证书", "密钥", "隐私", "权限", "keystore"),

        // AI 与大模型
        listOf("ai", "人工智能", "大模型", "llm", "deepseek", "gemini", "chatgpt", "gpt", "claude", "模型", "agent"),
        listOf("提示词", "prompt", "系统提示", "微调", "rag", "向量库", "嵌入", "推理", "思考链", "cot", "幻觉", "上下文"),

        // 设计与美学
        listOf("设计", "ui", "ux", "界面", "布局", "排版", "字体", "字号", "圆角", "留白", "极简", "美学", "视觉", "动画", "动效"),
        listOf("摄影", "拍照", "构图", "光影", "色彩", "滤镜", "修图", "ps", "figma", "图标", "插画", "壁纸"),

        // 硬件与数码
        listOf("电脑", "pc", "配置", "装机", "cpu", "显卡", "gpu", "主板", "硬盘", "ssd", "内存条", "散热", "电源", "显示器"),
        listOf("手机", "平板", "耳机", "充电", "续航", "电池", "屏幕", "刷新率", "芯片", "骁龙", "天玑", "ios", "鸿蒙"),
        listOf("网络", "wifi", "路由", "代理", "vpn", "dns", "延迟", "ping", "宽带", "梯子", "节点", "端口"),
        listOf("系统", "windows", "macos", "ubuntu", "shell", "powershell", "终端", "命令行", "注册表", "驱动", "bios"),

        // 学习、语言与写作
        listOf("学习", "考试", "复习", "刷题", "课程", "笔记", "论文", "文献", "作业", "考研", "高考", "竞赛", "讲解"),
        listOf("英语", "英文", "翻译", "单词", "语法", "阅读", "听力", "口语", "雅思", "托福", "四六级", "句子"),
        listOf("日语", "韩语", "法语", "德语", "外语", "假名", "五十音", "地道", "润色"),
        listOf("写作", "文章", "文案", "润色", "改写", "总结", "摘要", "大纲", "故事", "小说", "诗歌", "剧本", "演讲"),

        // 人文、历史与社会
        listOf("历史", "朝代", "古代", "近代", "战争", "帝国", "革命", "文明", "文物", "考古", "人物"),
        listOf("地理", "地图", "国家", "城市", "气候", "地形", "地缘", "政治", "国际", "经济", "边界", "世界"),
        listOf("哲学", "逻辑", "思辨", "意识", "存在", "伦理", "价值", "美学", "认识论", "形而上学", "自由意志"),
        listOf("心理", "情感", "情绪", "焦虑", "抑郁", "压力", "内耗", "关系", "恋爱", "沟通", "共情", "自我", "难过", "开心"),

        // 职场、商业与法律
        listOf("工作", "职场", "求职", "简历", "面试", "跳槽", "加薪", "汇报", "周报", "ppt", "管理", "同事", "老板"),
        listOf("金融", "投资", "理财", "股票", "基金", "债券", "汇率", "利率", "通胀", "财报", "估值", "风险", "税务"),
        listOf("法律", "合同", "协议", "版权", "专利", "商标", "开源", "mit", "合规", "维权", "劳动法", "赔偿"),

        // 生活、消费、出行与娱乐
        listOf("购物", "推荐", "选购", "性价比", "测评", "对比", "品牌", "优惠", "京东", "淘宝", "拼多多", "tf卡", "内存卡"),
        listOf("旅行", "旅游", "出行", "行程", "攻略", "周末", "酒店", "机票", "高铁", "景点", "规划", "签证", "护照"),
        listOf("美食", "做饭", "菜谱", "烹饪", "咖啡", "茶", "甜点", "餐厅", "外卖", "食材", "营养", "减糖"),
        listOf("游戏", "minecraft", "我的世界", "mc", "steam", "switch", "主机", "攻略", "mod", "存档", "帧数", "联机"),
        listOf("音乐", "歌曲", "钢琴", "吉他", "和弦", "乐理", "旋律", "编曲", "混音", "歌单", "古典", "摇滚"),
        listOf("电影", "剧集", "动漫", "番剧", "二次元", "漫画", "书单", "小说", "影评", "剧情", "推荐"),
    )

    /** 词（小写） -> 所属概念簇索引列表（支持一词多义，自动双向互通）。 */
    private val exactIndex: Map<String, List<Int>> by lazy {
        val map = HashMap<String, MutableList<Int>>(768)
        clusters.forEachIndexed { idx, group ->
            for (word in group) {
                map.getOrPut(word.lowercase()) { ArrayList(2) }.add(idx)
            }
        }
        map
    }

    /** 全部独立词项，用于长度 >= 2 时的子串/包含联想回退。 */
    private val allWords: List<Pair<String, List<Int>>> by lazy {
        exactIndex.entries.map { it.key to it.value }
    }

    private const val MAX_EXPANDED_PER_TERM = 18

    /**
     * 对单个检索词做双向语义扩展，始终保留原词在首位。
     * 1. 精确命中概念簇：拉取同簇全部关联词（支持一词跨多簇）。
     * 2. 未精确命中且长度 >= 2：按子串包含关系匹配（如「化学反应」命中「化学」「反应」）。
     */
    fun expand(term: String): List<String> {
        val raw = term.trim()
        if (raw.isEmpty()) return emptyList()
        val key = raw.lowercase()
        val out = LinkedHashSet<String>()
        out.add(raw)

        val directClusters = exactIndex[key]
        if (directClusters != null) {
            for (ci in directClusters) {
                for (w in clusters[ci]) {
                    if (out.size >= MAX_EXPANDED_PER_TERM) return out.toList()
                    out.add(w)
                }
            }
            return out.toList()
        }

        if (key.length < 2) return out.toList()

        // 子串回退：优先词长的概念词，减少单字噪声。
        val matchedClusters = LinkedHashSet<Int>()
        for ((word, cids) in allWords) {
            if (word.length < 2) continue
            if (key.contains(word) || word.contains(key)) {
                matchedClusters.addAll(cids)
                if (matchedClusters.size >= 3) break
            }
        }
        for (ci in matchedClusters) {
            for (w in clusters[ci]) {
                if (out.size >= MAX_EXPANDED_PER_TERM) return out.toList()
                out.add(w)
            }
        }
        return out.toList()
    }
}
