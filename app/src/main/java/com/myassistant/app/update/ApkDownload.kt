package com.myassistant.app.update

/**
 * Decisions for downloading the update APK in parts (pure, for tests). [expected] is the size GitHub lists for the
 * APK; 0 or less means unknown, and then nothing can be resumed or checked.
 */
object ApkDownload {
    /** A part bigger than the APK can't be a piece of it: start over. */
    fun keepPart(partLength: Long, expected: Long): Boolean = expected <= 0 || partLength <= expected

    /** Whether anything is left to download. */
    fun needsMore(partLength: Long, expected: Long): Boolean = expected <= 0 || partLength < expected

    /** The Range header to ask for the rest (null = from the start). */
    fun range(partLength: Long): String? = if (partLength > 0) "bytes=$partLength-" else null

    /** The finished file may be installed only when it's exactly the listed size (when that's known). */
    fun isComplete(length: Long, expected: Long): Boolean = expected <= 0 || length == expected
}
