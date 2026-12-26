package io.github.djmcc34.translate

import java.io.File

/** One loaded model, 120 to 180 MB. Only for the thread that made it. The names are used in jni.cpp. */
class Engine(folder: File, way: String) {
    private val handle = load(File(folder, way).path, File(folder, "$way.target").exists())

    fun translate(sentence: String) = String(translate(handle, sentence.toByteArray()))

    /** Gives the memory back. Nothing else may be called after it. */
    fun close() = free(handle)

    private external fun load(files: String, twoVocabularies: Boolean): Long
    private external fun translate(handle: Long, text: ByteArray): ByteArray
    private external fun free(handle: Long)

    private companion object {
        init { System.loadLibrary("translate") }
    }
}
