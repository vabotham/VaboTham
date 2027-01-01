package com.vabotham.shared.platform

import com.sun.jna.Native
import com.sun.jna.WString
import com.sun.jna.win32.W32APIOptions
import com.sun.jna.platform.win32.WinReg
import com.sun.jna.win32.StdCallLibrary

/** Minimal deterministic HKCU registry cleanup using Win32 RegDeleteTreeW (locale-independent). */
object WindowsRegistry {
    private interface Advapi32Registry : StdCallLibrary {
        fun RegDeleteTreeW(hKey: WinReg.HKEY, lpSubKey: WString): Int
    }

    private val api: Advapi32Registry by lazy {
        Native.load("advapi32", Advapi32Registry::class.java, W32APIOptions.DEFAULT_OPTIONS)
    }

    fun deleteCurrentUserKeyTree(subKey: String): Boolean = try {
        val code = api.RegDeleteTreeW(WinReg.HKEY_CURRENT_USER, WString(subKey))
        code == 0 || code == 2 || code == 3
    } catch (_: Throwable) {
        false
    }
}
