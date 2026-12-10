package com.hyperos4.perfecticons.data.network

import java.io.File
import java.security.MessageDigest

/**
 * Git Blob SHA-1 校验器：计算 "blob <byteLength>\u0000" + payload 的 SHA-1 摘要，
 * 用于与 GitHub Git Trees API 返回的 blob SHA 逐文件比对。
 */
object GitBlobVerifier {

    fun computeBlobSha(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1")
        val header = "blob ${bytes.size}\u0000".toByteArray(Charsets.UTF_8)
        digest.update(header)
        digest.update(bytes)
        return digest.digest().joinToString(separator = "") { "%02x".format(it.toInt() and 0xff) }
    }

    fun computeBlobSha(file: File): String {
        val length = file.length()
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update("blob $length\u0000".toByteArray(Charsets.UTF_8))
        var actualRead = 0L
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
                actualRead += read
            }
        }
        require(actualRead == length) { "读取文件长度不一致：$actualRead != $length" }
        return digest.digest().joinToString(separator = "") { "%02x".format(it.toInt() and 0xff) }
    }

    fun verify(bytes: ByteArray, expectedSha: String, expectedSize: Long = -1L): Boolean {
        if (expectedSize >= 0L && bytes.size.toLong() != expectedSize) return false
        return computeBlobSha(bytes).equals(expectedSha, ignoreCase = true)
    }

    fun verify(file: File, expectedSha: String, expectedSize: Long = -1L): Boolean {
        if (!file.isFile) return false
        if (expectedSize >= 0L && file.length() != expectedSize) return false
        return runCatching {
            computeBlobSha(file).equals(expectedSha, ignoreCase = true)
        }.getOrDefault(false)
    }
}
