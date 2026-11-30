package io.github.manig235.gloss.desktop

import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 키체인 저장 흐름(찾기 → 있으면 고치기, 없으면 더하기, 지우기, 메모리 해제)을 가짜 Security.framework로 확인한다.
 * 실제 Mac 키체인은 이 Linux에서 못 부른다(미확인).
 */
class MacKeychainTest {
    /** 키체인 흉내: (서비스, 계정) → 값. 항목 참조·돌려준 버퍼를 세어 해제 누락을 잡는다. */
    private class FakeSecurity : SecurityApi {
        val items = mutableMapOf<Pair<String, String>, ByteArray>()
        val refs = mutableMapOf<Pointer, Pair<String, String>>()
        val buffers = mutableSetOf<Pointer>()
        var calls = mutableListOf<String>()
        var failWith: Int? = null

        private fun key(s: ByteArray, sl: Int, a: ByteArray, al: Int) =
            String(s, 0, sl, Charsets.UTF_8) to String(a, 0, al, Charsets.UTF_8)

        override fun SecKeychainFindGenericPassword(
            keychainOrArray: Pointer?, serviceNameLength: Int, serviceName: ByteArray, accountNameLength: Int, accountName: ByteArray,
            passwordLength: IntByReference?, passwordData: PointerByReference?, itemRef: PointerByReference?,
        ): Int {
            calls += "find"
            failWith?.let { return it }
            val k = key(serviceName, serviceNameLength, accountName, accountNameLength)
            val value = items[k] ?: return MacKeychain.ERR_ITEM_NOT_FOUND
            if (passwordData != null) {
                val buffer = Memory(value.size.coerceAtLeast(1).toLong()).also { it.write(0, value, 0, value.size) }
                buffers += buffer
                passwordData.value = buffer
                passwordLength?.value = value.size
            }
            if (itemRef != null) { val ref = Memory(8); refs[ref] = k; itemRef.value = ref }
            return 0
        }

        override fun SecKeychainAddGenericPassword(
            keychain: Pointer?, serviceNameLength: Int, serviceName: ByteArray, accountNameLength: Int, accountName: ByteArray,
            passwordLength: Int, passwordData: ByteArray, itemRef: PointerByReference?,
        ): Int {
            calls += "add"
            items[key(serviceName, serviceNameLength, accountName, accountNameLength)] = passwordData.copyOf(passwordLength)
            return 0
        }

        override fun SecKeychainItemModifyAttributesAndData(itemRef: Pointer, attrList: Pointer?, length: Int, data: ByteArray): Int {
            calls += "modify"
            items[refs.getValue(itemRef)] = data.copyOf(length)
            return 0
        }

        override fun SecKeychainItemFreeContent(attrList: Pointer?, data: Pointer?): Int {
            assertTrue(buffers.remove(data), "돌려준 버퍼만 해제")
            return 0
        }

        override fun SecKeychainItemDelete(itemRef: Pointer): Int {
            calls += "delete"
            items.remove(refs.getValue(itemRef))
            return 0
        }

        fun release(ref: Pointer) { assertTrue(refs.remove(ref) != null, "받은 항목 참조만 해제") }
    }

    @Test fun upsertReadDelete() {
        val fake = FakeSecurity()
        val keychain = MacKeychain(fake, fake::release)
        assertNull(keychain.read("chatgpt"))
        keychain.write("chatgpt", "토큰-1")
        assertEquals(listOf("find", "find", "add"), fake.calls)
        assertEquals("토큰-1", keychain.read("chatgpt"))
        keychain.write("chatgpt", "token-2")
        assertEquals("modify", fake.calls.last())
        assertEquals(1, fake.items.size, "같은 항목을 고친다(중복 항목 없음)")
        assertEquals("token-2", keychain.read("chatgpt"))
        assertEquals(MacKeychain.SERVICE to "chatgpt", fake.items.keys.single())
        keychain.delete("chatgpt")
        assertNull(keychain.read("chatgpt"))
        keychain.delete("chatgpt") // 없어도 조용히
        assertTrue(fake.refs.isEmpty() && fake.buffers.isEmpty(), "항목 참조·버퍼를 모두 해제")
    }

    @Test fun errorsBecomeIOException() {
        val fake = FakeSecurity().apply { failWith = MacKeychain.ERR_USER_CANCELED }
        val keychain = MacKeychain(fake, fake::release)
        assertFailsWith<IOException> { keychain.read("chatgpt") }
        assertFailsWith<IOException> { keychain.write("chatgpt", "x") }
    }

    @Test fun vaultUsesKeychainWhenGiven() {
        val fake = FakeSecurity()
        val dir: File = Files.createTempDirectory("gloss-vault").toFile()
        try {
            val vault = SecretVault(dir) { MacKeychain(fake, fake::release) }
            vault.write(SecretVault.CHATGPT, "{\"t\":1}")
            assertEquals("{\"t\":1}", vault.read(SecretVault.CHATGPT))
            assertTrue(dir.listFiles().isNullOrEmpty(), "키체인을 쓰면 파일을 남기지 않는다")
            vault.clear(SecretVault.CHATGPT)
            assertNull(vault.read(SecretVault.CHATGPT))
            val broken = SecretVault(dir) { throw UnsatisfiedLinkError("no Security") }
            assertFailsWith<IOException> { broken.read(SecretVault.CHATGPT) }
        } finally { dir.deleteRecursively() }
    }
}
