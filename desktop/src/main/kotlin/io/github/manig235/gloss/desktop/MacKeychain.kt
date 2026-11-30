package io.github.manig235.gloss.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.io.IOException

/**
 * Security.framework의 일반 암호(generic password) 함수(JNA). 이름·형식은 Apple 헤더(SecKeychain.h) 그대로.
 * UInt32 길이는 Int로, OSStatus는 Int로 받는다. 키체인 인자(keychainOrArray)는 null = 기본(로그인) 키체인.
 * 이 API는 macOS 10.10부터 "deprecated" 표시지만 계속 동작하고, SecItem(CFDictionary)보다 JNA로 다루기 단순하다.
 */
@Suppress("FunctionName")
internal interface SecurityApi : Library {
    fun SecKeychainFindGenericPassword(
        keychainOrArray: Pointer?, serviceNameLength: Int, serviceName: ByteArray, accountNameLength: Int, accountName: ByteArray,
        passwordLength: IntByReference?, passwordData: PointerByReference?, itemRef: PointerByReference?,
    ): Int

    fun SecKeychainAddGenericPassword(
        keychain: Pointer?, serviceNameLength: Int, serviceName: ByteArray, accountNameLength: Int, accountName: ByteArray,
        passwordLength: Int, passwordData: ByteArray, itemRef: PointerByReference?,
    ): Int

    fun SecKeychainItemModifyAttributesAndData(itemRef: Pointer, attrList: Pointer?, length: Int, data: ByteArray): Int
    fun SecKeychainItemFreeContent(attrList: Pointer?, data: Pointer?): Int
    fun SecKeychainItemDelete(itemRef: Pointer): Int
}

@Suppress("FunctionName")
internal interface CoreFoundationApi : Library {
    fun CFRelease(ref: Pointer)
}

/**
 * macOS 로그인 키체인(서비스 "Gloss", 계정 = 비밀 이름). Security.framework를 프로세스 안에서 직접 불러
 * 값이 `security` 명령의 인자처럼 프로세스 목록(ps)에 보이지 않는다. 키체인 접근 목록(ACL)에는 저장한 실행 파일
 * (동봉 JRE의 java, 앱과 같은 Developer ID로 서명)이 들어가므로 같은 서명으로 업데이트하면 다시 묻지 않는다.
 * ※ Linux 개발 환경에서는 가짜 [SecurityApi]로만 시험했다(MacKeychainTest). 실제 Mac 동작은 미확인.
 */
internal class MacKeychain(private val sec: SecurityApi, private val release: (Pointer) -> Unit) {
    private val service = SERVICE.toByteArray(Charsets.UTF_8)

    fun read(account: String): String? {
        val name = account.toByteArray(Charsets.UTF_8)
        val length = IntByReference()
        val data = PointerByReference()
        val status = sec.SecKeychainFindGenericPassword(null, service.size, service, name.size, name, length, data, null)
        if (status == ERR_ITEM_NOT_FOUND) return null
        ensure(status, "키체인에서 로그인 정보를 읽지 못했어요")
        val pointer = data.value ?: return null
        try {
            val bytes = pointer.getByteArray(0, length.value)
            try { return String(bytes, Charsets.UTF_8) } finally { bytes.fill(0) }
        } finally {
            sec.SecKeychainItemFreeContent(null, pointer)
        }
    }

    fun write(account: String, value: String) {
        val name = account.toByteArray(Charsets.UTF_8)
        val bytes = value.toByteArray(Charsets.UTF_8)
        try {
            val item = PointerByReference()
            when (val found = sec.SecKeychainFindGenericPassword(null, service.size, service, name.size, name, null, null, item)) {
                0 -> {
                    val ref = item.value ?: throw IOException("키체인 항목을 열지 못했어요")
                    try { ensure(sec.SecKeychainItemModifyAttributesAndData(ref, null, bytes.size, bytes), "로그인 정보를 키체인에 저장하지 못했어요") }
                    finally { release(ref) }
                }
                ERR_ITEM_NOT_FOUND -> ensure(
                    sec.SecKeychainAddGenericPassword(null, service.size, service, name.size, name, bytes.size, bytes, null),
                    "로그인 정보를 키체인에 저장하지 못했어요",
                )
                else -> ensure(found, "로그인 정보를 키체인에 저장하지 못했어요")
            }
        } finally {
            bytes.fill(0)
        }
    }

    fun delete(account: String) {
        val name = account.toByteArray(Charsets.UTF_8)
        val item = PointerByReference()
        val status = sec.SecKeychainFindGenericPassword(null, service.size, service, name.size, name, null, null, item)
        if (status == ERR_ITEM_NOT_FOUND) return
        ensure(status, "키체인의 로그인 정보를 지우지 못했어요")
        val ref = item.value ?: return
        try { ensure(sec.SecKeychainItemDelete(ref), "키체인의 로그인 정보를 지우지 못했어요") } finally { release(ref) }
    }

    private fun ensure(status: Int, message: String) {
        if (status == 0) return
        val reason = when (status) {
            ERR_USER_CANCELED, ERR_AUTH_FAILED -> " (키체인 접근을 허용하지 않았어요)"
            ERR_INTERACTION_NOT_ALLOWED -> " (키체인이 잠겨 있어요)"
            else -> " (OSStatus $status)"
        }
        throw IOException(message + reason)
    }

    companion object {
        const val SERVICE = "Gloss"
        const val ERR_ITEM_NOT_FOUND = -25300
        const val ERR_AUTH_FAILED = -25293
        const val ERR_INTERACTION_NOT_ALLOWED = -25308
        const val ERR_USER_CANCELED = -128

        /** 실제 Security.framework. Big Sur 이후 시스템 프레임워크는 디스크에 파일이 없고 dyld 공유 캐시에만 있지만 dlopen(전체 경로)은 된다. */
        fun system(): MacKeychain {
            val sec = Native.load("/System/Library/Frameworks/Security.framework/Security", SecurityApi::class.java)
            val cf = Native.load("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", CoreFoundationApi::class.java)
            return MacKeychain(sec) { cf.CFRelease(it) }
        }
    }
}
