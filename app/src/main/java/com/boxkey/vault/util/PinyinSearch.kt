package com.boxkey.vault.util

import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap

/**
 * 离线拼音与全局搜索匹配引擎。
 *
 * 设计目标：
 * 1. 纯 JDK 实现，零第三方依赖，可直接在 JVM 单测与 Android 运行时使用；
 * 2. 利用 GB2312 一级汉字（0xB0A1..0xD7F9）严格按拼音排序的特性，
 *    通过约 396 个音节起始码把汉字映射到标准小写全拼；
 * 3. 对 GB2312 二级字、多音字和品牌/AI 平台高频字做补丁覆盖；
 * 4. 搜索侧同时支持原文、全拼、声母与顺序子序列，毫秒级完成多字段打分。
 */
object PinyinSearch {

    private const val MAX_TOKENS = 8
    private const val FIRST_LEVEL_START = 0xB0A1
    private const val FIRST_LEVEL_END = 0xD7F9
    private const val CJK_START = '\u4E00'
    private const val CJK_END = '\u9FFF'

    private val WHITESPACE = Regex("\\s+")

    /** GBK 与 GB2312 在 GB2312 区段内完全兼容；优先 GBK，异常时退回 GB2312。 */
    private val GB_CHARSET: Charset = try {
        Charset.forName("GBK")
    } catch (_: Exception) {
        Charset.forName("GB2312")
    }

