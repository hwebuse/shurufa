package io.github.hwebuse.shurufa.engine

/**
 * 全拼合法音节切分器（纯 Kotlin，零 Android 依赖）。
 * 作用：
 * 1. 防冲突四码自动上屏判定（排除合法拼音音节或未完前缀）
 * 2. 五码顶字上屏辅助判定
 * 3. 组词栏音节分隔展示（例如 nihao -> ni hao）
 */
object PinyinSegmenter {

    // 现代汉语拼音全部标准无调音节（ü 统一记作 v）
    val ALL_SYLLABLES: Set<String> = setOf(
        "a", "ai", "an", "ang", "ao",
        "ba", "bai", "ban", "bang", "bao", "bei", "ben", "beng", "bi", "bian", "biao", "bie", "bin", "bing", "bo", "bu",
        "ca", "cai", "can", "cang", "cao", "ce", "cen", "ceng", "cha", "chai", "chan", "chang", "chao", "che", "chen", "cheng", "chi", "chong", "chou", "chu", "chua", "chuai", "chuan", "chuang", "chui", "chun", "chuo", "ci", "cong", "cou", "cu", "cuan", "cui", "cun", "cuo",
        "da", "dai", "dan", "dang", "dao", "de", "dei", "den", "deng", "di", "dia", "dian", "diao", "die", "ding", "diu", "dong", "dou", "du", "duan", "dui", "dun", "duo",
        "e", "ei", "en", "eng", "er",
        "fa", "fan", "fang", "fei", "fen", "feng", "fiao", "fo", "fou", "fu",
        "ga", "gai", "gan", "gang", "gao", "ge", "gei", "gen", "geng", "gong", "gou", "gu", "gua", "guai", "guan", "guang", "gui", "gun", "guo",
        "ha", "hai", "han", "hang", "hao", "he", "hei", "hen", "heng", "hong", "hou", "hu", "hua", "huai", "huan", "huang", "hui", "hun", "huo",
        "ji", "jia", "jian", "jiang", "jiao", "jie", "jin", "jing", "jiong", "jiu", "ju", "juan", "jue", "jun",
        "ka", "kai", "kan", "kang", "kao", "ke", "kei", "ken", "keng", "kong", "kou", "ku", "kua", "kuai", "kuan", "kuang", "kui", "kun", "kuo",
        "la", "lai", "lan", "lang", "lao", "le", "lei", "leng", "li", "lia", "lian", "liang", "liao", "lie", "lin", "ling", "liu", "lo", "long", "lou", "lu", "luan", "lue", "lun", "luo", "lv", "lve",
        "m", "ma", "mai", "man", "mang", "mao", "me", "mei", "men", "meng", "mi", "mian", "miao", "mie", "min", "ming", "miu", "mo", "mou", "mu",
        "n", "na", "nai", "nan", "nang", "nao", "ne", "nei", "nen", "neng", "ng", "ni", "nian", "niang", "niao", "nie", "nin", "ning", "niu", "nong", "nou", "nu", "nuan", "nue", "nun", "nuo", "nv", "nve",
        "o", "ou",
        "pa", "pai", "pan", "pang", "pao", "pei", "pen", "peng", "pi", "pian", "piao", "pie", "pin", "ping", "po", "pou", "pu",
        "qi", "qia", "qian", "qiang", "qiao", "qie", "qin", "qing", "qiong", "qiu", "qu", "quan", "que", "qun",
        "ran", "rang", "rao", "re", "ren", "reng", "ri", "rong", "rou", "ru", "rua", "ruan", "rui", "run", "ruo",
        "sa", "sai", "san", "sang", "sao", "se", "sen", "seng", "sha", "shai", "shan", "shang", "shao", "she", "shei", "shen", "sheng", "shi", "shou", "shu", "shua", "shuai", "shuan", "shuang", "shui", "shun", "shuo", "si", "song", "sou", "su", "suan", "sui", "sun", "suo",
        "ta", "tai", "tan", "tang", "tao", "te", "tei", "teng", "ti", "tian", "tiao", "tie", "ting", "tong", "tou", "tu", "tuan", "tui", "tun", "tuo",
        "wa", "wai", "wan", "wang", "wei", "wen", "weng", "wo", "wu",
        "xi", "xia", "xian", "xiang", "xiao", "xie", "xin", "xing", "xiong", "xiu", "xu", "xuan", "xue", "xun",
        "ya", "yan", "yang", "yao", "ye", "yi", "yin", "ying", "yo", "yong", "you", "yu", "yuan", "yue", "yun",
        "za", "zai", "zan", "zang", "zao", "ze", "zei", "zen", "zeng", "zha", "zhai", "zhan", "zhang", "zhao", "zhe", "zhei", "zhen", "zheng", "zhi", "zhong", "zhou", "zhu", "zhua", "zhuai", "zhuan", "zhuang", "zhui", "zhun", "zhuo", "zi", "zong", "zou", "zu", "zuan", "zui", "zun", "zuo"
    )

