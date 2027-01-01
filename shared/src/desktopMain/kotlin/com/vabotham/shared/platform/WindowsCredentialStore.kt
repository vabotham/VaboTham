package com.vabotham.shared.platform

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions

/**
 * Windows Credential Manager implementation backed by a custom JNA advapi32 binding.
 * `jna-platform` does not expose CredWriteW/CredReadW/CredDeleteW/CredFree.
 */
object WindowsCredentialStore : SecretStore {
    private const val TARGET_PREFIX = "vabotham:"
    private const val PROBE_TARGET = "vabotham:__availability_probe__"
    private const val CRED_TYPE_GENERIC = 1
    private const val CRED_PERSIST_LOCAL_MACHINE = 2
    private const val ERROR_NOT_FOUND = 1168
    internal const val MAX_CREDENTIAL_BLOB_BYTES = 512 * 5 // CRED_MAX_CREDENTIAL_BLOB_SIZE
    private const val MAX_CREDENTIAL_LENGTH = 512 * 5 // CRED_MAX_CREDENTIAL_BLOB_SIZE in UTF-16 code units is larger; keep safe bound

    @Structure.FieldOrder(
        "Flags",
        "Type",
        "TargetName",
        "Comment",
        "LastWritten",
        "CredentialBlobSize",
        "CredentialBlob",
        "Persist",
        "AttributeCount",
        "Attributes",
        "TargetAlias",
        "UserName",
    )
    open class CredentialW() : Structure() {
        @JvmField var Flags: Int = 0
        @JvmField var Type: Int = CRED_TYPE_GENERIC
        @JvmField var TargetName: Pointer? = null
        @JvmField var Comment: Pointer? = null
        @JvmField var LastWritten: Long = 0
        @JvmField var CredentialBlobSize: Int = 0
        @JvmField var CredentialBlob: Pointer? = null
        @JvmField var Persist: Int = CRED_PERSIST_LOCAL_MACHINE
        @JvmField var AttributeCount: Int = 0
        @JvmField var Attributes: Pointer? = null
        @JvmField var TargetAlias: Pointer? = null
        @JvmField var UserName: Pointer? = null

        constructor(pointer: Pointer) : this() {
            useMemory(pointer)
            read()
        }
    }

    private interface Advapi32 : StdCallLibrary {
        fun CredWriteW(credential: CredentialW, flags: Int): Boolean
        fun CredReadW(targetName: Pointer, type: Int, flags: Int, credential: PointerByReference): Boolean
        fun CredDeleteW(targetName: Pointer, type: Int, flags: Int): Boolean
        fun CredFree(buffer: Pointer)
    }

    private object NativeHolder {
        val api: Advapi32 = Native.load("advapi32", Advapi32::class.java, W32APIOptions.DEFAULT_OPTIONS)
    }

    private fun apiOrNull(): Advapi32? = try {
        NativeHolder.api
    } catch (_: Throwable) {
        null
    }

    internal fun targetName(key: String): String = "$TARGET_PREFIX$key"

    internal fun encodeValue(value: String): ByteArray? {
        val bytes = value.toByteArray(Charsets.UTF_8)
        return if (bytes.size > MAX_CREDENTIAL_BLOB_BYTES) null else bytes
    }

    private fun allocWideString(value: String): Memory {
        val memory = Memory((value.length + 1L) * Native.WCHAR_SIZE)
        memory.setWideString(0, value)
        return memory
    }

    private fun allocateBlob(bytes: ByteArray): Memory? {
        if (bytes.isEmpty()) return null
        val memory = Memory(bytes.size.toLong())
        memory.write(0, bytes, 0, bytes.size)
        return memory
    }

    private fun probe(): Boolean {
        val api = apiOrNull() ?: return false
        val target = allocWideString(PROBE_TARGET)
        val ref = PointerByReference()
        return try {
            if (api.CredReadW(target, CRED_TYPE_GENERIC, 0, ref)) {
                ref.value?.let { ptr -> try { api.CredFree(ptr) } catch (_: Throwable) {} }
                true
            } else {
                Native.getLastError() == ERROR_NOT_FOUND
            }
        } catch (_: Throwable) {
            false
        }
    }

    override fun isAvailable(): Boolean = probe()

    override fun store(key: String, value: String): Boolean {
        if (key.isBlank() || key.any { it.code < 0x20 } || key.length > MAX_CREDENTIAL_LENGTH) return false
        val bytes = encodeValue(value) ?: return false
        val api = apiOrNull() ?: return false
        val target = allocWideString(targetName(key))
        val blob = allocateBlob(bytes)
        return try {
            val credential = CredentialW().apply {
                Flags = 0
                Type = CRED_TYPE_GENERIC
                TargetName = target
                Comment = null
                CredentialBlobSize = bytes.size
                CredentialBlob = blob
                Persist = CRED_PERSIST_LOCAL_MACHINE
                AttributeCount = 0
                Attributes = null
                TargetAlias = null
                UserName = null
            }
            api.CredWriteW(credential, 0)
        } catch (_: Throwable) {
            false
        }
    }

    override fun read(key: String): SecretReadResult {
        val api = apiOrNull() ?: return SecretReadResult.Unavailable
        val target = allocWideString(targetName(key))
        val ref = PointerByReference()
        val success = try {
            api.CredReadW(target, CRED_TYPE_GENERIC, 0, ref)
        } catch (_: Throwable) {
            return SecretReadResult.Unavailable
        }
        if (!success) {
            val error = try { Native.getLastError() } catch (_: Throwable) { -1 }
            return if (error == ERROR_NOT_FOUND) SecretReadResult.Missing else SecretReadResult.Unavailable
        }
        val ptr = ref.value ?: return SecretReadResult.Unavailable
        return try {
            val credential = CredentialW(ptr)
            val size = credential.CredentialBlobSize
            if (size < 0 || size > MAX_CREDENTIAL_BLOB_BYTES) return SecretReadResult.Unavailable
            if (size == 0) return SecretReadResult.Found("")
            val blob = credential.CredentialBlob ?: return SecretReadResult.Unavailable
            val bytes = blob.getByteArray(0, size)
            SecretReadResult.Found(bytes.decodeToString())
        } catch (_: Throwable) {
            SecretReadResult.Unavailable
        } finally {
            try { api.CredFree(ptr) } catch (_: Throwable) {}
        }
    }

    override fun clear(key: String): Boolean {
        val api = apiOrNull() ?: return false
        val target = allocWideString(targetName(key))
        return try {
            if (api.CredDeleteW(target, CRED_TYPE_GENERIC, 0)) {
                true
            } else {
                Native.getLastError() == ERROR_NOT_FOUND
            }
        } catch (_: Throwable) {
            false
        }
    }
}
