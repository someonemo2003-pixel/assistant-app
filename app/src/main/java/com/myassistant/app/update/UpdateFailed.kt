package com.myassistant.app.update

import android.content.pm.PackageInstaller
import java.io.IOException

/** Nova's update stopped: [message] is the reason in words for the owner, and [cause] is the fault itself for the report. */
class UpdateFailed(message: String, cause: Throwable) : Exception(message, cause) {
    companion object {
        private const val NO_SPACE = "مفيش مساحة كفاية على الموبايل."

        /** How the file system and Android's installer say that the phone is full. */
        private val FULL = listOf("ENOSPC", "No space left", "Not enough space", "Failed to allocate")

        /** Why the download stopped, after its last try. */
        fun downloading(e: Exception) = UpdateFailed(
            when {
                noSpace(e) -> NO_SPACE
                e is ApkDownload.CouldNotSave -> "ما قدرتش أحفظ ملف التحديث."
                e is ApkDownload.HttpError -> "سيرفر التحديث رجّع خطأ رقم ${e.code}."
                e is ApkDownload.Incomplete -> "ملف التحديث ما نزلش كامل."
                e is java.net.UnknownHostException -> "مش قادر أوصل لسيرفر التحديث. اتأكد من النت."
                e is java.io.InterruptedIOException -> "الاتصال بالسيرفر أخد وقت طويل."
                e is javax.net.ssl.SSLHandshakeException || e is javax.net.ssl.SSLPeerUnverifiedException ->
                    "ما قدرتش أعمل اتصال آمن بالسيرفر."
                e is IOException -> "الاتصال بالسيرفر اتقطع."
                else -> "حصل خطأ ومقدرتش أحدد سببه."
            },
            e,
        )

        /** Before the file was handed to Android. */
        fun preparing(e: Exception) = UpdateFailed(if (noSpace(e)) NO_SPACE else "ما قدرتش أجهّز التحديث للتثبيت.", e)

        /** Android's own answer, after it was handed the file. */
        fun installing(status: Int): String = when (status) {
            PackageInstaller.STATUS_FAILURE_STORAGE -> NO_SPACE
            PackageInstaller.STATUS_FAILURE_BLOCKED -> "أندرويد منع تثبيت التحديث."
            PackageInstaller.STATUS_FAILURE_ABORTED -> "التثبيت اتلغى."
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "التحديث مش متوافق مع الموبايل."
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "التحديث مش راكب على نسخة نوفا اللي عندك."
            else -> "أندرويد ما قدرش يثبّت التحديث."
        }

        private fun noSpace(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(8)
            .any { fault -> FULL.any { fault.message.orEmpty().contains(it, ignoreCase = true) } }
    }
}
