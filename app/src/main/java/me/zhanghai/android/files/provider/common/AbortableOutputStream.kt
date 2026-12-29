/*
 * Copyright (c) 2026 nyorbee
 *
 * Part of Podjebfiles, a fork of Material Files. Licensed under GPL-3.0, see LICENSE.
 */

package me.zhanghai.android.files.provider.common

import java.io.OutputStream

/** For streams that otherwise finish writing the file when they are closed. */
abstract class AbortableOutputStream : OutputStream() {
    /** Throw away what was written. [close] does nothing after this. */
    abstract fun abort()
}

fun OutputStream.abortIfSupported() {
    when (this) {
        is AbortableOutputStream -> abort()
        is DelegateOutputStream -> outputStream.abortIfSupported()
    }
}
