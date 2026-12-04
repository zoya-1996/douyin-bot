package com.livehelper.app.core

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Base64

/** 验证授权密钥的结果。 */
sealed interface LicenseResult {
    /** 密钥有效。[id] 是签发时的编号，[expiryEpochDay] 为 0 表示永久，否则是失效日期（纪元日）。 */
    data class Valid(val id: Int, val expiryEpochDay: Int) : LicenseResult

    /** 密钥不对（格式错、签名假、过期、或绑的是别的设备）。[reason] 用来显示给用户。 */
    data class Invalid(val reason: String) : LicenseResult
}

/**
 * 进入应用要输入的授权密钥，用「公钥签名」离线验证，并绑定到一台设备。
 *
 * 密钥由你在自己电脑上用私钥签发（见 tools/license/License.java），应用里只内置公钥（[PUBLIC_KEY]）。
 * 验证全程不联网。公钥伪造不出新密钥，所以反编译拿到这段代码也签不出有效密钥；要签新密钥只需私钥，
 * 不用重新打包。
 *
 * 签发密钥时带上这台设备的「设备号」（[deviceCode]，来自 [deviceTagOf]），密钥就只在这台设备上有效：
 * 别人拿到同一个密钥，在别的手机上设备号对不上，用不了。这样一个密钥只能一台机，防止被转发共用。
 * 设备号填 0 时不绑定，任意设备都能用（给自己或测试用）。
 *
 * 密钥内容 = 12 字节明文（4 字节编号 + 4 字节失效纪元日 + 4 字节设备号）+ ECDSA 签名，整体用 URL 安全 base64 表示。
 */
class LicenseKey(publicKeyBase64: String = PUBLIC_KEY) {

    private val publicKey = runCatching {
        val der = Base64.getDecoder().decode(publicKeyBase64.trim())
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))
    }.getOrNull()

    /**
     * 校验 [raw]（允许带空格、换行）。[deviceTag] 是本机设备号（见 [deviceTagOf]），用来判断绑定；
     * [todayEpochDay] 便于测试，默认取当天。
     */
    fun check(raw: String, deviceTag: Int, todayEpochDay: Long = LocalDate.now().toEpochDay()): LicenseResult {
        val key = publicKey ?: return LicenseResult.Invalid("应用内置公钥异常，请重新安装")
        val normalized = normalize(raw)
        if (normalized.isEmpty()) return LicenseResult.Invalid("请输入密钥")

        val bytes = runCatching { Base64.getUrlDecoder().decode(normalized) }.getOrNull()
        if (bytes == null || bytes.size <= PAYLOAD_SIZE) return LicenseResult.Invalid("密钥格式不对，请检查有没有漏字或多字")

        val payload = bytes.copyOfRange(0, PAYLOAD_SIZE)
        val signature = bytes.copyOfRange(PAYLOAD_SIZE, bytes.size)
        val ok = runCatching {
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(key)
                update(payload)
                verify(signature)
            }
        }.getOrDefault(false)
        if (!ok) return LicenseResult.Invalid("密钥无效")

        val buffer = ByteBuffer.wrap(payload)
        val id = buffer.int
        val expiry = buffer.int
        val boundTag = buffer.int
        if (boundTag != 0 && boundTag != deviceTag) {
            return LicenseResult.Invalid("这个密钥绑定的是另一台手机，请用本机的设备号重新获取密钥")
        }
        if (expiry != 0 && todayEpochDay > expiry) {
            return LicenseResult.Invalid("密钥已过期（${dateText(expiry)}）")
        }
        return LicenseResult.Valid(id, expiry)
    }

    companion object {
        private const val PAYLOAD_SIZE = 12

        /**
         * 内置公钥（X.509 base64），由 tools/license/License.java genkeys 生成。
         * 换公钥要同时换掉这里，并重新打包；日常签发新密钥不用动它。
         */
        const val PUBLIC_KEY =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEWM6xT7D+Z1Qtjp0DUUw/CCMY6BBS0Fkrm8SshQj0bFaD5rWfi2zobcY//ODiHScOoRY6KLa1zdTdJKsQ3RUFuw=="

        /**
         * 只去掉空格和换行（粘贴时可能带进来）。URL 安全 base64 里 `-`、`_` 是有效字符，不能删；
         * base64 大小写敏感，也不改大小写。
         */
        fun normalize(raw: String): String = raw.filterNot { it.isWhitespace() }

        /** 把设备的硬件标识（一般是 ANDROID_ID）算成 4 字节设备号。同一台设备结果固定。 */
        fun deviceTagOf(hardwareId: String): Int {
            val digest = MessageDigest.getInstance("SHA-256").digest(hardwareId.toByteArray(Charsets.UTF_8))
            return ByteBuffer.wrap(digest).int
        }

        /** 设备号给用户看的样子：8 位十六进制，中间加个横线，如 A1B2-C3D4。 */
        fun deviceCode(tag: Int): String {
            val hex = "%08X".format(tag)
            return "${hex.substring(0, 4)}-${hex.substring(4)}"
        }

        fun deviceCodeOf(hardwareId: String): String = deviceCode(deviceTagOf(hardwareId))

        fun dateText(epochDay: Int): String =
            LocalDate.ofEpochDay(epochDay.toLong()).format(DateTimeFormatter.ISO_LOCAL_DATE)

        /** 给界面显示有效期：永久，或「有效期至 YYYY-MM-DD」。 */
        fun expiryText(expiryEpochDay: Int): String =
            if (expiryEpochDay == 0) "永久有效" else "有效期至 ${dateText(expiryEpochDay)}"
    }
}