    /**
     * 高频二级字、多音字、品牌与 AI 平台补丁表。
     *
     * GB2312 一级字表只覆盖 3755 个常用字；品牌名里常见的「腾/讯/哔/哩/抖/拼/携」
     * 以及「喆/鑫/睿/宸/煜/烨/麒/麟」等命名用字未必能落在预期音节上，因此显式覆盖。
     */
    internal val CHAR_OVERRIDE_MAP: Map<Char, String> = mapOf(
        // 互联网 / 支付 / 品牌
        '腾' to "teng", '讯' to "xun", '哔' to "bi", '哩' to "li", '抖' to "dou",
        '拼' to "pin", '携' to "xie", '饿' to "e", '魅' to "mei", '炫' to "xuan",
        '硅' to "gui", '炼' to "lian", '扣' to "kou", '秘' to "mi", '塔' to "ta",
        '瓣' to "ban", '夸' to "kua", '盒' to "he", '码' to "ma", '账' to "zhang",
        '号' to "hao", '配' to "pei", '置' to "zhi", '提' to "ti", '示' to "shi",
        '词' to "ci", '钉' to "ding", '猫' to "mao", '狗' to "gou", '鱼' to "yu",
        '鸭' to "ya", '鹅' to "e", '滴' to "di", '站' to "zhan", '酷' to "ku",
        // 人名 / 命名高频字
        '鑫' to "xin", '睿' to "rui", '喆' to "zhe", '琪' to "qi", '宸' to "chen",
        '瑜' to "yu", '梓' to "zi", '昊' to "hao", '煜' to "yu", '烨' to "ye",
        '麒' to "qi", '麟' to "lin", '淼' to "miao", '焱' to "yan", '垚' to "yao",
        '犇' to "ben", '骉' to "biao", '羴' to "shan", '鱻' to "xian", '麤' to "cu",
        '龘' to "da", '靐' to "bing", '齉' to "nang", '爨' to "cuan", '彧' to "yu",
        '翀' to "chong", '珩' to "heng", '琛' to "chen", '璐' to "lu", '琦' to "qi",
        '瑶' to "yao", '萱' to "xuan", '蕾' to "lei", '萌' to "meng", '昇' to "sheng",
        // 平台 / 业务关键词
        '智' to "zhi", '谱' to "pu", '暗' to "an", '面' to "mian", '千' to "qian",
        '问' to "wen", '元' to "yuan", '豆' to "dou", '包' to "bao", '支' to "zhi",
        '付' to "fu", '宝' to "bao", '阿' to "a", '里' to "li", '百' to "bai",
        '度' to "du", '京' to "jing", '东' to "dong", '淘' to "tao", '闲' to "xian",
        '微' to "wei", '信' to "xin", '博' to "bo", '华' to "hua", '为' to "wei",
        '小' to "xiao", '米' to "mi", '荣' to "rong", '耀' to "yao", '网' to "wang",
        '易' to "yi", '云' to "yun", '飞' to "fei", '书' to "shu", '字' to "zi",
        '节' to "jie", '跳' to "tiao", '动' to "dong", '招' to "zhao", '商' to "shang",
        '银' to "yin", '行' to "hang", '工' to "gong", '建' to "jian", '农' to "nong",
        '邮' to "you", '储' to "chu", '平' to "ping", '安' to "an", '中' to "zhong",
        '国' to "guo", '联' to "lian", '通' to "tong", '移' to "yi", '电' to "dian",
        '知' to "zhi", '乎' to "hu", '红' to "hong", '美' to "mei", '团' to "tuan",
        '汽' to "qi", '水' to "shui", '密' to "mi",
        // AI / 科技品牌补充
        '清' to "qing", '言' to "yan", '文' to "wen", '心' to "xin", '义' to "yi",
        '川' to "chuan", '月' to "yue", '之' to "zhi", '阶' to "jie", '跃' to "yue",
        '星' to "xing", '辰' to "chen", '汤' to "tang", '旷' to "kuang", '视' to "shi",
        '依' to "yi", '图' to "tu", '从' to "cong", '寒' to "han", '武' to "wu",
        '纪' to "ji", '地' to "di", '线' to "xian", '黑' to "hei", '芝' to "zhi",
        '麻' to "ma", '摩' to "mo", '尔' to "er", '程' to "cheng", '壁' to "bi",
        '仞' to "ren", '燧' to "sui", '原' to "yuan", '数' to "shu", '芯' to "xin",
        '昆' to "kun", '仑' to "lun", '海' to "hai", '光' to "guang", '兆' to "zhao",
        '龙' to "long", '桨' to "jiang", '混' to "hun", '火' to "huo", '盘' to "pan",
        '古' to "gu", '悟' to "wu", '道' to "dao", '紫' to "zi", '太' to "tai",
        '初' to "chu", '界' to "jie", '己' to "ji", '理' to "li", '想' to "xiang",
        '蔚' to "wei", '来' to "lai", '鹏' to "peng", '哪' to "na", '吒' to "zha",
        '零' to "ling", '跑' to "pao", '极' to "ji", '氪' to "ke", '岚' to "lan",
        '维' to "wei", '深' to "shen", '蓝' to "lan", '势' to "shi", '仰' to "yang",
        '望' to "wang", '方' to "fang", '豹' to "bao", '加' to "jia", '族' to "zu",
        '努' to "nu", '比' to "bi", '亚' to "ya", '兴' to "xing", '派' to "pai",
        '械' to "xie", '革' to "ge", '命' to "ming", '神' to "shen", '舟' to "zhou",
        '雷' to "lei", '蛇' to "she", '外' to "wai", '人' to "ren",
        // 口语 / 二级字补充
        '喵' to "miao", '咪' to "mi", '吱' to "zhi", '咚' to "dong", '哗' to "hua",
        '啦' to "la", '哇' to "wa", '嗯' to "en", '哦' to "o", '噢' to "o",
        '喔' to "o", '呗' to "bei", '嘛' to "ma", '咯' to "ge"
    )

