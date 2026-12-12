package com.cactus

/**
 * JNI bridge to the Cactus Engine native library (libcactus_engine.so).
 *
 * The package/class name and signatures MUST match android/cactus_jni.cpp in
 * cactus-compute/engine, which exports Java_com_cactus_CactusJNI_* symbols.
 * Moving this class to another package breaks JNI linkage (UnsatisfiedLinkError).
 *
 * Build: cactus build --android
 * Copy: android/libcactus_engine.so → app/src/main/jniLibs/arm64-v8a/
 */
object CactusJNI {

    init {
        System.loadLibrary("cactus_engine")
    }

    /** @return Model handle (pointer), or 0 on failure (see [nativeGetLastError]). */
    @JvmStatic external fun nativeInit(modelPath: String, corpusDir: String?, cacheIndex: Boolean): Long

    @JvmStatic external fun nativeDestroy(handle: Long)

    /**
     * Writes a JSON envelope into [responseBuffer]:
     * {"success":..,"error":..,"response":"..","function_calls":[{"name":..,"arguments":{..}}],..}
     * @return 0 or positive on success, negative on error
     */
    @JvmStatic external fun nativeComplete(
        handle: Long,
        messagesJson: String,
        responseBuffer: ByteArray,
        optionsJson: String?,
        toolsJson: String?,
        callback: CactusTokenCallback?,
        pcmData: ByteArray?
    ): Int

    @JvmStatic external fun nativeGetLastError(): String
}

fun interface CactusTokenCallback {
    fun onToken(token: String, tokenId: Int)
}
