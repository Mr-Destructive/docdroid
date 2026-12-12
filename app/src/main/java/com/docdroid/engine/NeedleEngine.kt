package com.docdroid.engine

import android.content.Context
import com.cactus.CactusJNI
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * High-level wrapper around the Cactus Needle model.
 * Handles model lifecycle, initialization, and tool-call generation.
 *
 * Usage:
 *   val engine = NeedleEngine(context)
 *   engine.init()
 *   val result = engine.route("Merge report.pdf and appendix.pdf")
 *   engine.destroy()
 */
class NeedleEngine(private val context: Context) {

    private var handle: Long = 0L
    private var initialized = false

    companion object {
        private const val TAG = "NeedleEngine"
        private const val BUFFER_SIZE = 65536
        private const val MODEL_ASSET_DIR = "needle"
    }

    /**
     * Copy the CQ4 model bundle from assets to internal storage,
     * then initialize the Cactus engine.
     */
    suspend fun init(): Boolean = withContext(Dispatchers.IO) {
        if (initialized) return@withContext true

        try {
            val modelDir = copyAssetDir(MODEL_ASSET_DIR, "needle_model")
            handle = CactusJNI.nativeInit(modelDir.absolutePath, null, false)
            if (handle == 0L) {
                android.util.Log.e(TAG, "nativeInit failed: ${CactusJNI.nativeGetLastError()}")
                return@withContext false
            }
            initialized = true
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } catch (e: LinkageError) {
            // libcactus_engine.so missing or JNI symbols mismatched: report instead of crashing.
            android.util.Log.e(TAG, "Cactus native library unavailable", e)
            false
        }
    }

    /**
     * Route a natural language request to the appropriate tool.
     * Returns the raw JSON function call from Needle.
     *
     * @param query User's natural language request
     * @param toolsJson JSON array of tool definitions
     * @return JSON array of tool calls: [{"name":"tool_name","arguments":{...}}] (may be "[]")
     */
    suspend fun route(query: String, toolsJson: String): String? = withContext(Dispatchers.Default) {
        if (!initialized || handle == 0L) return@withContext null

        try {
            val messages = """[{"role":"user","content":${escapeJson(query)}}]"""
            val buffer = ByteArray(BUFFER_SIZE)

            val rc = CactusJNI.nativeComplete(
                handle,
                messages,
                buffer,
                null,
                toolsJson,
                null,
                null
            )
            if (rc < 0) {
                android.util.Log.e(TAG, "nativeComplete failed: ${CactusJNI.nativeGetLastError()}")
                return@withContext null
            }

            val end = buffer.indexOf(0.toByte()).let { if (it < 0) buffer.size else it }
            val response = String(buffer, 0, end).trim()
            if (response.isBlank()) return@withContext null

            // Cactus returns an envelope {"success":..,"response":..,"function_calls":[...]};
            // the harness expects the tool call(s) themselves.
            val calls = jacksonObjectMapper().readTree(response).get("function_calls")
            if (calls == null || !calls.isArray) null else calls.toString()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Free model resources.
     */
    fun destroy() {
        if (handle != 0L) {
            CactusJNI.nativeDestroy(handle)
            handle = 0L
        }
        initialized = false
    }

    fun isInitialized(): Boolean = initialized

    /**
     * Copy an asset directory to internal storage, mirroring its layout
     * (asset "needle/a/b.weights" -> filesDir/needle_model/a/b.weights).
     * Files already present are skipped; returns the destination path.
     */
    private fun copyAssetDir(assetName: String, destName: String): java.io.File {
        val dest = java.io.File(context.filesDir, destName)
        val assetManager = context.assets
        val files = assetManager.list(assetName) ?: emptyArray()

        if (files.isEmpty()) {
            // It's a file. Earlier builds created a directory at this path by mistake.
            if (dest.isDirectory) dest.deleteRecursively()
            if (!dest.exists()) {
                dest.parentFile?.mkdirs()
                val tmp = java.io.File(dest.path + ".tmp")
                assetManager.open(assetName).use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                if (!tmp.renameTo(dest)) throw java.io.IOException("Failed to write $dest")
            }
        } else {
            // It's a directory, recurse
            dest.mkdirs()
            for (file in files) {
                copyAssetDir("$assetName/$file", "$destName/$file")
            }
        }

        return dest
    }

    private fun escapeJson(s: String): String {
        return "\"${s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")}\""
    }
}