    /**
     * GB2312 一级汉字 396 个音节起始码（按拼音字母序，末音节为 zuo）。
     *
     * 末项 0xD7F2 是「昨」；0xD7F2..0xD7F9 均属于 zuo，最后一个一级汉字
     * 0xD7F9 是「座」。
     */
    private val SYLLABLE_STARTS: IntArray = intArrayOf(
        0xB0A1, 0xB0A3, 0xB0B0, 0xB0B9, 0xB0BC, 0xB0C5, 0xB0D7, 0xB0DF,
        0xB0EE, 0xB0FA, 0xB1AD, 0xB1BC, 0xB1C0, 0xB1C6, 0xB1DE, 0xB1EA,
        0xB1EE, 0xB1F2, 0xB1F8, 0xB2A3, 0xB2B8, 0xB2C1, 0xB2C2, 0xB2CD,
        0xB2D4, 0xB2D9, 0xB2DE, 0xB2E3, 0xB2E5, 0xB2F0, 0xB2F3, 0xB2FD,
        0xB3AC, 0xB3B5, 0xB3BB, 0xB3C5, 0xB3D4, 0xB3E4, 0xB3E9, 0xB3F5,
        0xB4A7, 0xB4A8, 0xB4AF, 0xB4B5, 0xB4BA, 0xB4C1, 0xB4C3, 0xB4CF,
        0xB4D5, 0xB4D6, 0xB4DA, 0xB4DD, 0xB4E5, 0xB4E8, 0xB4EE, 0xB4F4,
        0xB5A2, 0xB5B1, 0xB5B6, 0xB5C2, 0xB5C5, 0xB5CC, 0xB5DF, 0xB5EF,
        0xB5F8, 0xB6A1, 0xB6AA, 0xB6AB, 0xB6B5, 0xB6BC, 0xB6CB, 0xB6D1,
        0xB6D5, 0xB6DE, 0xB6EA, 0xB6F7, 0xB6F8, 0xB7A2, 0xB7AA, 0xB7BB,
        0xB7C6, 0xB7D2, 0xB7E1, 0xB7F0, 0xB7F1, 0xB7F2, 0xB8C1, 0xB8C3,
        0xB8C9, 0xB8D4, 0xB8DD, 0xB8E7, 0xB8F8, 0xB8F9, 0xB8FB, 0xB9A4,
        0xB9B3, 0xB9BC, 0xB9CE, 0xB9D4, 0xB9D7, 0xB9E2, 0xB9E5, 0xB9F5,
        0xB9F8, 0xB9FE, 0xBAA1, 0xBAA8, 0xBABB, 0xBABE, 0xBAC7, 0xBAD9,
        0xBADB, 0xBADF, 0xBAE4, 0xBAED, 0xBAF4, 0xBBA8, 0xBBB1, 0xBBB6,
        0xBBC4, 0xBBD2, 0xBBE7, 0xBBED, 0xBBF7, 0xBCCE, 0xBCDF, 0xBDA9,
        0xBDB6, 0xBDD2, 0xBDED, 0xBEA3, 0xBEBC, 0xBEBE, 0xBECF, 0xBEE8,
        0xBEEF, 0xBEF9, 0xBFA6, 0xBFAA, 0xBFAF, 0xBFB5, 0xBFBC, 0xBFC0,
        0xBFCF, 0xBFD3, 0xBFD5, 0xBFD9, 0xBFDD, 0xBFE4, 0xBFE9, 0xBFED,
        0xBFEF, 0xBFF7, 0xC0A4, 0xC0A8, 0xC0AC, 0xC0B3, 0xC0B6, 0xC0C5,
        0xC0CC, 0xC0D5, 0xC0D7, 0xC0E2, 0xC0E5, 0xC1A9, 0xC1AA, 0xC1B8,
        0xC1C3, 0xC1D0, 0xC1D5, 0xC1E1, 0xC1EF, 0xC1FA, 0xC2A5, 0xC2AB,
        0xC2BF, 0xC2CD, 0xC2D3, 0xC2D5, 0xC2DC, 0xC2E8, 0xC2F1, 0xC2F7,
        0xC3A2, 0xC3A8, 0xC3B4, 0xC3B5, 0xC3C5, 0xC3C8, 0xC3D0, 0xC3DE,
        0xC3E7, 0xC3EF, 0xC3F1, 0xC3F7, 0xC3FD, 0xC3FE, 0xC4B1, 0xC4B4,
        0xC4C3, 0xC4CA, 0xC4CF, 0xC4D2, 0xC4D3, 0xC4D8, 0xC4D9, 0xC4DB,
        0xC4DC, 0xC4DD, 0xC4E8, 0xC4EF, 0xC4F1, 0xC4F3, 0xC4FA, 0xC4FB,
        0xC5A3, 0xC5A7, 0xC5AB, 0xC5AE, 0xC5AF, 0xC5B0, 0xC5B2, 0xC5B6,
        0xC5B7, 0xC5BE, 0xC5C4, 0xC5CA, 0xC5D2, 0xC5D7, 0xC5DE, 0xC5E7,
        0xC5E9, 0xC5F7, 0xC6AA, 0xC6AE, 0xC6B2, 0xC6B4, 0xC6B9, 0xC6C2,
        0xC6CB, 0xC6DA, 0xC6FE, 0xC7A3, 0xC7B9, 0xC7C1, 0xC7D0, 0xC7D5,
        0xC7E0, 0xC7ED, 0xC7EF, 0xC7F7, 0xC8A6, 0xC8B1, 0xC8B9, 0xC8BB,
        0xC8BF, 0xC8C4, 0xC8C7, 0xC8C9, 0xC8D3, 0xC8D5, 0xC8D6, 0xC8E0,
        0xC8E3, 0xC8ED, 0xC8EF, 0xC8F2, 0xC8F4, 0xC8F6, 0xC8F9, 0xC8FD,
        0xC9A3, 0xC9A6, 0xC9AA, 0xC9AD, 0xC9AE, 0xC9AF, 0xC9B8, 0xC9BA,
        0xC9CA, 0xC9D2, 0xC9DD, 0xC9E9, 0xC9F9, 0xCAA6, 0xCAD5, 0xCADF,
        0xCBA2, 0xCBA4, 0xCBA8, 0xCBAA, 0xCBAD, 0xCBB1, 0xCBB5, 0xCBB9,
        0xCBC9, 0xCBD1, 0xCBD4, 0xCBE1, 0xCBE4, 0xCBEF, 0xCBF2, 0xCBFA,
        0xCCA5, 0xCCAE, 0xCCC0, 0xCCCD, 0xCCD8, 0xCCD9, 0xCCDD, 0xCCEC,
        0xCCF4, 0xCCF9, 0xCCFC, 0xCDA8, 0xCDB5, 0xCDB9, 0xCDC4, 0xCDC6,
        0xCDCC, 0xCDCF, 0xCDDA, 0xCDE1, 0xCDE3, 0xCDF4, 0xCDFE, 0xCEC1,
        0xCECB, 0xCECE, 0xCED7, 0xCEF4, 0xCFB9, 0xCFC6, 0xCFE0, 0xCFF4,
        0xD0A8, 0xD0BD, 0xD0C7, 0xD0D6, 0xD0DD, 0xD0E6, 0xD0F9, 0xD1A5,
        0xD1AB, 0xD1B9, 0xD1C9, 0xD1EA, 0xD1FB, 0xD2AC, 0xD2BB, 0xD2F0,
        0xD3A2, 0xD3B4, 0xD3B5, 0xD3C4, 0xD3D9, 0xD4A7, 0xD4BB, 0xD4C5,
        0xD4D1, 0xD4D4, 0xD4DB, 0xD4DF, 0xD4E2, 0xD4F0, 0xD4F4, 0xD4F5,
        0xD4F6, 0xD4FA, 0xD5AA, 0xD5B0, 0xD5C1, 0xD5D0, 0xD5DA, 0xD5E4,
        0xD5F4, 0xD6A5, 0xD6D0, 0xD6DB, 0xD6E9, 0xD7A5, 0xD7A7, 0xD7A8,
        0xD7AE, 0xD7B5, 0xD7BB, 0xD7BD, 0xD7C8, 0xD7D7, 0xD7DE, 0xD7E2,
        0xD7EA, 0xD7EC, 0xD7F0, 0xD7F2
    )