    val SYLLABLE_PREFIXES: Set<String> = buildSet {
        for (syl in ALL_SYLLABLES) {
            for (len in 1..syl.length) {
                add(syl.substring(0, len))
            }
        }
    }

    private const val MAX_SYLLABLE_LEN = 6

    /**
     * 判断输入串是否可切分为合法的全拼（允许最后一个片段为未完音节前缀）。
     * 例如：
     * - "nihao" -> true (ni + hao)
     * - "niha"  -> true (ni + ha)
     * - "zhon"  -> true (zhon 是 zhong 前缀)
     * - "ggtt"  -> false
     * - "wqiy"  -> false
     * - "qwer"  -> false
     */
    fun isValidPinyinOrPrefix(raw: String): Boolean {
        val s = raw.lowercase()
        if (s.isEmpty()) return false
        for (ch in s) {
            if (ch !in 'a'..'z') return false
        }
        val n = s.length
        // dp[i] 表示 s[0 until i] 能否完全由合法完整音节组成
        val dp = BooleanArray(n + 1)
        dp[0] = true
        for (i in 0 until n) {
            if (!dp[i]) continue
            val maxEnd = (i + MAX_SYLLABLE_LEN).coerceAtMost(n)
            for (end in (i + 1)..maxEnd) {
                val part = s.substring(i, end)
                if (part in ALL_SYLLABLES) {
                    dp[end] = true
                }
                if (end == n && part in SYLLABLE_PREFIXES) {
                    return true
                }
            }
        }
        return dp[n]
    }

    /**
     * 展示用音节切分（最大匹配优先完整音节，尾部可保留未完前缀）。
     */
    fun segmentForDisplay(raw: String): String {
        val s = raw.lowercase()
        if (s.isEmpty()) return ""
        val n = s.length
        // 动态规划：最大化完整音节覆盖、最小化段数
        val bestCost = IntArray(n + 1) { Int.MAX_VALUE / 4 }
        val prevIdx = IntArray(n + 1) { -1 }
        bestCost[0] = 0

        for (i in 0 until n) {
            if (bestCost[i] >= Int.MAX_VALUE / 8) continue
            val maxEnd = (i + MAX_SYLLABLE_LEN).coerceAtMost(n)
            var matchedAny = false
            for (end in maxEnd downTo (i + 1)) {
                val part = s.substring(i, end)
                if (part in ALL_SYLLABLES) {
                    matchedAny = true
                    val cost = bestCost[i] + 10
                    if (cost < bestCost[end]) {
                        bestCost[end] = cost
                        prevIdx[end] = i
                    }
                } else if (end == n && part in SYLLABLE_PREFIXES) {
                    matchedAny = true
                    val cost = bestCost[i] + 14
                    if (cost < bestCost[end]) {
                        bestCost[end] = cost
                        prevIdx[end] = i
                    }
                }
            }
            if (!matchedAny) {
                val cost = bestCost[i] + 30
                if (cost < bestCost[i + 1]) {
                    bestCost[i + 1] = cost
                    prevIdx[i + 1] = i
                }
            }
        }

        if (prevIdx[n] == -1) return s
        val parts = ArrayList<String>()
        var cur = n
        while (cur > 0) {
            val p = prevIdx[cur]
            parts.add(s.substring(p, cur))
            cur = p
        }
        parts.reverse()
        return parts.joinToString(" ")
    }
}
