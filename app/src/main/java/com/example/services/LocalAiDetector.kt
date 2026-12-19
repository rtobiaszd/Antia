package com.example.services

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.example.model.ALT_ONNX_MODEL_URL
import com.example.model.DEFAULT_ONNX_MODEL_URL
import com.example.model.ModelDownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.exp
import kotlin.math.max

data class AiClassificationResult(
    val isAi: Boolean,
    val confidence: Float,
    val fromCache: Boolean = false,
)

data class ModelMetadata(
    val aiClassIndex: Int = 0, // Padrão onnx-community/ai-image-detect-distilled-ONNX: 0=fake, 1=real
    val mean: FloatArray = floatArrayOf(0.5f, 0.5f, 0.5f),
    val std: FloatArray = floatArrayOf(0.5f, 0.5f, 0.5f),
    val inputSize: Int = 224,
)

/**
 * Detector visual offline usando Microsoft ONNX Runtime Android + OkHttp (redirecionamentos CDN/HF).
 *
 * - Baixa modelo INT8 real do Hugging Face (ex: onnx-community/ai-image-detect-distilled-ONNX)
 * - Lê config.json e preprocessor_config.json automaticamente para alinhar índice da classe "fake" e normalização
 * - Redimensiona imagens suspeitas para 224x224 RGB ([1, 3, 224, 224]) e roda inferência serializada
 */
class LocalAiDetector(context: Context) {