    /** 与 [SYLLABLE_STARTS] 一一对应的标准小写全拼。 */
    private val SYLLABLES: Array<String> = arrayOf(
        // A (5)
        "a", "ai", "an", "ang", "ao",
        // B (16)
        "ba", "bai", "ban", "bang", "bao", "bei", "ben", "beng", "bi", "bian",
        "biao", "bie", "bin", "bing", "bo", "bu",
        // C (33)
        "ca", "cai", "can", "cang", "cao", "ce", "ceng", "cha", "chai", "chan",
        "chang", "chao", "che", "chen", "cheng", "chi", "chong", "chou", "chu",
        "chuai", "chuan", "chuang", "chui", "chun", "chuo", "ci", "cong", "cou",
        "cu", "cuan", "cui", "cun", "cuo",
        // D (20)
        "da", "dai", "dan", "dang", "dao", "de", "deng", "di", "dian", "diao",
        "die", "ding", "diu", "dong", "dou", "du", "duan", "dui", "dun", "duo",
        // E (3)
        "e", "en", "er",
        // F (9)
        "fa", "fan", "fang", "fei", "fen", "feng", "fo", "fou", "fu",
        // G (19)
        "ga", "gai", "gan", "gang", "gao", "ge", "gei", "gen", "geng", "gong",
        "gou", "gu", "gua", "guai", "guan", "guang", "gui", "gun", "guo",
        // H (19)
        "ha", "hai", "han", "hang", "hao", "he", "hei", "hen", "heng", "hong",
        "hou", "hu", "hua", "huai", "huan", "huang", "hui", "hun", "huo",
        // J (14)
        "ji", "jia", "jian", "jiang", "jiao", "jie", "jin", "jing", "jiong", "jiu",
        "ju", "juan", "jue", "jun",
        // K (18)
        "ka", "kai", "kan", "kang", "kao", "ke", "ken", "keng", "kong", "kou",
        "ku", "kua", "kuai", "kuan", "kuang", "kui", "kun", "kuo",
        // L (25)
        "la", "lai", "lan", "lang", "lao", "le", "lei", "leng", "li", "lia",
        "lian", "liang", "liao", "lie", "lin", "ling", "liu", "long", "lou", "lu",
        "lv", "luan", "lue", "lun", "luo",
        // M (19)
        "ma", "mai", "man", "mang", "mao", "me", "mei", "men", "meng", "mi",
        "mian", "miao", "mie", "min", "ming", "miu", "mo", "mou", "mu",
        // N (23)
        "na", "nai", "nan", "nang", "nao", "ne", "nei", "nen", "neng", "ni",
        "nian", "niang", "niao", "nie", "nin", "ning", "niu", "nong", "nu", "nv",
        "nuan", "nue", "nuo",
        // O (2)
        "o", "ou",
        // P (16)
        "pa", "pai", "pan", "pang", "pao", "pei", "pen", "peng", "pi", "pian",
        "piao", "pie", "pin", "ping", "po", "pu",
        // Q (14)
        "qi", "qia", "qian", "qiang", "qiao", "qie", "qin", "qing", "qiong", "qiu",
        "qu", "quan", "que", "qun",
        // R (14)
        "ran", "rang", "rao", "re", "ren", "reng", "ri", "rong", "rou", "ru",
        "ruan", "rui", "run", "ruo",
        // S (34)
        "sa", "sai", "san", "sang", "sao", "se", "sen", "seng", "sha", "shai",
        "shan", "shang", "shao", "she", "shen", "sheng", "shi", "shou", "shu",
        "shua", "shuai", "shuan", "shuang", "shui", "shun", "shuo", "si", "song",
        "sou", "su", "suan", "sui", "sun", "suo",
        // T (19)
        "ta", "tai", "tan", "tang", "tao", "te", "teng", "ti", "tian", "tiao",
        "tie", "ting", "tong", "tou", "tu", "tuan", "tui", "tun", "tuo",
        // W (9)
        "wa", "wai", "wan", "wang", "wei", "wen", "weng", "wo", "wu",
        // X (14)
        "xi", "xia", "xian", "xiang", "xiao", "xie", "xin", "xing", "xiong", "xiu",
        "xu", "xuan", "xue", "xun",
        // Y (15)
        "ya", "yan", "yang", "yao", "ye", "yi", "yin", "ying", "yo", "yong",
        "you", "yu", "yuan", "yue", "yun",
        // Z (36)
        "za", "zai", "zan", "zang", "zao", "ze", "zei", "zen", "zeng", "zha",
        "zhai", "zhan", "zhang", "zhao", "zhe", "zhen", "zheng", "zhi", "zhong",
        "zhou", "zhu", "zhua", "zhuai", "zhuan", "zhuang", "zhui", "zhun", "zhuo",
        "zi", "zong", "zou", "zu", "zuan", "zui", "zun", "zuo"
    )

