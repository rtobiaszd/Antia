package com.example.services

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class FeedbackStats(
    val aiExamples: Int = 0,
    val realExamples: Int = 0,
    val fingerprintCount: Int = 0,
) {
    val totalExamples: Int get() = aiExamples + realExamples
}

data class LocalFeedbackPrediction(
    val probability: Float,
    val hasStrongFingerprintMatch: Boolean,
    val matchedAsAi: Boolean,
    val hammingDistance: Int,
)

private data class StoredFingerprint(
    val dHash: Long,
    val isAi: Boolean,
    val timestampMs: Long,
)

private data class ReplaySample(
    val features: FloatArray,
    val label: Float,
)

/**
 * Aprendiz local incremental (on-device) que evolui toda vez que o usuário
 * marca um vídeo/post como "Gerado por IA" ou corrige um falso positivo ("Não é IA").
 *
 * Combina:
 * 1. Fingerprint perceptual (dHash 64 bits) para reconhecer rapidamente frames/reposts similares
 * 2. Vetor visual de 48 atributos reais (cor, saturação espacial, gradientes, resíduos de alta frequência)
 * 3. Classificador logístico online treinado via SGD com L2 + replay buffer persistido em disco
 */
class LocalFeedbackLearner(context: Context) {

    private val stateFile = File(context.applicationContext.filesDir, "local_feedback_model.json")

    private val lock = Any()
    private val weights = FloatArray(FEATURE_DIM)
    private var bias = 0f
    private var aiExamples = 0
    private var realExamples = 0
    private val fingerprints = ArrayList<StoredFingerprint>()
    private val replayBuffer = ArrayList<ReplaySample>()

    init {
        loadFromDiskLocked()
    }

    fun getStats(): FeedbackStats = synchronized(lock) {
        FeedbackStats(
            aiExamples = aiExamples,
            realExamples = realExamples,
            fingerprintCount = fingerprints.size,
        )
    }

    fun predict(bitmap: Bitmap): LocalFeedbackPrediction = synchronized(lock) {
        val dHash = computeDHash(bitmap)
        var bestDist = Int.MAX_VALUE
        var bestLabel = false

        for (fp in fingerprints) {
            val dist = java.lang.Long.bitCount(fp.dHash xor dHash)
            if (dist < bestDist) {
                bestDist = dist
                bestLabel = fp.isAi
            }
        }

        if (bestDist <= FINGERPRINT_MATCH_MAX_DIST) {
            return LocalFeedbackPrediction(
                probability = if (bestLabel) 0.98f else 0.04f,
                hasStrongFingerprintMatch = true,
                matchedAsAi = bestLabel,
                hammingDistance = bestDist,
            )
        }

        val features = extractFeatures(bitmap)
        val prob = forward(features)
        return LocalFeedbackPrediction(
            probability = prob,
            hasStrongFingerprintMatch = false,
            matchedAsAi = prob >= 0.5f,
            hammingDistance = bestDist,
        )
    }

    fun learnExample(bitmap: Bitmap, isAi: Boolean): FeedbackStats = synchronized(lock) {
        val dHash = computeDHash(bitmap)
        val features = extractFeatures(bitmap)
        val label = if (isAi) 1f else 0f

        // Atualiza/insere fingerprint perceptual
        val existingIdx = fingerprints.indexOfFirst {
            java.lang.Long.bitCount(it.dHash xor dHash) <= 2
        }
        val entry = StoredFingerprint(
            dHash = dHash,
            isAi = isAi,
            timestampMs = System.currentTimeMillis(),
        )
        if (existingIdx >= 0) {
            fingerprints[existingIdx] = entry
        } else {
            fingerprints.add(entry)
            if (fingerprints.size > MAX_FINGERPRINTS) {
                fingerprints.removeAt(0)
            }
        }

        // Adiciona ao replay buffer para evitar esquecimento catastrófico
        replayBuffer.add(ReplaySample(features, label))
        if (replayBuffer.size > MAX_REPLAY_SAMPLES) {
            replayBuffer.removeAt(0)
        }

        // SGD online no exemplo atual (maior peso) + reforço rápido no replay buffer
        repeat(4) { step ->
            val lr = LEARNING_RATE / (1f + 0.15f * step)
            sgdUpdate(features, label, lr)
        }
        val replayCount = min(replayBuffer.size, 12)
        if (replayCount > 1) {
            for (i in 0 until replayCount) {
                val sample = replayBuffer[replayBuffer.size - 1 - i]
                sgdUpdate(sample.features, sample.label, LEARNING_RATE * 0.35f)
            }
        }

        if (isAi) aiExamples++ else realExamples++
        saveToDiskLocked()

        FeedbackStats(
            aiExamples = aiExamples,
            realExamples = realExamples,
            fingerprintCount = fingerprints.size,
        )
    }

    fun reset(): FeedbackStats = synchronized(lock) {
        weights.fill(0f)
        bias = 0f
        aiExamples = 0
        realExamples = 0
        fingerprints.clear()
        replayBuffer.clear()
        if (stateFile.exists()) stateFile.delete()
        FeedbackStats()
    }

