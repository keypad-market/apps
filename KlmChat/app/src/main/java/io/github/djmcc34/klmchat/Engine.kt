package io.github.djmcc34.klmchat

/** KLM and its memory of the conversation. Only for the worker thread. The names are used in jni.cpp. */
object Engine {
    init { System.loadLibrary("klmchat") }

    /** The model is [size] bytes in the open file [fd], after [from]. The conversation starts empty. */
    external fun load(fd: Int, from: Long, size: Long)

    /** Takes a message, with [room] pieces kept free for the answer. True if the conversation was full and starts over. Call [rest] at the end. */
    external fun say(text: ByteArray, room: Int): Boolean

    /** Reads a bit of the message; false when all is read. */
    external fun read(): Boolean

    /** The next piece of the answer, which can end in the middle of a letter; null at the end. */
    external fun next(): ByteArray?

    /** Forgets the last message and its answer. */
    external fun undo()

    /** Ends the threads that [say] started. */
    external fun rest()

    /** Forgets the conversation. */
    external fun reset()
}