    private val pinyinCache = ConcurrentHashMap<Char, String>()

    init {
        check(SYLLABLE_STARTS.size == SYLLABLES.size) {
            "GB2312 音节分界表长度不一致: ${SYLLABLE_STARTS.size} != ${SYLLABLES.size}"
        }
    }

    /**
     * 单个字符转标准小写全拼。
     *
     * 先查补丁表，再对 CJK 统一表意文字做 GBK 编码查询；非汉字、无法映射或
     * 不在 GB2312 一级字范围内的字符返回 null。
     */
    fun pinyinOf(ch: Char): String? {
        CHAR_OVERRIDE_MAP[ch]?.let { return it }
        if (ch !in CJK_START..CJK_END) return null
        pinyinCache[ch]?.let { return it }
        val code = gb2312Code(ch) ?: return null
        if (code < FIRST_LEVEL_START || code > FIRST_LEVEL_END) return null
        val syllable = syllableAt(code)
        pinyinCache.putIfAbsent(ch, syllable)
        return syllable
    }

    /** 汉字取拼音首字母；ASCII 字母/数字取小写自身；其余返回 null。 */
    fun initialOf(ch: Char): Char? {
        if (ch in 'A'..'Z') return ch.lowercaseChar()
        if (ch in 'a'..'z' || ch in '0'..'9') return ch
        return pinyinOf(ch)?.firstOrNull()
    }