    private val appContext = context.applicationContext
    private val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }
    private val modelFile = File(modelsDir, MODEL_FILE_NAME)
    private val tempFile = File(modelsDir, "$MODEL_FILE_NAME.part")
    private val metaFile = File(modelsDir, META_FILE_NAME)
    private val feedbackLearner = LocalFeedbackLearner(appContext)
    private val hasEmbeddedAsset: Boolean = checkEmbeddedAssetExists()
    private val extractLock = Any()

    init {
        // Remove modelo INT8 antigo incompatível (ConvInteger) caso exista de versão anterior
        try {
            val legacy = File(modelsDir, LEGACY_BROKEN_MODEL_FILE_NAME)
            if (legacy.exists()) legacy.delete()
            val legacyPart = File(modelsDir, "$LEGACY_BROKEN_MODEL_FILE_NAME.part")
            if (legacyPart.exists()) legacyPart.delete()
        } catch (_: Exception) {
        }
    }

    private val httpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private val imageClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val inferenceMutex = Mutex()
    private val resultCache = LruCache<String, AiClassificationResult>(CACHE_MAX_ENTRIES)

    @Volatile
    private var ortEnv: OrtEnvironment? = null

    @Volatile
    private var ortSession: OrtSession? = null

    @Volatile
    private var metadata: ModelMetadata = loadSavedMetadata()

    private fun checkEmbeddedAssetExists(): Boolean {
        return try {
            val entries = appContext.assets.list("models")
            entries?.contains(MODEL_FILE_NAME) == true
        } catch (_: Exception) {
            try {
                appContext.assets.open(EMBEDDED_ASSET_PATH).use { true }
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun ensureEmbeddedModelExtracted(): Boolean = synchronized(extractLock) {
        if (modelFile.exists() && modelFile.length() > MIN_VALID_MODEL_BYTES) {
            return true
        }
        if (!hasEmbeddedAsset) return false
        return try {
            if (tempFile.exists()) tempFile.delete()
            appContext.assets.open(EMBEDDED_ASSET_PATH).use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.flush()
                }
            }
            if (tempFile.length() < MIN_VALID_MODEL_BYTES) {
                tempFile.delete()
                return false
            }
            if (modelFile.exists()) modelFile.delete()
            if (!tempFile.renameTo(modelFile)) {
                tempFile.copyTo(modelFile, overwrite = true)
                tempFile.delete()
            }
            // Usa metadados exatos do modelo embutido (0=fake, 1=real, 224x224, mean/std=0.5)
            metadata = ModelMetadata(
                aiClassIndex = 0,
                mean = floatArrayOf(0.5f, 0.5f, 0.5f),
                std = floatArrayOf(0.5f, 0.5f, 0.5f),
                inputSize = 224,
            )
            true
        } catch (_: Exception) {
            if (tempFile.exists()) tempFile.delete()
            false
        }
    }

    fun getFeedbackStats(): FeedbackStats = feedbackLearner.getStats()

    fun resetFeedbackLearning(): FeedbackStats {
        resultCache.evictAll()
        return feedbackLearner.reset()
    }

    fun currentModelState(): ModelDownloadState {
        return when {
            modelFile.exists() && modelFile.length() > MIN_VALID_MODEL_BYTES -> {
                ModelDownloadState.Ready(
                    sizeBytes = modelFile.length(),
                    isSessionLoaded = ortSession != null,
                    isEmbedded = hasEmbeddedAsset && !metaFile.exists(),
                )
            }
            hasEmbeddedAsset -> {
                ModelDownloadState.Ready(
                    sizeBytes = EMBEDDED_MODEL_BYTES_HINT,
                    isSessionLoaded = ortSession != null,
                    isEmbedded = true,
                )
            }
            else -> ModelDownloadState.NotDownloaded
        }
    }

    fun isReady(): Boolean =
        (modelFile.exists() && modelFile.length() > MIN_VALID_MODEL_BYTES) || hasEmbeddedAsset

    suspend fun downloadModel(
        modelUrl: String,
        onProgress: (ModelDownloadState.Downloading) -> Unit,
    ): ModelDownloadState = withContext(Dispatchers.IO) {
        val trimmed = modelUrl.trim()
        if (!trimmed.startsWith("https://")) {
            return@withContext ModelDownloadState.Error("URL inválida. Use um link HTTPS para um arquivo .onnx.")
        }

        val candidates = buildCandidateUrls(trimmed)
        var lastError = "Não foi possível baixar o modelo."

        for (candidateUrl in candidates) {
            try {
                val result = attemptSingleDownload(candidateUrl, onProgress)
                if (result is ModelDownloadState.Ready) {
                    // Baixa config.json e preprocessor_config.json para descobrir id2label exato
                    val resolvedMeta = fetchAndSaveRepoMetadata(candidateUrl)
                    metadata = resolvedMeta
                    resultCache.evictAll()
                    return@withContext result
                } else if (result is ModelDownloadState.Error) {
                    lastError = result.message
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastError = "Falha no download (${e.javaClass.simpleName}): ${e.message ?: "erro de rede"}"
            }
        }

        ModelDownloadState.Error(lastError)
    }

    private suspend fun attemptSingleDownload(
        url: String,
        onProgress: (ModelDownloadState.Downloading) -> Unit,
    ): ModelDownloadState {
        if (tempFile.exists()) tempFile.delete()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/octet-stream, */*")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                return ModelDownloadState.Error(
                    "HTTP ${response.code} ao baixar ${url.substringAfterLast('/')}.",
                )
            }
            val body = response.body ?: return ModelDownloadState.Error("Resposta vazia do servidor.")
            val totalBytes = body.contentLength().coerceAtLeast(0L)
            var downloaded = 0L
            var lastEmitPct = -1

            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read

                        val pct = if (totalBytes > 0) {
                            ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        } else {
                            ((downloaded / (256 * 1024L)) % 95).toInt()
                        }
                        if (pct != lastEmitPct) {
                            lastEmitPct = pct
                            onProgress(
                                ModelDownloadState.Downloading(
                                    progressPercent = pct,
                                    bytesDownloaded = downloaded,
                                    totalBytes = totalBytes,
                                ),
                            )
                        }
                    }
                    output.flush()
                }
            }
        }

        if (tempFile.length() < MIN_VALID_MODEL_BYTES) {
            tempFile.delete()
            return ModelDownloadState.Error("Arquivo baixado é inválido ou pequeno demais.")
        }

        // Verifica assinatura básica para evitar salvar HTML de erro 404/login
        val headText = tempFile.inputStream().use { stream ->
            val h = ByteArray(64)
            val n = stream.read(h)
            if (n > 0) String(h, 0, n, Charsets.UTF_8).lowercase() else ""
        }
        if (headText.contains("<!doctype") || headText.contains("<html")) {
            tempFile.delete()
            return ModelDownloadState.Error("O link retornou uma página HTML em vez de um arquivo .onnx.")
        }

        if (modelFile.exists()) modelFile.delete()
        if (!tempFile.renameTo(modelFile)) {
            tempFile.copyTo(modelFile, overwrite = true)
            tempFile.delete()
        }

        return ModelDownloadState.Ready(
            sizeBytes = modelFile.length(),
            isSessionLoaded = false,
        )
    }

    private fun buildCandidateUrls(primaryUrl: String): List<String> = buildList {
        add(primaryUrl)
        // Se for o padrão oficial, adiciona fallback para o segundo modelo verificado
        if (primaryUrl == DEFAULT_ONNX_MODEL_URL) {
            add("https://huggingface.co/onnx-community/ai-image-detect-distilled-ONNX/resolve/main/onnx/model_q4.onnx")
            add(ALT_ONNX_MODEL_URL)
        } else if (primaryUrl.contains("/resolve/main/onnx/")) {
            val base = primaryUrl.substringBefore("/onnx/")
            val alt = listOf("model.onnx", "model_fp16.onnx", "model_quantized.onnx")
            alt.forEach { file ->
                val candidate = "$base/onnx/$file"
                if (candidate != primaryUrl) add(candidate)
            }
        }
    }.distinct()

    private fun fetchAndSaveRepoMetadata(modelUrl: String): ModelMetadata {
        val defaultIdx = if (modelUrl.contains("ai-image-detection-ONNX")) 1 else 0
        var aiIndex = defaultIdx
        var mean = floatArrayOf(0.5f, 0.5f, 0.5f)
        var std = floatArrayOf(0.5f, 0.5f, 0.5f)
        var inputSize = 224

        if (modelUrl.contains("/resolve/main/")) {
            val repoRoot = modelUrl.substringBefore("/resolve/main/") + "/resolve/main"
            try {
                val cfgReq = Request.Builder()
                    .url("$repoRoot/config.json")
                    .header("User-Agent", USER_AGENT)
                    .build()
                imageClient.newCall(cfgReq).execute().use { res ->
                    if (res.isSuccessful) {
                        val json = JSONObject(res.body?.string().orEmpty())
                        val id2label = json.optJSONObject("id2label")
                        if (id2label != null) {
                            val keys = id2label.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val lbl = id2label.optString(k).lowercase()
                                if (
                                    lbl.contains("fake") ||
                                    lbl.contains("ai") ||
                                    lbl.contains("artificial") ||
                                    lbl.contains("synthetic") ||
                                    lbl.contains("generated")
                                ) {
                                    aiIndex = k.toIntOrNull() ?: aiIndex
                                    break
                                }
                            }
                        }
                        val imgSize = json.optInt("image_size", 0)
                        if (imgSize in 128..512) inputSize = imgSize
                    }
                }
            } catch (_: Exception) {
                // Usa defaultIdx baseado no repositório conhecido
            }

            try {
                val prepReq = Request.Builder()
                    .url("$repoRoot/preprocessor_config.json")
                    .header("User-Agent", USER_AGENT)
                    .build()
                imageClient.newCall(prepReq).execute().use { res ->
                    if (res.isSuccessful) {
                        val json = JSONObject(res.body?.string().orEmpty())
                        val meanArr = json.optJSONArray("image_mean")
                        val stdArr = json.optJSONArray("image_std")
                        if (meanArr != null && meanArr.length() == 3) {
                            mean = FloatArray(3) { i -> meanArr.optDouble(i, 0.5).toFloat() }
                        }
                        if (stdArr != null && stdArr.length() == 3) {
                            std = FloatArray(3) { i -> stdArr.optDouble(i, 0.5).toFloat().coerceAtLeast(0.01f) }
                        }
                        val sizeObj = json.optJSONObject("size")
                        val h = sizeObj?.optInt("height", 0) ?: 0
                        if (h in 128..512) inputSize = h
                    }
                }
            } catch (_: Exception) {
                // Mantém [0.5, 0.5, 0.5]
            }
        }

        val saved = ModelMetadata(aiClassIndex = aiIndex, mean = mean, std = std, inputSize = inputSize)
        try {
            val out = JSONObject()
            out.put("aiClassIndex", saved.aiClassIndex)
            out.put("inputSize", saved.inputSize)
            out.put("mean0", saved.mean[0].toDouble())
            out.put("mean1", saved.mean[1].toDouble())
            out.put("mean2", saved.mean[2].toDouble())
            out.put("std0", saved.std[0].toDouble())
            out.put("std1", saved.std[1].toDouble())
            out.put("std2", saved.std[2].toDouble())
            metaFile.writeText(out.toString())
        } catch (_: Exception) {
        }
        return saved
    }

    private fun loadSavedMetadata(): ModelMetadata {
        if (!metaFile.exists()) return ModelMetadata()
        return try {
            val j = JSONObject(metaFile.readText())
            ModelMetadata(
                aiClassIndex = j.optInt("aiClassIndex", 0),
                inputSize = j.optInt("inputSize", 224).coerceIn(128, 512),
                mean = floatArrayOf(
                    j.optDouble("mean0", 0.5).toFloat(),
                    j.optDouble("mean1", 0.5).toFloat(),
                    j.optDouble("mean2", 0.5).toFloat(),
                ),
                std = floatArrayOf(
                    j.optDouble("std0", 0.5).toFloat().coerceAtLeast(0.01f),
                    j.optDouble("std1", 0.5).toFloat().coerceAtLeast(0.01f),
                    j.optDouble("std2", 0.5).toFloat().coerceAtLeast(0.01f),
                ),
            )
        } catch (_: Exception) {
            ModelMetadata()
        }
    }

    suspend fun ensureSessionLoaded(): Result<Unit> = withContext(Dispatchers.IO) {
        if (ortSession != null) return@withContext Result.success(Unit)
        if (!ensureEmbeddedModelExtracted() && !(modelFile.exists() && modelFile.length() > MIN_VALID_MODEL_BYTES)) {
            return@withContext Result.failure(IllegalStateException("Modelo ONNX não disponível."))
        }

        inferenceMutex.withLock {
            if (ortSession != null) return@withContext Result.success(Unit)
            return@withContext try {
                val env = OrtEnvironment.getEnvironment()
                val session = try {
                    val opts = OrtSession.SessionOptions().apply {
                        setIntraOpNumThreads(2)
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
                    }
                    env.createSession(modelFile.absolutePath, opts)
                } catch (_: Exception) {
                    val fallbackOpts = OrtSession.SessionOptions().apply {
                        setIntraOpNumThreads(1)
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
                    }
                    env.createSession(modelFile.absolutePath, fallbackOpts)
                }
                // Atualiza inputSize se o tensor do modelo definir explicitamente
                val firstInput = session.inputInfo.values.firstOrNull()?.info as? TensorInfo
                val dims = firstInput?.shape
                if (dims != null && dims.size == 4 && dims[2] in 128..512 && dims[3] in 128..512) {
                    metadata = metadata.copy(inputSize = dims[2].toInt())
                }
                ortEnv = env
                ortSession = session
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    suspend fun classifyImageBase64(dataUrl: String): AiClassificationResult? = withContext(Dispatchers.IO) {
        if (!dataUrl.startsWith("data:image/")) return@withContext null
        val commaIdx = dataUrl.indexOf(',')
        if (commaIdx == -1 || commaIdx + 1 >= dataUrl.length) return@withContext null
        if (!isReady()) return@withContext null
        val loaded = ensureSessionLoaded()
        if (loaded.isFailure) return@withContext null

        val bytes = try {
            android.util.Base64.decode(dataUrl.substring(commaIdx + 1), android.util.Base64.DEFAULT)
        } catch (_: Exception) {
            return@withContext null
        }
        if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) return@withContext null

        val bitmap = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        } ?: return@withContext null

        inferenceMutex.withLock {
            runInferenceOnBitmap(bitmap)
        }
    }

    suspend fun teachFromUserFeedback(
        imageUrl: String?,
        dataUrl: String?,
        isAi: Boolean,
    ): FeedbackStats = withContext(Dispatchers.IO) {
        var bitmap: Bitmap? = null
        if (!dataUrl.isNullOrBlank() && dataUrl.startsWith("data:image/")) {
            val commaIdx = dataUrl.indexOf(',')
            if (commaIdx != -1 && commaIdx + 1 < dataUrl.length) {
                val bytes = try {
                    android.util.Base64.decode(dataUrl.substring(commaIdx + 1), android.util.Base64.DEFAULT)
                } catch (_: Exception) {
                    null
                }
                if (bytes != null && bytes.isNotEmpty() && bytes.size <= MAX_IMAGE_BYTES) {
                    bitmap = try {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    } catch (_: Exception) {
                        null
                    }
                }
            }
        }
        if (bitmap == null && !imageUrl.isNullOrBlank() &&
            (imageUrl.startsWith("http://") || imageUrl.startsWith("https://"))
        ) {
            bitmap = downloadBitmap(imageUrl, metadata.inputSize)
        }

        if (bitmap == null) {
            return@withContext feedbackLearner.getStats()
        }

        try {
            val updatedStats = feedbackLearner.learnExample(bitmap, isAi)
            if (!imageUrl.isNullOrBlank()) {
                resultCache.remove(imageUrl)
            }
            updatedStats
        } finally {
            bitmap.recycle()
        }
    }

    private fun runInferenceOnBitmap(rawBitmap: Bitmap): AiClassificationResult? {
        val env = ortEnv
        val session = ortSession
        val meta = metadata
        val inputSize = meta.inputSize

        // Avalia o aprendiz local (fingerprints perceptuais + classificador SGD incremental)
        val localPred = feedbackLearner.predict(rawBitmap)
        val localTotal = feedbackLearner.getStats().totalExamples

        if (localPred.hasStrongFingerprintMatch) {
            rawBitmap.recycle()
            return AiClassificationResult(
                isAi = localPred.matchedAsAi,
                confidence = if (localPred.matchedAsAi) 0.96f else 0.05f,
            )
        }

        if (env == null || session == null) {
            rawBitmap.recycle()
            if (localTotal >= 2) {
                return AiClassificationResult(
                    isAi = localPred.probability >= AI_CONFIDENCE_THRESHOLD,
                    confidence = localPred.probability.coerceIn(0f, 1f),
                )
            }
            return null
        }

        var scaledBitmap: Bitmap? = null
        var tensor: OnnxTensor? = null
        var output: OrtSession.Result? = null
        return try {
            scaledBitmap = if (rawBitmap.width == inputSize && rawBitmap.height == inputSize) {
                rawBitmap
            } else {
                Bitmap.createScaledBitmap(rawBitmap, inputSize, inputSize, true).also {
                    rawBitmap.recycle()
                }
            }
            val floatBuffer = bitmapToNormalizedNchwBuffer(scaledBitmap, meta)
            val shape = longArrayOf(1L, 3L, inputSize.toLong(), inputSize.toLong())
            tensor = OnnxTensor.createTensor(env, floatBuffer, shape)

            val inputName = session.inputNames.firstOrNull() ?: return null
            output = session.run(mapOf(inputName to tensor))

            val onnxScore = extractAiProbability(output, meta.aiClassIndex) ?: return null
            val combinedScore = if (localTotal >= 2) {
                // Quanto mais exemplos o usuário ensinar, maior o peso adaptativo (15% -> 45%)
                val adaptiveWeight = (0.15f + (localTotal / 25f) * 0.30f).coerceIn(0.15f, 0.45f)
                (onnxScore * (1f - adaptiveWeight) + localPred.probability * adaptiveWeight).coerceIn(0f, 1f)
            } else {
                onnxScore.coerceIn(0f, 1f)
            }
            AiClassificationResult(
                isAi = combinedScore >= AI_CONFIDENCE_THRESHOLD,
                confidence = combinedScore,
            )
        } catch (_: Exception) {
            null
        } finally {
            try { output?.close() } catch (_: Exception) {}
            try { tensor?.close() } catch (_: Exception) {}
            scaledBitmap?.recycle()
        }
    }

    suspend fun classifyImage(imageUrl: String): AiClassificationResult? = withContext(Dispatchers.IO) {
        if (!imageUrl.startsWith("http://") && !imageUrl.startsWith("https://")) return@withContext null

        resultCache.get(imageUrl)?.let { cached ->
            return@withContext cached.copy(fromCache = true)
        }

        if (!isReady()) return@withContext null
        val loaded = ensureSessionLoaded()
        if (loaded.isFailure) return@withContext null

        inferenceMutex.withLock {
            resultCache.get(imageUrl)?.let { cached ->
                return@withContext cached.copy(fromCache = true)
            }

            val rawBitmap = downloadBitmap(imageUrl, metadata.inputSize) ?: return@withContext null
            val result = runInferenceOnBitmap(rawBitmap)
            if (result != null) {
                resultCache.put(imageUrl, result)
            }
            result
        }
    }

    fun unloadSession() {
        try { ortSession?.close() } catch (_: Exception) {} finally { ortSession = null }
    }

    fun restoreEmbeddedModel() {
        unloadSession()
        resultCache.evictAll()
        if (metaFile.exists()) metaFile.delete()
        if (modelFile.exists()) modelFile.delete()
        ensureEmbeddedModelExtracted()
    }

    fun deleteModel() {
        unloadSession()
        resultCache.evictAll()
        if (tempFile.exists()) tempFile.delete()
        if (modelFile.exists()) modelFile.delete()
        if (metaFile.exists()) metaFile.delete()
    }

    private fun downloadBitmap(imageUrl: String, targetSize: Int): Bitmap? {
        return try {
            val req = Request.Builder()
                .url(imageUrl)
                .header("User-Agent", USER_AGENT)
                .build()
            imageClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return null
                val bytes = res.body?.bytes() ?: return null
                if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) return null

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, targetSize)
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, target: Int): Int {
        var inSample = 1
        while (width / inSample > target * 2 && height / inSample > target * 2) {
            inSample *= 2
        }
        return max(1, inSample)
    }

    private fun bitmapToNormalizedNchwBuffer(bitmap: Bitmap, meta: ModelMetadata): FloatBuffer {
        val size = meta.inputSize
        val pixels = IntArray(size * size)
        bitmap.getPixels(pixels, 0, size, 0, 0, size, size)

        val channelSize = size * size
        val buffer = FloatBuffer.allocate(3 * channelSize)
        val array = buffer.array()
        val m = meta.mean
        val s = meta.std

        for (i in pixels.indices) {
            val px = pixels[i]
            val r = ((px shr 16) and 0xFF) / 255f
            val g = ((px shr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            array[i] = (r - m[0]) / s[0]
            array[channelSize + i] = (g - m[1]) / s[1]
            array[2 * channelSize + i] = (b - m[2]) / s[2]
        }
        buffer.rewind()
        return buffer
    }

    private fun extractAiProbability(result: OrtSession.Result, aiClassIndex: Int): Float? {
        if (result.size() == 0) return null
        val rawValue = result[0].value ?: return null
        val logits = when (rawValue) {
            is Array<*> -> (rawValue.firstOrNull() as? FloatArray)
            is FloatArray -> rawValue
            else -> null
        } ?: return null

        return when {
            logits.size == 1 -> sigmoid(logits[0])
            logits.size >= 2 -> {
                val maxLogit = max(logits[0], logits[1])
                val e0 = exp((logits[0] - maxLogit).toDouble())
                val e1 = exp((logits[1] - maxLogit).toDouble())
                val aiIdx = aiClassIndex.coerceIn(0, 1)
                val targetExp = if (aiIdx == 0) e0 else e1
                (targetExp / (e0 + e1)).toFloat()
            }
            else -> null
        }
    }

    private fun sigmoid(x: Float): Float = (1.0 / (1.0 + exp(-x.toDouble()))).toFloat()

    companion object {
        private const val LEGACY_BROKEN_MODEL_FILE_NAME = "ai_vs_real_quant.onnx"
        private const val MODEL_FILE_NAME = "ai_vs_real_fp32.onnx"
        private const val EMBEDDED_ASSET_PATH = "models/ai_vs_real_fp32.onnx"
        private const val EMBEDDED_MODEL_BYTES_HINT = 58_410_332L
        private const val META_FILE_NAME = "ai_vs_real_meta.json"
        private const val MIN_VALID_MODEL_BYTES = 200 * 1024L
        private const val MAX_IMAGE_BYTES = 6 * 1024 * 1024
        private const val CACHE_MAX_ENTRIES = 120
        private const val USER_AGENT = "AI-Shield-Android/1.0"
        const val AI_CONFIDENCE_THRESHOLD = 0.72f
    }
}
