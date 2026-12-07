package com.boxkey.vault.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AutofillSaveResolver] 与 [AutofillFillPolicy] 的纯 JVM 单测（JUnit 4，无需设备）。
 *
 * 这组用例是 Via 浏览器两个线上 Bug 的复现护栏：
 * - **Bug 1**：提交后密码框被站点清空 / 兼容桥返回掩码 / 包装节点重复，
 *   导致「邮箱被当成密码」保存进金库；
 * - **Bug 2**：逐字触发 `onFillRequest` 时重复重建下拉，吞首字、打断输入法。
 */
class AutofillSaveResolverTest {

    // ============================== Bug 1 ==============================

    @Test
    fun `Bug1 复现一 clientState 锁定密码框被清空时拒绝保存`() {
        // 提交后站点清空密码框；启发式又把邮箱框重新判成了密码候选。
        val contexts = listOf(
            snapshot(
                usernameId = "email_id",
                passwordId = "email_id",
                usernameText = "123456@qq.com",
                passwordText = "123456@qq.com",
                passwordFromStrongSignal = false,
                fieldTextsById = mapOf("email_id" to "123456@qq.com", "pwd_id" to "")
            )
        )
        val clientState = ClientStateIds(
            usernameId = "email_id",
            passwordId = "pwd_id"
        )

        assertNull(AutofillSaveResolver.resolve(contexts, clientState))
    }

    @Test
    fun `Bug1 复现二 多 FillContext 跨快照还原真实密码`() {
        // Context 0：提交前，邮箱 + 真密码都在。
        val beforeSubmit = snapshot(
            appPackage = "mark.via",
            webDomain = "login.example.com",
            webScheme = "https",
            usernameId = "email_id",
            passwordId = "pwd_id",
            usernameText = "123456@qq.com",
            passwordText = "RealPassword!99",
            passwordFromStrongSignal = true,
            fieldTextsById = mapOf(
                "email_id" to "123456@qq.com",
                "pwd_id" to "RealPassword!99"
            )
        )
        // Context 1：提交跳转后，密码框已被站点清空。
        val afterSubmit = snapshot(
            appPackage = "mark.via",
            webDomain = "login.example.com",
            webScheme = "https",
            usernameId = "email_id",
            passwordId = "email_id",
            usernameText = "123456@qq.com",
            passwordText = null,
            passwordFromStrongSignal = false,
            fieldTextsById = mapOf("email_id" to "123456@qq.com", "pwd_id" to "")
        )
        val clientState = ClientStateIds(
            usernameId = "email_id",
            passwordId = "pwd_id"
        )

        val resolved = AutofillSaveResolver.resolve(
            listOf(beforeSubmit, afterSubmit),
            clientState
        )
        assertEquals("123456@qq.com", resolved?.username)
        assertEquals("RealPassword!99", resolved?.password)
        assertTrue(resolved?.crossOriginDetected == false)
        assertEquals("mark.via", resolved?.appPackage)
        assertEquals("login.example.com", resolved?.webDomain)
        assertEquals("https", resolved?.webScheme)
    }

    @Test
    fun `Bug1 复现三 兼容桥返回掩码点串时拒绝保存`() {
        listOf("••••••••", "******", "●●●●", "▪▪▪▪").forEach { masked ->
            val contexts = listOf(
                snapshot(
                    usernameId = "email_id",
                    passwordId = "pwd_id",
                    usernameText = "123456@qq.com",
                    passwordText = masked,
                    passwordFromStrongSignal = true,
                    fieldTextsById = mapOf("email_id" to "123456@qq.com", "pwd_id" to masked)
                )
            )
            assertNull("掩码 $masked 不应被保存", AutofillSaveResolver.resolve(contexts))

            val pinned = ClientStateIds(usernameId = "email_id", passwordId = "pwd_id")
            assertNull(AutofillSaveResolver.resolve(contexts, pinned))
        }
    }