    /** 整串转小写全拼，忽略空白与标点。 */
    fun toFullPinyin(text: String): String = buildString(text.length * 2) {
        for (ch in text) {
            when {
                ch in 'A'..'Z' -> append(ch.lowercaseChar())
                ch in 'a'..'z' || ch in '0'..'9' -> append(ch)
                else -> {
                    val pinyin = pinyinOf(ch)
                    if (pinyin != null) append(pinyin)
                }
            }
        }
    }

    /**
     * 整串转首字母串。
     *
     * 汉字取拼音首字母；ASCII 字母/数字按词边界、驼峰边界和「字母→数字」边界
     * 提取首字母，例如 `DeepSeek -> ds`、`GPT-4o -> g4`、`支付宝 Alipay -> zfba`。
     */
    fun toInitials(text: String): String = buildString(text.length) {
        for (index in text.indices) {
            val ch = text[index]
            if (!isAsciiAlnum(ch)) {
                val pinyin = pinyinOf(ch)
                if (pinyin != null) append(pinyin[0])
                continue
            }

            val previous = if (index > 0) text[index - 1] else null
            val next = if (index + 1 < text.length) text[index + 1] else null
            val previousIsAlnum = previous != null && isAsciiAlnum(previous)
            val previousIsLower = previous != null && previous in 'a'..'z'
            val nextIsLower = next != null && next in 'a'..'z'
            val currentIsUpper = ch in 'A'..'Z'
            val currentIsDigit = ch in '0'..'9'
            val previousIsDigit = previous != null && previous in '0'..'9'

            val take = when {
                !previousIsAlnum -> true
                currentIsUpper && (previousIsLower || nextIsLower) -> true
                currentIsDigit && !previousIsDigit -> true
                else -> false
            }
            if (take) append(ch.lowercaseChar())
        }
    }

