package com.livehelper.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.time.LocalDate
import java.util.Base64

/** 授权密钥的验证：签名、过期、设备绑定。用临时钥匙对覆盖各种情况，另有真实签发的密钥对内置公钥做端到端校验。 */
class LicenseKeyTest {

    /** 测试里当作「本机设备号」用的任意值。 */
    private val someDevice = 0x11223344

    private fun keypair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun pub(pair: KeyPair): String = Base64.getEncoder().encodeToString(pair.public.encoded)

    /** 和 tools/license/License.java 的签发格式完全一致：12 字节明文 + ECDSA 签名，URL base64 无填充。 */
    private fun issue(priv: PrivateKey, id: Int, expiryDay: Int = 0, deviceTag: Int = 0): String {
        val payload = ByteBuffer.allocate(12).putInt(id).putInt(expiryDay).putInt(deviceTag).array()
        val sig = Signature.getInstance("SHA256withECDSA").run { initSign(priv); update(payload); sign() }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(payload + sig)
    }

    @Test
    fun `a universal key signed with the matching private key works on any device`() {
        val pair = keypair()
        val license = LicenseKey(pub(pair))
        val key = issue(pair.private, id = 42)
        assertEquals(LicenseResult.Valid(42, 0), license.check(key, deviceTag = someDevice))
        assertEquals(LicenseResult.Valid(42, 0), license.check(key, deviceTag = 0x55667788))
    }

    @Test
    fun `a device-bound key works only on the device it is bound to`() {
        val pair = keypair()
        val license = LicenseKey(pub(pair))
        val key = issue(pair.private, id = 5, deviceTag = someDevice)
        assertEquals(LicenseResult.Valid(5, 0), license.check(key, deviceTag = someDevice))

        val onAnother = license.check(key, deviceTag = 0x99887766.toInt())
        assertTrue("别的设备用不了", onAnother is LicenseResult.Invalid)
    }

    @Test
    fun `whitespace and newlines in the pasted key are ignored`() {
        val pair = keypair()
        val key = issue(pair.private, id = 7)
        val messy = "  ${key.substring(0, 20)}\n${key.substring(20)}  \t"
        assertEquals(LicenseResult.Valid(7, 0), LicenseKey(pub(pair)).check(messy, deviceTag = someDevice))
    }

    @Test
    fun `a tampered key is rejected`() {
        val pair = keypair()
        val key = issue(pair.private, id = 1)
        val flipped = key.dropLast(1) + if (key.last() == 'A') 'B' else 'A'
        assertTrue(LicenseKey(pub(pair)).check(flipped, deviceTag = someDevice) is LicenseResult.Invalid)
    }

    @Test
    fun `a key signed with a different private key is rejected`() {
        val signer = keypair()
        val other = keypair()
        val key = issue(signer.private, id = 1)
        assertTrue(LicenseKey(pub(other)).check(key, deviceTag = someDevice) is LicenseResult.Invalid)
    }

    @Test
    fun `an expired key is rejected while one that expires later still works`() {
        val pair = keypair()
        val license = LicenseKey(pub(pair))
        val day = LocalDate.of(2026, 12, 4).toEpochDay()
        val expires = LocalDate.of(2026, 12, 31).toEpochDay().toInt()

        val before = license.check(issue(pair.private, 3, expiryDay = expires), someDevice, todayEpochDay = day)
        assertEquals(LicenseResult.Valid(3, expires), before)

        val onExpiryDay = license.check(issue(pair.private, 3, expiryDay = expires), someDevice, todayEpochDay = expires.toLong())
        assertEquals("到期当天仍可用", LicenseResult.Valid(3, expires), onExpiryDay)

        val after = license.check(issue(pair.private, 3, expiryDay = expires), someDevice, todayEpochDay = expires + 1L)
        assertTrue(after is LicenseResult.Invalid)
    }

    @Test
    fun `blank or garbage input is rejected without crashing`() {
        val license = LicenseKey(pub(keypair()))
        assertTrue(license.check("", someDevice) is LicenseResult.Invalid)
        assertTrue(license.check("   ", someDevice) is LicenseResult.Invalid)
        assertTrue(license.check("not-a-real-key", someDevice) is LicenseResult.Invalid)
        assertTrue(license.check("AAAA", someDevice) is LicenseResult.Invalid)
    }

    @Test
    fun `the device code is stable and formatted for people to read`() {
        // 和 app 里 AppGraph 的算法一致：同样的硬件号总得到同样的设备号
        assertEquals("BC70-445E", LicenseKey.deviceCodeOf("testdevice"))
        assertEquals(LicenseKey.deviceCodeOf("testdevice"), LicenseKey.deviceCodeOf("testdevice"))
        val tag = LicenseKey.deviceTagOf("testdevice")
        assertEquals("BC70-445E", LicenseKey.deviceCode(tag))
    }

    @Test
    fun `a real universal key issued by the tool validates against the bundled public key`() {
        // tools/license/License.java issue 9999 any —— 测试用，写在仓库里等于公开，不要发给用户。
        val key = "AAAnDwAAAAAAAAAAMEYCIQCtRqJIEX-x0BZw_e9FGytP2wxYF0oBGrUtbAAL2S-zZwIhAIqlloPqhCyNO7BnbSRKJd2drrxfIkXJtpm-pHnYwnsK"
        assertEquals(LicenseResult.Valid(9999, 0), LicenseKey().check(key, deviceTag = 0x12345678))
    }

    @Test
    fun `a real device-bound key issued by the tool matches only that device code`() {
        // tools/license/License.java issue 9999 A1B2-C3D4
        val key = "AAAnDwAAAAChssPUMEYCIQDm1-_D3id6dHCHrYiDSgGPT953LeGYWleYJUibpNjoKAIhALLXegomW1vWVWZTkLTHGdK8zFiUbCOamFJ0NPQt6jRB"
        val boundTag = 0xA1B2C3D4.toInt()
        assertEquals(LicenseResult.Valid(9999, 0), LicenseKey().check(key, deviceTag = boundTag))
        assertTrue(LicenseKey().check(key, deviceTag = 0x00000001) is LicenseResult.Invalid)
    }

    @Test
    fun `expiry text reads naturally`() {
        assertEquals("永久有效", LicenseKey.expiryText(0))
        assertEquals("有效期至 2026-12-31", LicenseKey.expiryText(LocalDate.of(2026, 12, 31).toEpochDay().toInt()))
    }
}
