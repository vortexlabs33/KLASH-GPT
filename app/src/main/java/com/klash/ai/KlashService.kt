package com.klash.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class KlashService : Service(), TextToSpeech.OnInitListener {

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var isListeningActive = false
    private var isProcessingCommand = false
    private lateinit var memoryManager: MemoryManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val networkExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        memoryManager = MemoryManager(this)
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.US
            isTtsReady = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createNotificationChannel()
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("KLASH AI")
            .setContentText("Say \"Heyy KLASH AI\" to wake me up")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

        startForeground(1, notification)
        startWakeWordLoop()
        return START_STICKY
    }

    private fun startWakeWordLoop() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.w("KlashService", "SpeechRecognizer not available on this device")
            return
        }

        mainHandler.post {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
                speechRecognizer?.setRecognitionListener(createListener())
            }
            beginListeningSession()
        }
    }

    private fun beginListeningSession() {
        if (isListeningActive || isProcessingCommand) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            isListeningActive = true
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            isListeningActive = false
            restartListeningDelayed(1200L)
        }
    }

    private fun createListener(): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                isListeningActive = false
            }

            override fun onError(error: Int) {
                isListeningActive = false
                if (!isProcessingCommand) {
                    restartListeningDelayed(1000L)
                }
            }

            override fun onResults(results: Bundle?) {
                isListeningActive = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    handleHeardPhrase(matches[0])
                }
                if (!isProcessingCommand) {
                    restartListeningDelayed(400L)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val heard = matches[0].lowercase(Locale.getDefault())
                    if (containsWakeWord(heard)) {
                        try {
                            speechRecognizer?.stopListening()
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    private fun containsWakeWord(text: String): Boolean {
        val cleaned = text.lowercase(Locale.getDefault()).trim()
        return cleaned.contains("heyy klash ai") ||
            cleaned.contains("hey klash ai") ||
            cleaned.contains("heyy klash") ||
            cleaned.contains("hey klash")
    }

    private fun handleHeardPhrase(spokenText: String) {
        val lower = spokenText.lowercase(Locale.getDefault())
        if (!containsWakeWord(lower)) return

        val command = lower
            .replace("heyy klash ai", "")
            .replace("hey klash ai", "")
            .replace("heyy klash", "")
            .replace("hey klash", "")
            .trim()

        if (command.isEmpty()) {
            speakReply("Yes, I am listening.")
            return
        }

        if (handleDirectDeviceCommand(command)) {
            return
        }

        askSavedApiBrain(command)
    }

    private fun handleDirectDeviceCommand(command: String): Boolean {
        val acc = KlashAccessibility.activeInstance
        if (command.contains("screenshot")) {
            val ok = acc?.takeKlashScreenshot() == true
            speakReply(if (ok) "Screenshot taken." else "Please enable KLASH AI Control first.")
            return true
        }

        if (command.startsWith("open ")) {
            val target = command.removePrefix("open ").trim()
            val pkg = when {
                target.contains("whatsapp") -> "com.whatsapp"
                target.contains("youtube") -> "com.google.android.youtube"
                target.contains("chrome") -> "com.android.chrome"
                target.contains("camera") -> "com.android.camera2"
                else -> null
            }
            if (pkg != null && acc?.openAppByPackage(pkg) == true) {
                speakReply("Opening $target.")
                return true
            }
        }

        if (command.startsWith("call ")) {
            val rawTarget = command.removePrefix("call ").trim()
            val digitsOnly = rawTarget.filter { it.isDigit() || it == '+' }
            if (digitsOnly.isNotEmpty() && acc?.dialNumber(digitsOnly) == true) {
                speakReply("Opening dialer for $digitsOnly.")
                return true
            }
        }

        return false
    }

    private fun askSavedApiBrain(promptText: String) {
        val key = memoryManager.apiKey
        if (key.isEmpty()) {
            speakReply("No API key saved yet. Please save your API key in KLASH AI.")
            return
        }

        isProcessingCommand = true
        networkExecutor.execute {
            try {
                val (endpoint, model) = memoryManager.resolveEndpointAndModel()
                val url = URL(endpoint)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 20000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer $key")
                }

                val systemPrompt =
                    "You are KLASH AI, a concise voice assistant. Keep spoken answers clear and brief. " +
                        "User profile memory: ${memoryManager.personalMemoryJson}"

                val messagesArray = JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", systemPrompt))
                    put(JSONObject().put("role", "user").put("content", promptText))
                }

                val payload = JSONObject().apply {
                    put("model", model)
                    put("messages", messagesArray)
                    put("max_tokens", 180)
                }

                OutputStreamWriter(conn.outputStream).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val rawResponse = BufferedReader(InputStreamReader(stream)).use { it.readText() }
                conn.disconnect()

                if (code !in 200..299) {
                    mainHandler.post {
                        isProcessingCommand = false
                        speakReply("API error code $code.")
                        restartListeningDelayed(600L)
                    }
                    return@execute
                }

                val json = JSONObject(rawResponse)
                val choices = json.optJSONArray("choices")
                val replyText = choices
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()

                mainHandler.post {
                    isProcessingCommand = false
                    if (replyText.isNotEmpty()) {
                        speakReply(replyText)
                    } else {
                        speakReply("I received an empty response.")
                    }
                    restartListeningDelayed(600L)
                }
            } catch (_: Exception) {
                mainHandler.post {
                    isProcessingCommand = false
                    speakReply("I could not reach the AI service right now.")
                    restartListeningDelayed(800L)
                }
            }
        }
    }

    fun speakReply(message: String) {
        if (isTtsReady) {
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "klash_reply")
        }
    }

    private fun restartListeningDelayed(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (!isProcessingCommand) {
                beginListeningSession()
            }
        }, delayMs)
    }

    override fun onDestroy() {
        isListeningActive = false
        isProcessingCommand = false
        mainHandler.removeCallbacksAndMessages(null)
        speechRecognizer?.destroy()
        speechRecognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        networkExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "KLASH AI Background Listener",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "klash_ai_channel"
    }
}