    @Test
    fun `Bug1 复现四 无用户名且弱信号密码像邮箱时拒绝保存`() {
        // 邮箱框被误吸成弱密码、没有独立用户名：必须拒绝。
        val bogus = listOf(
            snapshot(
                usernameId = null,
                passwordId = "email_id",
                usernameText = null,
                passwordText = "123@qq.com",
                passwordFromStrongSignal = false,
                fieldTextsById = mapOf("email_id" to "123@qq.com")
            )
        )
        assertNull(AutofillSaveResolver.resolve(bogus))

        // 真实强密码框里用户确实输入了带 @ 的密码，且有独立用户名：允许保存。
        val real = listOf(
            snapshot(
                usernameId = "user_id",
                passwordId = "pwd_id",
                usernameText = "alice",
                passwordText = "a@b.com",
                passwordFromStrongSignal = true,
                fieldTextsById = mapOf("user_id" to "alice", "pwd_id" to "a@b.com")
            )
        )
        val resolved = AutofillSaveResolver.resolve(real)
        assertEquals("alice", resolved?.username)
        assertEquals("a@b.com", resolved?.password)
    }

    @Test
    fun `Bug1 复现五 包装节点重复导致用户名等于密码时拒绝保存`() {
        val contexts = listOf(
            snapshot(
                usernameId = "pack_id",
                passwordId = "pack_id",
                usernameText = "123@qq.com",
                passwordText = "123@qq.com",
                passwordFromStrongSignal = false,
                fieldTextsById = mapOf("pack_id" to "123@qq.com")
            )
        )
        assertNull(AutofillSaveResolver.resolve(contexts))

        // 即便有 clientState 绑定，也不能把同一个节点的值同时当用户名与密码。
        val pinned = ClientStateIds(usernameId = "pack_id", passwordId = "pack_id")
        assertNull(AutofillSaveResolver.resolve(contexts, pinned))
    }

    @Test
    fun `Bug1 安全 任一 Context 跨域检测结果向上传递`() {
        val contexts = listOf(
            snapshot(
                usernameId = "user_id",
                passwordId = "pwd_id",
                usernameText = "alice",
                passwordText = "secret",
                passwordFromStrongSignal = true,
                crossOriginDetected = true,
                fieldTextsById = mapOf("user_id" to "alice", "pwd_id" to "secret")
            ),
            snapshot(
                usernameId = "user_id",
                passwordId = "pwd_id",
                usernameText = "alice",
                passwordText = "secret",
                passwordFromStrongSignal = true,
                fieldTextsById = mapOf("user_id" to "alice", "pwd_id" to "secret")
            )
        )
        val resolved = AutofillSaveResolver.resolve(contexts)
        assertTrue(resolved?.crossOriginDetected == true)
    }

    @Test
    fun `空上下文列表直接返回 null`() {
        assertNull(AutofillSaveResolver.resolve(emptyList<SaveContextSnapshot<String>>()))
    }

    @Test
    fun `密码首尾空格原样保留而用户名正常 trim`() {
        val contexts = listOf(
            snapshot(
                usernameId = "user_id",
                passwordId = "pwd_id",
                usernameText = " 123@qq.com ",
                passwordText = " pass 123 ",
                passwordFromStrongSignal = true,
                fieldTextsById = mapOf(
                    "user_id" to " 123@qq.com ",
                    "pwd_id" to " pass 123 "
                )
            )
        )
        val clientState = ClientStateIds(
            usernameId = "user_id",
            passwordId = "pwd_id",
            passwordFromStrongSignal = true
        )

        val resolved = AutofillSaveResolver.resolve(contexts, clientState)
        // 用户名：首尾空格无语义，正常 trim。
        assertEquals("123@qq.com", resolved?.username)
        // 密码：首尾空格是密码的一部分，绝不能 trim。
        assertEquals(" pass 123 ", resolved?.password)
    }

    @Test
    fun `clientState 强信号标记在快照降级时仍保留`() {
        // 提交快照里密码框已被站点换成普通文本（passwordFromStrongSignal = false），
        // 但填充时 clientState 记录的强密码信号必须继续生效。
        val snapshotDowngraded = snapshot(
            usernameId = null,
            passwordId = "pwd_id",
            usernameText = null,
            passwordText = "a@b.com",
            passwordFromStrongSignal = false,
            fieldTextsById = mapOf("pwd_id" to "a@b.com")
        )

        // 降级快照 + 无强信号 clientState：无用户名且密码像邮箱 → 拒绝保存。
        assertNull(
            AutofillSaveResolver.resolve(
                listOf(snapshotDowngraded),
                ClientStateIds(passwordId = "pwd_id")
            )
        )

        // 同样的降级快照 + 强信号 clientState：保留强信号，允许保存。
        val resolved = AutofillSaveResolver.resolve(
            listOf(snapshotDowngraded),
            ClientStateIds(passwordId = "pwd_id", passwordFromStrongSignal = true)
        )
        assertEquals("a@b.com", resolved?.password)
    }

