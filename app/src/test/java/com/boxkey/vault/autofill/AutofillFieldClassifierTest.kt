package com.boxkey.vault.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AutofillFieldClassifier] 的纯 JVM 单测（JUnit 4，无需设备）。
 *
 * 这些用例锁死自动填充的两条底线：
 * 1. 该填的登录框要认出来（原生 App、WebView、中文提示、无提示极简页）；
 * 2. 不该弹的输入框绝不能弹（搜索、评论、验证码、地址、信用卡、焦点隔离）。
 */
class AutofillFieldClassifierTest {

    // ---------- 1. 标准 Android autofillHints ----------

    @Test
    fun `标准 Android autofillHints 识别用户名与密码`() {
        val username = snapshot(0, autofillHints = listOf("username"))
        val password = snapshot(1, autofillHints = listOf("password"))

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(username))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(password))

        val result = AutofillFieldClassifier.parse(listOf(username, password))
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertNull(result.otpIndex)
        assertEquals(FieldRole.IGNORE, result.focusedRole)
        assertTrue(result.hasCredentials)
        assertFalse(result.hasOtp)
        assertFalse(result.isEmpty)
    }

    // ---------- 2. HTML autocomplete + 域名提取 ----------

    @Test
    fun `HTML autocomplete 识别凭据并提取小写域名`() {
        val username = snapshot(
            index = 0,
            autofillHints = emptyList(),
            htmlTag = "input",
            htmlInputType = "text",
            htmlName = "loginId",
            htmlAutocomplete = " username ",
            isEditable = false,
            webDomain = "  Login.Example.COM ",
            webScheme = " HTTPS "
        )
        val password = snapshot(
            index = 1,
            htmlTag = "input",
            htmlInputType = "password",
            htmlAutocomplete = "current-password",
            isEditable = false,
            isFocused = true
        )

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(username))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(password))

        val result = AutofillFieldClassifier.parse(listOf(username, password))
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertEquals(FieldRole.PASSWORD, result.focusedRole)
        assertEquals("login.example.com", result.webDomain)
        assertEquals("https", result.webScheme)
    }

    // ---------- 3. HTML type=email / password ----------

    @Test
    fun `HTML 邮箱与密码类型无需 autocomplete 也能识别`() {
        val username = snapshot(
            index = 0,
            htmlTag = "input",
            htmlInputType = "EMAIL",
            isEditable = false,
            isFocused = true
        )
        val password = snapshot(
            index = 1,
            htmlTag = "input",
            htmlInputType = "password",
            isEditable = false
        )

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(username))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(password))

        val result = AutofillFieldClassifier.parse(listOf(username, password))
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertEquals(FieldRole.USERNAME, result.focusedRole)
    }

    // ---------- 4. Android InputType 位掩码 ----------

    @Test
    fun `Android InputType 位掩码覆盖密码与邮箱变体`() {
        val text = AutofillFieldClassifier.TYPE_CLASS_TEXT
        val number = AutofillFieldClassifier.TYPE_CLASS_NUMBER
        val textPassword = AutofillFieldClassifier.TYPE_TEXT_VARIATION_PASSWORD
        val visiblePassword = AutofillFieldClassifier.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        val webPassword = AutofillFieldClassifier.TYPE_TEXT_VARIATION_WEB_PASSWORD
        val numberPassword = AutofillFieldClassifier.TYPE_NUMBER_VARIATION_PASSWORD
        val email = AutofillFieldClassifier.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val webEmail = AutofillFieldClassifier.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS

        assertEquals(
            FieldRole.PASSWORD,
            AutofillFieldClassifier.classifyNode(snapshot(0, inputType = text or textPassword))
        )
        assertEquals(
            FieldRole.PASSWORD,
            AutofillFieldClassifier.classifyNode(snapshot(1, inputType = number or numberPassword))
        )
        assertEquals(
            FieldRole.PASSWORD,
            AutofillFieldClassifier.classifyNode(snapshot(2, inputType = text or visiblePassword))
        )
        assertEquals(
            FieldRole.PASSWORD,
            AutofillFieldClassifier.classifyNode(snapshot(3, inputType = text or webPassword))
        )
        assertEquals(
            FieldRole.USERNAME,
            AutofillFieldClassifier.classifyNode(snapshot(4, inputType = text or email))
        )
        assertEquals(
            FieldRole.USERNAME,
            AutofillFieldClassifier.classifyNode(snapshot(5, inputType = text or webEmail))
        )

        assertTrue(AutofillFieldClassifier.isPasswordInputType(text or textPassword))
        assertTrue(AutofillFieldClassifier.isPasswordInputType(number or numberPassword))
        assertFalse(AutofillFieldClassifier.isPasswordInputType(text or email))
        assertTrue(AutofillFieldClassifier.isEmailInputType(text or email))
        assertFalse(AutofillFieldClassifier.isEmailInputType(text or textPassword))

        // 兼容只传 variation 常量的调用方：0x10 / 0x20 / 0x80 也应被识别。
        assertEquals(
            FieldRole.PASSWORD,
            AutofillFieldClassifier.classifyNode(snapshot(6, inputType = textPassword))
        )
        assertEquals(
            FieldRole.PASSWORD,
            AutofillFieldClassifier.classifyNode(snapshot(7, inputType = numberPassword))
        )
        assertEquals(
            FieldRole.USERNAME,
            AutofillFieldClassifier.classifyNode(snapshot(8, inputType = email))
        )
        assertTrue(AutofillFieldClassifier.isPasswordInputType(numberPassword))
        assertTrue(AutofillFieldClassifier.isEmailInputType(email))

        val parsed = AutofillFieldClassifier.parse(
            listOf(
                snapshot(0, inputType = text or email),
                snapshot(1, inputType = text or textPassword)
            )
        )
        assertIndex(0, parsed.usernameIndex)
        assertIndex(1, parsed.passwordIndex)
    }

    // ---------- 5. 中文原生 App 提示词 ----------

    @Test
    fun `中文原生 App 提示词识别手机号邮箱与密码`() {
        val username = snapshot(0, hint = "手机号/邮箱", isFocused = true)
        val password = snapshot(1, hint = "请输入密码")

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(username))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(password))

        val result = AutofillFieldClassifier.parse(listOf(username, password))
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertEquals(FieldRole.USERNAME, result.focusedRole)
    }

    // ---------- 6. 结构邻近回退 ----------

    @Test
    fun `结构邻近回退识别无任何提示的用户名框`() {
        // 极简原生登录页：上面一个纯文本输入框，既无 hint 也无 id；下面紧挨密码框。
        val bareInput = snapshot(
            index = 0,
            htmlTag = "input",
            htmlInputType = "text",
            isEditable = false
        )
        val password = snapshot(1, hint = "密码")

        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(bareInput))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(password))

        val result = AutofillFieldClassifier.parse(listOf(bareInput, password))
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertEquals(FieldRole.IGNORE, result.focusedRole)
        assertTrue(result.hasCredentials)
    }

    // ---------- 7. 黑名单拦截 ----------

    @Test
    fun `黑名单拦截搜索评论验证码卡号与地址`() {
        val search = snapshot(0, hint = "搜索商品", idEntry = "search_box")
        val comment = snapshot(1, hint = "发表评论")
        val captcha = snapshot(2, hint = "请输入图形验证码")
        val card = snapshot(3, hint = "信用卡卡号", idEntry = "card_number")
        val address = snapshot(4, hint = "收货地址")
        val creditCardHint = snapshot(5, autofillHints = listOf("creditCardNumber"))
        val postalHint = snapshot(6, autofillHints = listOf("postalAddress"))

        val nodes = listOf(search, comment, captcha, card, address, creditCardHint, postalHint)
        nodes.forEach { node ->
            assertEquals(
                "节点 ${node.index} 应被黑名单拦截",
                FieldRole.IGNORE,
                AutofillFieldClassifier.classifyNode(node)
            )
        }

        val result = AutofillFieldClassifier.parse(nodes)
        assertTrue(result.isEmpty)
        assertNull(result.usernameIndex)
        assertNull(result.passwordIndex)
        assertNull(result.otpIndex)
    }

    // ---------- 8. 焦点隔离 ----------

    @Test
    fun `焦点在搜索框时返回空结果不弹填充`() {
        val search = snapshot(
            index = 0,
            hint = "搜索商品",
            idEntry = "search_box",
            isFocused = true,
            webDomain = "Example.com",
            webScheme = "HTTPS"
        )
        val username = snapshot(1, autofillHints = listOf("username"))
        val password = snapshot(2, autofillHints = listOf("password"))

        val result = AutofillFieldClassifier.parse(listOf(search, username, password))
        assertTrue(result.isEmpty)
        assertNull(result.usernameIndex)
        assertNull(result.passwordIndex)
        assertNull(result.otpIndex)
        assertEquals(FieldRole.IGNORE, result.focusedRole)
        // 来源域名仍然保留，方便日志判断「在哪个站点被抑制」。
        assertEquals("example.com", result.webDomain)
        assertEquals("https", result.webScheme)
    }

    // ---------- 9. 无焦点 onSaveRequest ----------

    @Test
    fun `无焦点 onSaveRequest 场景仍能提取字段`() {
        val nodes = listOf(
            snapshot(0, autofillHints = listOf("emailAddress")),
            snapshot(1, autofillHints = listOf("password"))
        )
        assertTrue(nodes.none { it.isFocused })
        // emailAddress 含 address 子串，不能因此被收货地址黑名单误杀。
        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(nodes[0]))

        val result = AutofillFieldClassifier.parse(nodes)
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertEquals(FieldRole.IGNORE, result.focusedRole)
        assertTrue(result.hasCredentials)
        assertFalse(result.isEmpty)
    }

    // ---------- 9b. 邮箱地址与收货地址消歧 ----------

    @Test
    fun `邮箱地址关键词不被收货地址黑名单误杀`() {
        val emailHint = snapshot(0, hint = "Email address")
        val emailId = snapshot(1, idEntry = "email_address")
        val splitAutocomplete = snapshot(
            2,
            htmlTag = "input",
            htmlInputType = "text",
            htmlAutocomplete = "email address",
            isEditable = false
        )
        val postal = snapshot(3, hint = "Shipping address")

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(emailHint))
        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(emailId))
        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(splitAutocomplete))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(postal))
    }

    // ---------- 10. 2FA / OTP ----------

    @Test
    fun `显式 one-time-code 识别为 OTP 并优先焦点节点`() {
        val nodes = listOf(
            snapshot(0, autofillHints = listOf("username")),
            snapshot(1, autofillHints = listOf("password")),
            snapshot(2, autofillHints = listOf("one-time-code"), isFocused = true)
        )
        assertEquals(FieldRole.OTP, AutofillFieldClassifier.classifyNode(nodes[2]))

        val result = AutofillFieldClassifier.parse(nodes)
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertIndex(2, result.otpIndex)
        assertEquals(FieldRole.OTP, result.focusedRole)
        assertTrue(result.hasOtp)
        assertTrue(result.hasCredentials)
        assertFalse(result.isEmpty)
    }

    @Test
    fun `中文动态码与两步验证识别为 OTP`() {
        val username = snapshot(0, hint = "账号")
        val otp = snapshot(1, hint = "输入两步验证码 / 动态码", isFocused = true)

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(username))
        assertEquals(FieldRole.OTP, AutofillFieldClassifier.classifyNode(otp))

        val result = AutofillFieldClassifier.parse(listOf(username, otp))
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.otpIndex)
        assertEquals(FieldRole.OTP, result.focusedRole)
        assertTrue(result.hasOtp)
    }

    // ---------- 11. 隐藏 / 不可编辑节点 ----------

    @Test
    fun `隐藏节点与非文本 HTML 输入被忽略`() {
        val invisible = snapshot(
            0,
            autofillHints = listOf("password"),
            isEditable = true,
            isVisible = false
        )
        val hiddenHtml = snapshot(
            1,
            hint = "password",
            htmlTag = "input",
            htmlInputType = "hidden",
            isEditable = true
        )
        val notEditable = snapshot(2, autofillHints = listOf("username"), isEditable = false)
        val checkbox = snapshot(
            3,
            hint = "密码",
            htmlTag = "input",
            htmlInputType = "checkbox",
            isEditable = false
        )

        listOf(invisible, hiddenHtml, notEditable, checkbox).forEach { node ->
            assertEquals(
                "节点 ${node.index} 不应参与分类",
                FieldRole.IGNORE,
                AutofillFieldClassifier.classifyNode(node)
            )
        }
        assertTrue(AutofillFieldClassifier.parse(listOf(invisible, hiddenHtml, notEditable, checkbox)).isEmpty)
    }

    // ---------- 12. 密码焦点对齐 ----------

    @Test
    fun `修改密码页优先选择当前焦点的密码框`() {
        val nodes = listOf(
            snapshot(0, autofillHints = listOf("username")),
            snapshot(1, hint = "原密码"),
            snapshot(2, hint = "新密码", isFocused = true),
            snapshot(3, hint = "确认新密码")
        )

        val result = AutofillFieldClassifier.parse(nodes)
        assertIndex(0, result.usernameIndex)
        assertIndex(2, result.passwordIndex)
        assertEquals(FieldRole.PASSWORD, result.focusedRole)
    }

    // ---------- 13. 忘记密码入口 ----------

    @Test
    fun `忘记密码入口不当作密码框`() {
        val forgot = snapshot(0, idEntry = "forgot_password_link", hint = "忘记密码？")
        val reset = snapshot(1, idEntry = "reset_link_password", hint = "重置密码")

        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(forgot))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(reset))
        assertTrue(AutofillFieldClassifier.parse(listOf(forgot, reset)).isEmpty)
    }

    // ---------- 14. HTML search 类型 ----------

    @Test
    fun `HTML search 类型直接忽略`() {
        val search = snapshot(
            index = 0,
            htmlTag = "input",
            htmlInputType = "SEARCH",
            htmlName = "username",
            isEditable = false
        )
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(search))
        assertTrue(AutofillFieldClassifier.parse(listOf(search)).isEmpty)
    }

    // ---------- 15. 多个焦点取最后一个 ----------

    @Test
    fun `多个焦点节点时取最后一个`() {
        val nodes = listOf(
            snapshot(0, autofillHints = listOf("username"), isFocused = true),
            snapshot(1, autofillHints = listOf("email"), isFocused = true),
            snapshot(2, autofillHints = listOf("password"))
        )

        val result = AutofillFieldClassifier.parse(nodes)
        assertIndex(1, result.usernameIndex)
        assertIndex(2, result.passwordIndex)
        assertEquals(FieldRole.USERNAME, result.focusedRole)
    }

    // ---------- 16. 域名与协议提取 ----------

    @Test
    fun `域名与协议提取规则`() {
        val blankDomain = snapshot(0, webDomain = "   ", webScheme = "https")
        val firstReal = snapshot(1, webDomain = " Example.COM ", webScheme = " HTTPS ")
        val later = snapshot(2, webDomain = "other.com", webScheme = "http")

        val result = AutofillFieldClassifier.parse(listOf(blankDomain, firstReal, later))
        assertEquals("example.com", result.webDomain)
        assertEquals("https", result.webScheme)
        assertTrue(result.isEmpty)

        val none = AutofillFieldClassifier.parse(emptyList())
        assertNull(none.webDomain)
        assertNull(none.webScheme)
        assertTrue(none.isEmpty)
    }

    // ---------- 17. 结果模型状态 ----------

    @Test
    fun `ParsedFormResult 状态组合`() {
        val empty = ParsedFormResult()
        assertFalse(empty.hasCredentials)
        assertFalse(empty.hasOtp)
        assertTrue(empty.isEmpty)

        val userOnly = ParsedFormResult(usernameIndex = 0)
        assertTrue(userOnly.hasCredentials)
        assertFalse(userOnly.hasOtp)
        assertFalse(userOnly.isEmpty)

        val otpOnly = ParsedFormResult(otpIndex = 2)
        assertFalse(otpOnly.hasCredentials)
        assertTrue(otpOnly.hasOtp)
        assertFalse(otpOnly.isEmpty)

        val full = ParsedFormResult(usernameIndex = 0, passwordIndex = 1, otpIndex = 2)
        assertTrue(full.hasCredentials)
        assertTrue(full.hasOtp)
        assertFalse(full.isEmpty)
    }

    // ---------- 18. 图形验证码伪装成 password 类型 ----------

    @Test
    fun `密码类型但命中图形验证码关键字时忽略`() {
        val htmlCaptcha = snapshot(
            index = 0,
            hint = "请输入图片验证码",
            htmlTag = "input",
            htmlInputType = "password",
            isEditable = false
        )
        val androidCaptcha = snapshot(
            index = 1,
            hint = "captcha",
            inputType = AutofillFieldClassifier.TYPE_CLASS_TEXT or
                AutofillFieldClassifier.TYPE_TEXT_VARIATION_PASSWORD
        )

        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(htmlCaptcha))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(androidCaptcha))
        assertTrue(AutofillFieldClassifier.parse(listOf(htmlCaptcha, androidCaptcha)).isEmpty)
    }

    // ---------- 19. 显式提示优先级 ----------

    @Test
    fun `显式提示优先于关键词黑名单`() {
        val explicitUsername = snapshot(
            0,
            autofillHints = listOf("username"),
            htmlName = "search_box",
            htmlInputType = "text"
        )
        val explicitCard = snapshot(
            1,
            autofillHints = listOf("creditCardNumber"),
            hint = "请输入密码"
        )
        val explicitPassword = snapshot(
            2,
            htmlAutocomplete = "current-password",
            htmlInputType = "text"
        )
        val explicitSearch = snapshot(
            3,
            htmlAutocomplete = "search",
            htmlTag = "input",
            htmlInputType = "password",
            isEditable = false
        )
        val explicitOtp = snapshot(4, autofillHints = listOf("smsOTPCode"))

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(explicitUsername))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(explicitCard))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(explicitPassword))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(explicitSearch))
        assertEquals(FieldRole.OTP, AutofillFieldClassifier.classifyNode(explicitOtp))
    }

    // ---------- 20. autocomplete 多词语义 ----------

    @Test
    fun `HTML autocomplete 多词与排除语义`() {
        val username = snapshot(
            0,
            htmlTag = "input",
            htmlInputType = "text",
            htmlAutocomplete = "section-login username webauthn",
            isEditable = false
        )
        val address = snapshot(
            1,
            htmlTag = "input",
            htmlInputType = "text",
            htmlAutocomplete = "section-shipping shipping street-address",
            isEditable = false
        )
        val card = snapshot(
            2,
            htmlTag = "input",
            htmlInputType = "text",
            htmlAutocomplete = "section-payment cc-number",
            isEditable = false
        )
        val otp = snapshot(
            3,
            htmlTag = "input",
            htmlInputType = "text",
            htmlAutocomplete = "one-time-code",
            isEditable = false
        )
        val email = snapshot(
            4,
            htmlTag = "input",
            htmlInputType = "text",
            htmlAutocomplete = "email",
            isEditable = false
        )

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(username))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(address))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(card))
        assertEquals(FieldRole.OTP, AutofillFieldClassifier.classifyNode(otp))
        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(email))
    }

    // ---------- 21. 非文本 HTML 类型全量覆盖 ----------

    @Test
    fun `非文本 HTML 类型全量忽略`() {
        val nonTextTypes = listOf(
            "hidden", "submit", "button", "checkbox", "radio",
            "file", "image", "reset", "range", "color", "date", "time", "HIDDEN"
        )
        nonTextTypes.forEach { type ->
            val node = snapshot(
                index = 0,
                autofillHints = listOf("password"),
                htmlTag = "input",
                htmlInputType = type,
                isEditable = false
            )
            assertEquals(
                "HTML type=$type 不应参与分类",
                FieldRole.IGNORE,
                AutofillFieldClassifier.classifyNode(node)
            )
        }
    }

    // ---------- 22. 焦点在无关输入框且无结构关系 ----------

    @Test
    fun `焦点在无关输入框时抑制填充`() {
        val nodes = listOf(
            snapshot(0, autofillHints = listOf("username")),
            snapshot(1, autofillHints = listOf("password")),
            snapshot(2, hint = "发表评论", isFocused = true)
        )

        val result = AutofillFieldClassifier.parse(nodes)
        assertTrue(result.isEmpty)
        assertNull(result.usernameIndex)
        assertNull(result.passwordIndex)
        assertEquals(FieldRole.IGNORE, result.focusedRole)
    }

    // ---------- 23. 结构回退只认密码框紧邻的普通输入框 ----------

    @Test
    fun `结构回退跳过黑名单输入框`() {
        val bareInput = snapshot(0, hint = null, idEntry = null)
        val searchType = snapshot(
            1,
            htmlTag = "input",
            htmlInputType = "search",
            isEditable = false
        )
        val searchKeyword = snapshot(2, hint = "搜索", idEntry = "search_box")
        val password = snapshot(3, hint = "密码")

        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(bareInput))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(searchType))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(searchKeyword))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(password))

        val result = AutofillFieldClassifier.parse(listOf(bareInput, searchType, searchKeyword, password))
        assertIndex(0, result.usernameIndex)
        assertIndex(3, result.passwordIndex)
    }

    // ---------- 24. 索引使用快照自带的 index ----------

    @Test
    fun `返回索引使用快照自带的 index`() {
        val nodes = listOf(
            snapshot(10, autofillHints = listOf("username")),
            snapshot(11, autofillHints = listOf("password"), isFocused = true)
        )

        val result = AutofillFieldClassifier.parse(nodes)
        assertIndex(10, result.usernameIndex)
        assertIndex(11, result.passwordIndex)
        assertEquals(FieldRole.PASSWORD, result.focusedRole)
    }

    // ---------- 25. 焦点正好在结构回退用户名框 ----------

    @Test
    fun `焦点在结构回退用户名框时仍返回填充`() {
        val bareInput = snapshot(
            index = 0,
            htmlTag = "input",
            htmlInputType = "text",
            isEditable = false,
            isFocused = true
        )
        val password = snapshot(1, hint = "密码")

        val result = AutofillFieldClassifier.parse(listOf(bareInput, password))
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertEquals(FieldRole.USERNAME, result.focusedRole)
        assertFalse(result.isEmpty)
    }

    // ---------- 26. 目标字段域名优先 ----------

    @Test
    fun `目标字段域名优先于前部无关节点的域名`() {
        // 页面顶部可能是第三方登录 / 广告 iframe，域名不能张冠李戴到真正的登录框上。
        val unrelated = snapshot(
            index = 0,
            webDomain = "accounts.google.com",
            webScheme = "https"
        )
        val username = snapshot(
            index = 1,
            autofillHints = listOf("username"),
            webDomain = "evil.com",
            webScheme = "https"
        )
        val password = snapshot(
            index = 2,
            autofillHints = listOf("password"),
            webDomain = "evil.com",
            webScheme = "https"
        )

        val result = AutofillFieldClassifier.parse(listOf(unrelated, username, password))
        assertIndex(1, result.usernameIndex)
        assertIndex(2, result.passwordIndex)
        assertEquals("evil.com", result.webDomain)
        assertEquals("https", result.webScheme)
        assertFalse(result.crossOriginDetected)
    }

    // ---------- 27. 跨域 iframe：焦点在用户名框 ----------

    @Test
    fun `跨域 iframe 焦点在用户名框时剥离跨域密码框`() {
        val username = snapshot(
            index = 0,
            autofillHints = listOf("username"),
            isFocused = true,
            webDomain = "a.com",
            webScheme = "https"
        )
        val password = snapshot(
            index = 1,
            autofillHints = listOf("password"),
            webDomain = "evil.com",
            webScheme = "https"
        )

        val result = AutofillFieldClassifier.parse(listOf(username, password))
        assertIndex(0, result.usernameIndex)
        assertNull(result.passwordIndex)
        assertEquals(FieldRole.USERNAME, result.focusedRole)
        assertTrue(result.crossOriginDetected)
        assertEquals("a.com", result.webDomain)
        assertEquals("https", result.webScheme)
    }

    // ---------- 28. 跨域 iframe：焦点在密码框 ----------

    @Test
    fun `跨域 iframe 焦点在密码框时剥离跨域用户名框`() {
        val username = snapshot(
            index = 0,
            autofillHints = listOf("username"),
            webDomain = "a.com",
            webScheme = "https"
        )
        val password = snapshot(
            index = 1,
            autofillHints = listOf("password"),
            isFocused = true,
            webDomain = "evil.com",
            webScheme = "https"
        )

        val result = AutofillFieldClassifier.parse(listOf(username, password))
        assertNull(result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertEquals(FieldRole.PASSWORD, result.focusedRole)
        assertTrue(result.crossOriginDetected)
        assertEquals("evil.com", result.webDomain)
        assertEquals("https", result.webScheme)
    }

    // ---------- 29. 跨域 iframe：无焦点保存 ----------

    @Test
    fun `无焦点保存时剥离跨域用户名框`() {
        val username = snapshot(
            index = 0,
            autofillHints = listOf("username"),
            webDomain = "a.com",
            webScheme = "https"
        )
        val password = snapshot(
            index = 1,
            autofillHints = listOf("password"),
            webDomain = "evil.com",
            webScheme = "https"
        )

        val result = AutofillFieldClassifier.parse(listOf(username, password))
        assertNull(result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertEquals(FieldRole.IGNORE, result.focusedRole)
        assertTrue(result.crossOriginDetected)
        assertEquals("evil.com", result.webDomain)
        assertEquals("https", result.webScheme)
    }

    // ---------- 30. 同域不误报 ----------

    @Test
    fun `同域用户名与密码框不触发跨域拦截`() {
        // 大小写差异属于同一站点，不能触发跨域拦截。
        val username = snapshot(
            index = 0,
            autofillHints = listOf("username"),
            webDomain = "Login.GitHub.COM",
            webScheme = "HTTPS"
        )
        val password = snapshot(
            index = 1,
            autofillHints = listOf("password"),
            webDomain = "login.github.com",
            webScheme = "https"
        )

        val result = AutofillFieldClassifier.parse(listOf(username, password))
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertFalse(result.crossOriginDetected)
        assertEquals("login.github.com", result.webDomain)
        assertEquals("https", result.webScheme)
    }

    // ---------- 31. Via/WebView：type=email + VISIBLE_PASSWORD ----------

    @Test
    fun `Via 邮箱框 html type email 配 VISIBLE_PASSWORD 仍判用户名`() {
        // WebView / ROM 会给 <input type="email"> 设 VISIBLE_PASSWORD 关闭拼写检查。
        val visiblePassword = AutofillFieldClassifier.TYPE_CLASS_TEXT or
            AutofillFieldClassifier.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        val email = snapshot(
            index = 0,
            hint = "邮箱",
            htmlTag = "input",
            htmlInputType = "email",
            inputType = visiblePassword,
            isFocused = true
        )
        val password = snapshot(
            index = 1,
            htmlTag = "input",
            htmlInputType = "password",
            inputType = AutofillFieldClassifier.TYPE_CLASS_TEXT or
                AutofillFieldClassifier.TYPE_TEXT_VARIATION_PASSWORD
        )

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(email))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(password))

        val result = AutofillFieldClassifier.parse(listOf(email, password))
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertTrue(result.passwordFromStrongSignal)
        assertEquals(FieldRole.USERNAME, result.focusedRole)
        assertIndex(0, result.focusedIndex)
    }

    // ---------- 32. 包装节点 / 无 htmlInputType 的邮箱框 ----------

    @Test
    fun `包装节点邮箱框与真实密码框分级选中密码`() {
        val visiblePassword = AutofillFieldClassifier.TYPE_CLASS_TEXT or
            AutofillFieldClassifier.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        val maskedPassword = AutofillFieldClassifier.TYPE_CLASS_TEXT or
            AutofillFieldClassifier.TYPE_TEXT_VARIATION_PASSWORD
        val nodes = listOf(
            // 包装节点：既没有 htmlInputType，也没有密码关键词，只是被标成 VISIBLE_PASSWORD。
            snapshot(0, hint = "邮箱", inputType = visiblePassword),
            snapshot(1, hint = "密码", inputType = maskedPassword)
        )

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(nodes[0]))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(nodes[1]))

        val result = AutofillFieldClassifier.parse(nodes, requireFocus = false)
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertTrue(result.passwordFromStrongSignal)
    }

    // ---------- 33. 极简双框保存场景 ----------

    @Test
    fun `极简双框保存场景不会把邮箱选成密码`() {
        val visiblePassword = AutofillFieldClassifier.TYPE_CLASS_TEXT or
            AutofillFieldClassifier.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        val maskedPassword = AutofillFieldClassifier.TYPE_CLASS_TEXT or
            AutofillFieldClassifier.TYPE_TEXT_VARIATION_PASSWORD
        // 两个节点都只有 inputType，无 hint / id / htmlInputType：
        // 原逻辑会把第一个（邮箱）当密码，并且因为密码已占位而丢掉真正的密码框。
        val nodes = listOf(
            snapshot(0, inputType = visiblePassword, textValue = "123@qq.com"),
            snapshot(1, inputType = maskedPassword, textValue = "RealPass")
        )

        val result = AutofillFieldClassifier.parse(nodes, requireFocus = false)
        assertIndex(0, result.usernameIndex)
        assertIndex(1, result.passwordIndex)
        assertTrue(result.passwordFromStrongSignal)
        assertEquals(FieldRole.IGNORE, result.focusedRole)
    }

    // ---------- 34. 找回密码提示 ----------

    @Test
    fun `找回密码提示的邮箱框判用户名`() {
        val recover = snapshot(0, hint = "请输入邮箱（用于找回密码）")
        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(recover))
    }

    // ---------- 35. 模糊合并标签 ----------

    @Test
    fun `模糊合并标签不误判为密码`() {
        val merged = snapshot(0, hint = "邮箱/密码")
        val mergedCn = snapshot(1, hint = "账号密码")

        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(merged))
        assertEquals(FieldRole.IGNORE, AutofillFieldClassifier.classifyNode(mergedCn))
    }

    // ---------- 35b. 同时含用户名与密码关键词的真实密码框不被误杀 ----------

    @Test
    fun `同时含用户名与密码关键词的真实密码框仍判密码`() {
        // 中文邮箱站：hint 同时含「邮箱」与「密码」，但是真实密码框。
        val cnHint = snapshot(0, hint = "请输入邮箱密码")
        // 英文站：id / name 里的 login、account 是账号语境，但整串仍是密码框。
        val loginId = snapshot(1, idEntry = "login_password")
        val accountName = snapshot(2, htmlName = "account_pwd")

        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(cnHint))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(loginId))
        assertEquals(FieldRole.PASSWORD, AutofillFieldClassifier.classifyNode(accountName))
    }

    // ---------- 36. 保存场景焦点在无关按钮上 ----------

    @Test
    fun `保存场景焦点在无关按钮上仍能解析凭据`() {
        val nodes = listOf(
            snapshot(0, autofillHints = listOf("emailAddress")),
            snapshot(1, autofillHints = listOf("password")),
            snapshot(2, hint = "登录", isFocused = true)
        )

        // 填充场景会被焦点门禁拦下。
        assertTrue(AutofillFieldClassifier.parse(nodes).isEmpty)

        // 保存场景（requireFocus = false）不受焦点影响。
        val saved = AutofillFieldClassifier.parse(nodes, requireFocus = false)
        assertIndex(0, saved.usernameIndex)
        assertIndex(1, saved.passwordIndex)
        assertTrue(saved.hasCredentials)
    }

    // ---------- 37. Chromium WebView htmlInfo 的 id / label ----------

    @Test
    fun `仅 WebView htmlId 的两步登录用户名框判用户名`() {
        // 真机 Via 7.5.0：`idEntry` 恒为 null，HTML id 只在 htmlInfo.attributes 里。
        // 解析层会把 attributes["id"] 兜底进 idEntry，这里模拟兜底后的快照。
        val usernameOnly = snapshot(
            index = 0,
            idEntry = "user_email",
            htmlTag = "input",
            htmlInputType = "text",
            isEditable = false
        )

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(usernameOnly))

        // 两步登录第 1 步：整页无密码框，仍必须识别出用户名框。
        val result = AutofillFieldClassifier.parse(listOf(usernameOnly))
        assertIndex(0, result.usernameIndex)
        assertNull(result.passwordIndex)
        assertEquals(FieldRole.IGNORE, result.focusedRole)
        assertTrue(result.hasCredentials)
        assertFalse(result.isEmpty)
    }

    @Test
    fun `仅 WebView htmlLabel 的用户名框判用户名且提示去重拼接`() {
        // 解析层把 attributes["label"] 并入 hint 后，只剩「邮箱」这一条线索。
        val usernameOnly = snapshot(
            index = 0,
            hint = "邮箱",
            htmlTag = "input",
            htmlInputType = "text",
            isEditable = false
        )

        assertEquals(FieldRole.USERNAME, AutofillFieldClassifier.classifyNode(usernameOnly))

        val result = AutofillFieldClassifier.parse(listOf(usernameOnly))
        assertIndex(0, result.usernameIndex)
        assertNull(result.passwordIndex)
        assertTrue(result.hasCredentials)

        // 同一文案只保留一份，空串忽略，保序。
        assertEquals(
            "请输入邮箱 邮箱",
            AssistStructureParser.mergeHtmlHint("请输入邮箱", "请输入邮箱", "邮箱")
        )
        assertEquals(
            "请输入邮箱 邮箱",
            AssistStructureParser.mergeHtmlHint("请输入邮箱", "", "  ", "邮箱")
        )
        assertNull(AssistStructureParser.mergeHtmlHint(null, "", "   "))
    }

    // ---------- helper ----------

    private fun assertIndex(expected: Int, actual: Int?) {
        assertEquals(expected, actual ?: -1)
    }

    @Suppress("LongParameterList")
    private fun snapshot(
        index: Int,
        autofillHints: List<String> = emptyList(),
        hint: String? = null,
        idEntry: String? = null,
        contentDescription: String? = null,
        htmlTag: String? = null,
        htmlInputType: String? = null,
        htmlName: String? = null,
        htmlAutocomplete: String? = null,
        inputType: Int = 0,
        isFocused: Boolean = false,
        isEditable: Boolean = true,
        isVisible: Boolean = true,
        webDomain: String? = null,
        webScheme: String? = null,
        textValue: String? = null
    ) = AutofillNodeSnapshot(
        index = index,
        autofillHints = autofillHints,
        hint = hint,
        idEntry = idEntry,
        contentDescription = contentDescription,
        htmlTag = htmlTag,
        htmlInputType = htmlInputType,
        htmlName = htmlName,
        htmlAutocomplete = htmlAutocomplete,
        inputType = inputType,
        isFocused = isFocused,
        isEditable = isEditable,
        isVisible = isVisible,
        webDomain = webDomain,
        webScheme = webScheme,
        textValue = textValue
    )
}
