package ru.spliterash.core.util

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Base64

class HmacTest {
    // RFC 4231, test cases 1 and 2.
    private val case1Key = ByteArray(20) { 0x0b }
    private val case1Data = "Hi There".toByteArray()
    private val case1Mac = "b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7"
    private val case2Key = "Jefe".toByteArray()
    private val case2Data = "what do ya want for nothing?".toByteArray()
    private val case2Mac = "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843"

    @Test
    fun `the vectors of RFC 4231 give the reference signatures in hex and in base64`() {
        assertThat(Hmac.signHex(case1Key, case1Data)).isEqualTo(case1Mac)
        assertThat(Hmac.signHex(case2Key, case2Data)).isEqualTo(case2Mac)
        assertThat(Hmac.signBase64(case2Key, case2Data)).isEqualTo(Base64.getEncoder().encodeToString(Hmac.sign(case2Key, case2Data)))
    }

    @Test
    fun `a correct signature verifies, in either letter case of hex`() {
        assertThat(Hmac.verifyHex(case2Key, case2Data, case2Mac)).isTrue()
        assertThat(Hmac.verifyHex(case2Key, case2Data, case2Mac.uppercase())).isTrue()
        assertThat(Hmac.verifyBase64(case2Key, case2Data, Hmac.signBase64(case2Key, case2Data))).isTrue()
    }

    @Test
    fun `a changed character, other data and a malformed signature do not match and do not throw`() {
        val changed = case2Mac.replaceRange(0, 1, if (case2Mac[0] == '5') "6" else "5")

        assertThat(Hmac.verifyHex(case2Key, case2Data, changed)).isFalse()
        assertThat(Hmac.verifyHex(case2Key, "other".toByteArray(), case2Mac)).isFalse()
        assertThat(Hmac.verifyHex(case2Key, case2Data, "not hex at all")).isFalse()
        assertThat(Hmac.verifyHex(case2Key, case2Data, case2Mac.dropLast(1))).isFalse()
        assertThat(Hmac.verifyBase64(case2Key, case2Data, "not base64 !!!")).isFalse()
        assertThat(Hmac.verifyBase64(case2Key, case2Data, "")).isFalse()
    }
}