    @Test
    fun `掩码与邮箱判定纯函数`() {
        assertTrue(AutofillSaveResolver.isMaskedPlaceholder("••••••"))
        assertTrue(AutofillSaveResolver.isMaskedPlaceholder("  ****** "))
        assertFalse(AutofillSaveResolver.isMaskedPlaceholder("pass*word"))
        assertFalse(AutofillSaveResolver.isMaskedPlaceholder(""))
        assertFalse(AutofillSaveResolver.isMaskedPlaceholder(null))

        assertTrue(AutofillSaveResolver.looksLikeEmail("a@b.co"))
        assertTrue(AutofillSaveResolver.looksLikeEmail("123456@qq.com"))
        assertFalse(AutofillSaveResolver.looksLikeEmail("a@b"))
        assertFalse(AutofillSaveResolver.looksLikeEmail("RealPassword!99"))
    }

    // ============================== Bug 2 ==============================

    @Test
    fun `Bug2 首次聚焦空邮箱框不抑制`() {
        assertFalse(
            AutofillFillPolicy.shouldSuppressInteractiveSuggestions(
                isManualRequest = false,
                isCompatModeRequest = false,
                fillContextCount = 1,
                focusedRole = FieldRole.USERNAME,
                focusedText = ""
            )
        )
    }

    @Test
    fun `Bug2 首次聚焦网站预填邮箱框不抑制`() {
        assertFalse(
            AutofillFillPolicy.shouldSuppressInteractiveSuggestions(
                isManualRequest = false,
                isCompatModeRequest = false,
                fillContextCount = 1,
                focusedRole = FieldRole.USERNAME,
                focusedText = "a@b.com"
            )
        )
    }

    @Test
    fun `Bug2 输入 1 到 3 个数字触发同会话重请求时抑制`() {
        listOf("1", "12", "123").forEach { text ->
            assertTrue(
                "输入 $text 时应抑制",
                AutofillFillPolicy.shouldSuppressInteractiveSuggestions(
                    isManualRequest = false,
                    isCompatModeRequest = false,
                    fillContextCount = 2,
                    focusedRole = FieldRole.USERNAME,
                    focusedText = text
                )
            )
        }
    }

    @Test
    fun `Bug2 兼容模式打字重请求时抑制`() {
        assertTrue(
            AutofillFillPolicy.shouldSuppressInteractiveSuggestions(
                isManualRequest = false,
                isCompatModeRequest = true,
                fillContextCount = 1,
                focusedRole = FieldRole.USERNAME,
                focusedText = "1"
            )
        )
    }

    @Test
    fun `Bug2 手动长按触发自动填充不抑制`() {
        assertFalse(
            AutofillFillPolicy.shouldSuppressInteractiveSuggestions(
                isManualRequest = true,
                isCompatModeRequest = false,
                fillContextCount = 2,
                focusedRole = FieldRole.USERNAME,
                focusedText = "123"
            )
        )
    }

    @Test
    fun `Bug2 两步登录切到空密码框不抑制`() {
        assertFalse(
            AutofillFillPolicy.shouldSuppressInteractiveSuggestions(
                isManualRequest = false,
                isCompatModeRequest = false,
                fillContextCount = 2,
                focusedRole = FieldRole.PASSWORD,
                focusedText = ""
            )
        )
    }

    // ---------- helper ----------

    private fun snapshot(
        appPackage: String? = null,
        webDomain: String? = null,
        webScheme: String? = null,
        usernameId: String? = null,
        passwordId: String? = null,
        usernameText: String? = null,
        passwordText: String? = null,
        passwordFromStrongSignal: Boolean = false,
        crossOriginDetected: Boolean = false,
        fieldTextsById: Map<String, String> = emptyMap()
    ): SaveContextSnapshot<String> = SaveContextSnapshot<String>(
        appPackage = appPackage,
        webDomain = webDomain,
        webScheme = webScheme,
        usernameId = usernameId,
        passwordId = passwordId,
        usernameText = usernameText,
        passwordText = passwordText,
        passwordFromStrongSignal = passwordFromStrongSignal,
        crossOriginDetected = crossOriginDetected,
        fieldTextsById = fieldTextsById
    )
}