    /**
     * 多字段多词评分匹配。
     *
     * 空查询返回 1；查询按空白拆成最多 8 个词元，全部词元命中才返回正分
     * （AND 语义）。每个词元取所有字段中的最高分，首字段命中额外 +10，
     * 让标题/服务商名优先于备注。
     */
    fun matchScore(query: String, vararg fields: String?): Int {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return 1
        val tokens = trimmed.split(WHITESPACE).take(MAX_TOKENS)
        if (tokens.isEmpty()) return 1

        val prepared = fields.map { field -> if (field == null) null else FieldForms(field) }
        var total = 0
        for (rawToken in tokens) {
            if (rawToken.isEmpty()) continue
            val token = rawToken.lowercase()
            var best = 0
            for (index in prepared.indices) {
                val field = prepared[index] ?: continue
                val score = scoreToken(token, field, index == 0)
                if (score > best) best = score
            }
            if (best == 0) return 0
            total += best
        }
        return total
    }

    /** 是否命中。 */
    fun matches(query: String, vararg fields: String?): Boolean = matchScore(query, *fields) > 0

    private fun gb2312Code(ch: Char): Int? {
        val bytes = ch.toString().toByteArray(GB_CHARSET)
        if (bytes.size != 2) return null
        val high = bytes[0].toInt() and 0xFF
        val low = bytes[1].toInt() and 0xFF
        if (high < 0xB0 || high > 0xD7 || low < 0xA1 || low > 0xFE) return null
        return (high shl 8) or low
    }

    private fun syllableAt(code: Int): String {
        var low = 0
        var high = SYLLABLE_STARTS.lastIndex
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            if (SYLLABLE_STARTS[mid] <= code) low = mid else high = mid - 1
        }
        return SYLLABLES[low]
    }

    private fun scoreToken(token: String, field: FieldForms, firstField: Boolean): Int {
        val lower = field.lower
        var score = when {
            lower == token -> 100
            lower.startsWith(token) -> 85
            lower.contains(token) -> 70
            else -> 0
        }

        if (score == 0) {
            val asciiAlnum = token.all(::isAsciiAlnum)
            if (asciiAlnum) {
                val initials = field.initials
                score = when {
                    initials.startsWith(token) -> 65
                    initials.contains(token) -> 55
                    token.length >= 2 && field.fullPinyin.startsWith(token) -> 50
                    token.length >= 2 && field.fullPinyin.contains(token) -> 42
                    else -> 0
                }
            }
            if (score == 0 && token.length >= 2 && token.all(::isAsciiLetter) &&
                isSubsequence(token, field.initials)
            ) {
                score = 28
            }
        }

        return when {
            score == 0 -> 0
            firstField -> score + 10
            else -> score
        }
    }

    private fun isSubsequence(needle: String, haystack: String): Boolean {
        var index = 0
        for (ch in haystack) {
            if (ch == needle[index]) {
                index++
                if (index == needle.length) return true
            }
        }
        return false
    }

    private fun isAsciiAlnum(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9'

    private fun isAsciiLetter(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z'

    private class FieldForms(text: String) {
        val lower: String = text.lowercase()
        val initials: String by lazy(LazyThreadSafetyMode.NONE) { PinyinSearch.toInitials(text) }
        val fullPinyin: String by lazy(LazyThreadSafetyMode.NONE) { PinyinSearch.toFullPinyin(text) }
    }
}