    private fun forward(features: FloatArray): Float {
        var z = bias
        for (i in 0 until FEATURE_DIM) {
            z += weights[i] * features[i]
        }
        return sigmoid(z)
    }

    private fun sgdUpdate(features: FloatArray, label: Float, lr: Float) {
        val pred = forward(features)
        val err = pred - label
        for (i in 0 until FEATURE_DIM) {
            val grad = err * features[i] + L2_REG * weights[i]
            weights[i] = (weights[i] - lr * grad).coerceIn(-6f, 6f)
        }
        bias = (bias - lr * err).coerceIn(-4f, 4f)
    }

    private fun sigmoid(x: Float): Float =
        (1.0 / (1.0 + exp(-x.coerceIn(-12f, 12f).toDouble()))).toFloat()

    /**
     * Difference Hash (dHash) de 64 bits em grade 9x8 em escala de cinza.
     */
    private fun computeDHash(rawBitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(rawBitmap, 9, 8, true)
        var hash = 0L
        var bitIndex = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val left = luminance(scaled.getPixel(x, y))
                val right = luminance(scaled.getPixel(x + 1, y))
                if (left > right) {
                    hash = hash or (1L shl bitIndex)
                }
                bitIndex++
            }
        }
        if (scaled !== rawBitmap) scaled.recycle()
        return hash
    }

    /**
     * Extrai vetor normalizado de 48 atributos reais do frame/imagem:
     * - [0..11]: Histograma RGB (4 bins x 3 canais)
     * - [12..23]: Perfil espacial 2x3 de saturação e luminância
     * - [24..31]: Histograma de magnitude de gradiente/bordas (8 bins)
     * - [32..39]: Energia de resíduo de alta frequência por faixa (8 bins)
     * - [40..47]: Estatísticas globais (contraste, saturação média, razão R/B, entropia, simetria, nitidez)
     */
    private fun extractFeatures(rawBitmap: Bitmap): FloatArray {
        val size = 64
        val bmp = if (rawBitmap.width == size && rawBitmap.height == size) {
            rawBitmap
        } else {
            Bitmap.createScaledBitmap(rawBitmap, size, size, true)
        }
        val pixels = IntArray(size * size)
        bmp.getPixels(pixels, 0, size, 0, 0, size, size)
        if (bmp !== rawBitmap) bmp.recycle()

        val feat = FloatArray(FEATURE_DIM)
        val total = (size * size).toFloat()
        val lum = FloatArray(size * size)
        val sat = FloatArray(size * size)
        var rSum = 0f
        var gSum = 0f
        var bSum = 0f
        var lumSum = 0f
        var satSum = 0f

        for (i in pixels.indices) {
            val px = pixels[i]
            val r = Color.red(px) / 255f
            val g = Color.green(px) / 255f
            val b = Color.blue(px) / 255f
            rSum += r
            gSum += g
            bSum += b

            val y = 0.299f * r + 0.587f * g + 0.114f * b
            lum[i] = y
            lumSum += y

            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val s = if (mx > 0.001f) (mx - mn) / mx else 0f
            sat[i] = s
            satSum += s

            val rBin = (r * 3.999f).toInt().coerceIn(0, 3)
            val gBin = (g * 3.999f).toInt().coerceIn(0, 3)
            val bBin = (b * 3.999f).toInt().coerceIn(0, 3)
            feat[rBin] += 1f
            feat[4 + gBin] += 1f
            feat[8 + bBin] += 1f
        }
        for (i in 0 until 12) feat[i] /= total

        // Perfil espacial 2x3 (6 células -> 6 luminâncias + 6 saturações)
        val cellCounts = FloatArray(6)
        for (y in 0 until size) {
            val row = (y * 2) / size
            for (x in 0 until size) {
                val col = (x * 3) / size
                val cell = row * 3 + col
                val idx = y * size + x
                feat[12 + cell] += lum[idx]
                feat[18 + cell] += sat[idx]
                cellCounts[cell] += 1f
            }
        }
        for (c in 0 until 6) {
            val cnt = max(1f, cellCounts[c])
            feat[12 + c] /= cnt
            feat[18 + c] /= cnt
        }

        // Gradientes + resíduo de alta frequência
        var gradSum = 0f
        var hfSum = 0f
        var smoothCount = 0f
        val innerCount = ((size - 2) * (size - 2)).toFloat()
        for (y in 1 until size - 1) {
            for (x in 1 until size - 1) {
                val idx = y * size + x
                val gx = lum[idx + 1] - lum[idx - 1]
                val gy = lum[idx + size] - lum[idx - size]
                val gMag = sqrt(gx * gx + gy * gy).coerceIn(0f, 1.414f)
                gradSum += gMag
                if (gMag < 0.03f) smoothCount += 1f
                val gBin = ((gMag / 1.414f) * 7.999f).toInt().coerceIn(0, 7)
                feat[24 + gBin] += 1f

                val neighborMean = (lum[idx - 1] + lum[idx + 1] + lum[idx - size] + lum[idx + size]) * 0.25f
                val residual = abs(lum[idx] - neighborMean).coerceIn(0f, 0.5f)
                hfSum += residual
                val hfBin = ((residual / 0.5f) * 7.999f).toInt().coerceIn(0, 7)
                feat[32 + hfBin] += 1f
            }
        }
        for (i in 24 until 40) feat[i] /= innerCount

        val lumMean = lumSum / total
        val satMean = satSum / total
        var lumVar = 0f
        var satVar = 0f
        var symDiff = 0f
        for (i in pixels.indices) {
            val dl = lum[i] - lumMean
            val ds = sat[i] - satMean
            lumVar += dl * dl
            satVar += ds * ds
        }
        for (y in 0 until size) {
            for (x in 0 until size / 2) {
                val left = lum[y * size + x]
                val right = lum[y * size + (size - 1 - x)]
                symDiff += abs(left - right)
            }
        }
        var entropy = 0f
        for (i in 0 until 12) {
            val p = feat[i]
            if (p > 0.0001f) entropy -= p * ln(p.toDouble()).toFloat()
        }

        feat[40] = lumMean
        feat[41] = sqrt(lumVar / total)
        feat[42] = satMean
        feat[43] = sqrt(satVar / total)
        feat[44] = (rSum / max(0.01f, bSum)).coerceIn(0f, 3f) / 3f
        feat[45] = (gradSum / innerCount).coerceIn(0f, 1f)
        feat[46] = (hfSum / innerCount * 8f).coerceIn(0f, 1f)
        feat[47] = (1f - (symDiff / (total * 0.5f))).coerceIn(0f, 1f) * 0.5f +
            (smoothCount / innerCount) * 0.25f +
            (entropy / 4f).coerceIn(0f, 1f) * 0.25f

        return feat
    }

    private fun luminance(px: Int): Float =
        0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)

    private fun loadFromDiskLocked() {
        if (!stateFile.exists()) return
        try {
            val root = JSONObject(stateFile.readText())
            aiExamples = root.optInt("aiExamples", 0)
            realExamples = root.optInt("realExamples", 0)
            bias = root.optDouble("bias", 0.0).toFloat()

            val wArr = root.optJSONArray("weights")
            if (wArr != null && wArr.length() == FEATURE_DIM) {
                for (i in 0 until FEATURE_DIM) {
                    weights[i] = wArr.optDouble(i, 0.0).toFloat()
                }
            }

            fingerprints.clear()
            val fpArr = root.optJSONArray("fingerprints")
            if (fpArr != null) {
                for (i in 0 until fpArr.length()) {
                    val o = fpArr.optJSONObject(i) ?: continue
                    fingerprints.add(
                        StoredFingerprint(
                            dHash = o.optLong("dHash", 0L),
                            isAi = o.optBoolean("isAi", true),
                            timestampMs = o.optLong("ts", 0L),
                        ),
                    )
                }
            }

            replayBuffer.clear()
            val rbArr = root.optJSONArray("replay")
            if (rbArr != null) {
                for (i in 0 until rbArr.length()) {
                    val o = rbArr.optJSONObject(i) ?: continue
                    val fArr = o.optJSONArray("f") ?: continue
                    if (fArr.length() != FEATURE_DIM) continue
                    val f = FloatArray(FEATURE_DIM) { idx -> fArr.optDouble(idx, 0.0).toFloat() }
                    replayBuffer.add(ReplaySample(f, o.optDouble("y", 1.0).toFloat()))
                }
            }
        } catch (_: Exception) {
            weights.fill(0f)
            bias = 0f
        }
    }

    private fun saveToDiskLocked() {
        try {
            val root = JSONObject()
            root.put("aiExamples", aiExamples)
            root.put("realExamples", realExamples)
            root.put("bias", bias.toDouble())

            val wArr = JSONArray()
            weights.forEach { wArr.put(it.toDouble()) }
            root.put("weights", wArr)

            val fpArr = JSONArray()
            fingerprints.forEach { fp ->
                val o = JSONObject()
                o.put("dHash", fp.dHash)
                o.put("isAi", fp.isAi)
                o.put("ts", fp.timestampMs)
                fpArr.put(o)
            }
            root.put("fingerprints", fpArr)

            val rbArr = JSONArray()
            replayBuffer.forEach { sample ->
                val o = JSONObject()
                val fArr = JSONArray()
                sample.features.forEach { fArr.put(it.toDouble()) }
                o.put("f", fArr)
                o.put("y", sample.label.toDouble())
                rbArr.put(o)
            }
            root.put("replay", rbArr)

            stateFile.writeText(root.toString())
        } catch (_: Exception) {
            // Ignora falha transitória de I/O
        }
    }

    companion object {
        private const val FEATURE_DIM = 48
        private const val MAX_FINGERPRINTS = 160
        private const val MAX_REPLAY_SAMPLES = 40
        private const val FINGERPRINT_MATCH_MAX_DIST = 6
        private const val LEARNING_RATE = 0.28f
        private const val L2_REG = 0.008f
    }
}
