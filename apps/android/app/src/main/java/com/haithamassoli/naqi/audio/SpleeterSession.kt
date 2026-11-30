package com.haithamassoli.naqi.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.haithamassoli.naqi.ml.ModelSmoke
import com.haithamassoli.naqi.ml.NaqiModel
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The ORT half of [SpleeterSeparator]: |X| (2, 1, 512, 1024) in, the vocal mask out. Serialized, like the separator. */
class SpleeterSession(context: Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val input = ByteBuffer.allocateDirect(SIZE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        val file = ModelSmoke.modelFile(context, NaqiModel.SPLEETER)
            ?: error("spleeter model not bundled — run scripts/fetch-models.sh")
        // CPU EP with the arena off, as for htdemucs: RSS falls back between windows.
        session = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(THREADS)
            addConfigEntry("session.intra_op.allow_spinning", "0")
            setCPUArenaAllocator(false)
            setMemoryPatternOptimization(false)
        }.use { env.createSession(file.absolutePath, it) }
    }

    fun infer(magnitude: FloatArray, mask: FloatArray) {
        input.clear()
        input.put(magnitude)
        input.rewind()
        OnnxTensor.createTensor(env, input, SHAPE).use { x ->
            session.run(mapOf("x" to x)).use { (it[0] as OnnxTensor).floatBuffer.get(mask) }
        }
    }

    override fun close() = session.close()

    private companion object {
        val SHAPE = longArrayOf(2, 1, SpleeterSeparator.FRAMES.toLong(), SpleeterSeparator.BINS.toLong())
        const val SIZE = 2 * SpleeterSeparator.FRAMES * SpleeterSeparator.BINS
        // ponytail: same cap as htdemucs; sweep 2/4/6 on the S23 if Fast's wall matters more.
        val THREADS = Runtime.getRuntime().availableProcessors().coerceAtMost(6)
    }
}
