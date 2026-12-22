package com.auraai.oled

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.*

class BlockerAccessibilityService : AccessibilityService(), TextToSpeech.OnInitListener {

    companion object {
        var instance: BlockerAccessibilityService? = null
        var pendingMode: String = ""
        var pendingTarget: String = ""
        var pendingText: String = ""
    }

    private val defaultBlocked = listOf(
        "pornhub", "xvideos", "xnxx", "xhamster", "redtube", "youporn",
        "brazzers", "onlyfans", "chaturbate", "stripchat", "hentai",
        "porn", "xxx", "nsfw", "sexvideo", "adultvideo", "desisex"
    )
    private var lastTrigger = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var windowManager: WindowManager? = null
    private var floatingBubble: TextView? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        tts = TextToSpeech(this, this)
        showFloatingBubble()
    }

    @Suppress("DEPRECATION")
    private fun vibrateTick() {
        val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        vib.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    fun showFloatingBubble() {
        if (floatingBubble != null || !Settings.canDrawOverlays(this)) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val bubble = TextView(this).apply {
            text = "AI"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            background = makeBubbleDrawable(false)
            elevation = 16f
        }

        val density = resources.displayMetrics.density
        val size = (56 * density).toInt()
        val screenWidth = resources.displayMetrics.widthPixels

        val params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 450
        }

        val gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                vibrateTick()
                startBubbleVoice()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                vibrateTick()
                performGlobalAction(GLOBAL_ACTION_HOME)
                Toast.makeText(this@BlockerAccessibilityService, "Home Screen", Toast.LENGTH_SHORT).show()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                vibrateTick()
                hideFloatingBubble()
                Toast.makeText(
                    this@BlockerAccessibilityService,
                    "Bubble Hidden (Aura AI app kholsho etle pacho aavshe)",
                    Toast.LENGTH_LONG
                ).show()
            }
        })

        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f

        bubble.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX + (event.rawX - touchX).toInt()
                    params.y = initY + (event.rawY - touchY).toInt()
                    windowManager?.updateViewLayout(bubble, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    params.x = if (params.x + size / 2 < screenWidth / 2) 16 else (screenWidth - size - 16)
                    windowManager?.updateViewLayout(bubble, params)
                    true
                }
                else -> true
            }
        }

        windowManager?.addView(bubble, params)
        floatingBubble = bubble
    }

    fun hideFloatingBubble() {
        floatingBubble?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
        floatingBubble = null
    }

    private fun makeBubbleDrawable(listening: Boolean): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (listening) intArrayOf(0xFFFF375F.toInt(), 0xFFFF9F0A.toInt())
            else intArrayOf(0xFF0A84FF.toInt(), 0xFF7D3CFF.toInt())
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(3, 0x99FFFFFF.toInt())
        }
    }

    private fun startBubbleVoice() {
        val prefs = getSharedPreferences("AuraOLED", Context.MODE_PRIVATE)
        val key = prefs.getString("key", "") ?: ""
        val lang = prefs.getString("lang", "hi-IN") ?: "hi-IN"
        if (key.isBlank()) {
            Toast.makeText(this, "Aura AI app ma API Key set karo", Toast.LENGTH_SHORT).show()
            return
        }

        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
        }

        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                floatingBubble?.background = makeBubbleDrawable(true)
                floatingBubble?.text = "..."
            }
            override fun onResults(results: Bundle?) {
                floatingBubble?.background = makeBubbleDrawable(false)
                floatingBubble?.text = "AI"
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                if (spoken.isNotEmpty()) {
                    Toast.makeText(this@BlockerAccessibilityService, "You: $spoken", Toast.LENGTH_SHORT).show()
                    processVoiceCommand(spoken, key, lang)
                }
            }
            override fun onError(error: Int) {
                floatingBubble?.background = makeBubbleDrawable(false)
                floatingBubble?.text = "AI"
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        speechRecognizer?.startListening(intent)
    }

    fun processVoiceCommand(msg: String, key: String, lang: String, onTextReply: ((String) -> Unit)? = null) {
        val langRule = when (lang) {
            "gu-IN" -> "Reply in warm, natural Gujarati."
            "en-IN" -> "Reply in warm, natural English."
            else -> "Reply in warm, natural Hindi."
        }
        scope.launch {
            val rawReply = withContext(Dispatchers.IO) {
                try {
                    val host = listOf("generativelanguage", "googleapis", "com").joinToString(".")
                    val apiUrl = "https://$host/v1beta/models/gemini-2.5-flash:generateContent?key=$key"
                    val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                    }
                    val sys = """
                        You are Aura AI, an autonomous phone controller AND a calm 24x7 life mentor.
                        Output ONLY ONE single line in these exact formats if it is a phone task:
                        1. SETTING|setting_type (wifi, bluetooth, display, sound, battery, storage, apps, location, data, security, accessibility, about, main)
                        2. WHATSAPP|contact_name_or_phone|message_text
                        3. TERMUX|shell_or_ai_command
                        4. SEARCH|app_name|query
                        5. Otherwise, reply warmly as a 24x7 life mentor in 2 sentences. $langRule
                    """.trimIndent()
                    val body = JSONObject().put("contents", JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", "$sys\nUser: $msg")))
                    ))
                    OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
                    val res = JSONObject(conn.inputStream.bufferedReader().readText())
                    res.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                        .getJSONArray("parts").getJSONObject(0).getString("text").trim()
                } catch (e: Exception) {
                    "Error: API Key athva internet check karo."
                }
            }

            when {
                rawReply.startsWith("SETTING|") -> {
                    val type = rawReply.substringAfter("SETTING|").trim()
                    val info = "Settings ($type) open karu chhu"
                    onTextReply?.invoke(info)
                    speakOut(info, lang)
                    openPhoneSetting(type)
                }
                rawReply.startsWith("WHATSAPP|") -> {
                    val p = rawReply.split("|")
                    val target = p.getOrNull(1)?.trim() ?: ""
                    val text = p.getOrNull(2)?.trim() ?: ""
                    val info = "WhatsApp par $target ne message moklu chhu"
                    onTextReply?.invoke(info)
                    speakOut(info, lang)
                    sendWhatsAppMessage(target, text)
                }
                rawReply.startsWith("TERMUX|") -> {
                    val cmd = rawReply.substringAfter("TERMUX|").trim()
                    val info = "Termux open karu chhu"
                    onTextReply?.invoke(info)
                    speakOut(info, lang)
                    openTermuxAndCode(cmd)
                }
                rawReply.startsWith("SEARCH|") -> {
                    val p = rawReply.split("|")
                    val app = p.getOrNull(1)?.trim() ?: ""
                    val q = p.getOrNull(2)?.trim() ?: ""
                    val info = if (q.isNotEmpty()) "Opening $app & searching $q" else "Opening $app"
                    onTextReply?.invoke(info)
                    speakOut(info, lang)
                    openAppAndSearch(app, q)
                }
                else -> {
                    onTextReply?.invoke(rawReply)
                    Toast.makeText(this@BlockerAccessibilityService, rawReply, Toast.LENGTH_LONG).show()
                    speakOut(rawReply, lang)
                }
            }
        }
    }

    private fun speakOut(text: String, lang: String) {
        tts?.language = Locale.forLanguageTag(lang)
        tts?.speak(text.replace("*", ""), TextToSpeech.QUEUE_FLUSH, null, "OLED_TTS")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val root = rootInActiveWindow ?: return

        if (hasAdultKeyword(root)) {
            val now = System.currentTimeMillis()
            if (now - lastTrigger > 2000) {
                lastTrigger = now
                val prefs = getSharedPreferences("AuraOLED", Context.MODE_PRIVATE)
                val count = prefs.getInt("blocked_count", 0) + 1
                prefs.edit().putInt("blocked_count", count).apply()

                performGlobalAction(GLOBAL_ACTION_BACK)
                performGlobalAction(GLOBAL_ACTION_HOME)
                Toast.makeText(this, "Aura Shield: Protected! ($count blocked)", Toast.LENGTH_SHORT).show()
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("BLOCKED", true)
                })
            }
            return
        }

        when (pendingMode) {
            "SEARCH" -> {
                if (typeInEditable(root, pendingText, pressEnter = true)) pendingMode = ""
                else clickByDescOrId(root, "search")
            }
            "TERMUX" -> {
                if (typeInEditable(root, pendingText, pressEnter = true)) pendingMode = ""
            }
            "WHATSAPP" -> {
                if (typeInEditable(root, pendingText, pressEnter = false)) {
                    handler.postDelayed({
                        rootInActiveWindow?.let { r -> clickByDescOrId(r, "send") }
                    }, 500)
                    pendingMode = ""
                }
            }
        }
    }

    fun openPhoneSetting(settingType: String) {
        val action = when {
            settingType.contains("wifi", true) || settingType.contains("wi-fi", true) -> Settings.ACTION_WIFI_SETTINGS
            settingType.contains("bluetooth", true) -> Settings.ACTION_BLUETOOTH_SETTINGS
            settingType.contains("display", true) || settingType.contains("brightness", true) -> Settings.ACTION_DISPLAY_SETTINGS
            settingType.contains("sound", true) || settingType.contains("volume", true) -> Settings.ACTION_SOUND_SETTINGS
            settingType.contains("battery", true) -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            settingType.contains("storage", true) -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            settingType.contains("app", true) -> Settings.ACTION_APPLICATION_SETTINGS
            settingType.contains("location", true) || settingType.contains("gps", true) -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            settingType.contains("data", true) || settingType.contains("network", true) -> Settings.ACTION_DATA_ROAMING_SETTINGS
            settingType.contains("security", true) || settingType.contains("lock", true) -> Settings.ACTION_SECURITY_SETTINGS
            settingType.contains("accessibility", true) -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            settingType.contains("about", true) -> Settings.ACTION_DEVICE_INFO_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        startActivity(Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }

    fun openAppAndSearch(appName: String, searchQuery: String) {
        if (appName.contains("setting", true)) {
            openPhoneSetting(searchQuery)
            return
        }
        val pkg = resolvePackage(appName) ?: run {
            Toast.makeText(this, "$appName app mali nahi", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return

        if (searchQuery.isNotBlank()) {
            pendingMode = "SEARCH"
            pendingText = searchQuery
            handler.postDelayed({
                rootInActiveWindow?.let { r1 ->
                    clickByDescOrId(r1, "search")
                    handler.postDelayed({
                        rootInActiveWindow?.let { r2 ->
                            if (typeInEditable(r2, searchQuery, true)) pendingMode = ""
                        }
                    }, 900)
                }
            }, 2200)
        }
        startActivity(intent)
    }

    fun sendWhatsAppMessage(contactOrPhone: String, message: String) {
        pendingMode = "WHATSAPP"
        pendingTarget = contactOrPhone
        pendingText = message

        val digits = contactOrPhone.filter { it.isDigit() }
        if (digits.length >= 10) {
            val phone = if (digits.length == 10) "91$digits" else digits
            val waHost = listOf("api", "whatsapp", "com").joinToString(".")
            val waUrl = "https://$waHost/send?phone=$phone&text=${Uri.encode(message)}"
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(waUrl)).apply {
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } else {
            val intent = packageManager.getLaunchIntentForPackage("com.whatsapp")?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return
            startActivity(intent)
            handler.postDelayed({
                rootInActiveWindow?.let { r1 ->
                    clickByDescOrId(r1, "search")
                    handler.postDelayed({
                        rootInActiveWindow?.let { r2 ->
                            typeInEditable(r2, contactOrPhone, false)
                            handler.postDelayed({
                                rootInActiveWindow?.let { r3 -> clickNodeByText(r3, contactOrPhone) }
                            }, 1200)
                        }
                    }, 800)
                }
            }, 2000)
        }
    }

    fun openTermuxAndCode(commandText: String) {
        val intent = packageManager.getLaunchIntentForPackage("com.termux")?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: run {
            Toast.makeText(this, "Termux install nathi", Toast.LENGTH_SHORT).show()
            return
        }
        if (commandText.isNotBlank()) {
            pendingMode = "TERMUX"
            pendingText = commandText
            handler.postDelayed({
                rootInActiveWindow?.let { r ->
                    if (typeInEditable(r, commandText, true)) pendingMode = ""
                }
            }, 2500)
        }
        startActivity(intent)
    }

    private fun resolvePackage(appName: String): String? {
        val clean = appName.trim().lowercase()
        val shortcuts = mapOf(
            "youtube" to "com.google.android.youtube",
            "chrome" to "com.android.chrome",
            "whatsapp" to "com.whatsapp",
            "instagram" to "com.instagram.android",
            "facebook" to "com.facebook.katana",
            "telegram" to "org.telegram.messenger",
            "termux" to "com.termux",
            "play store" to "com.android.vending",
            "playstore" to "com.android.vending",
            "maps" to "com.google.android.apps.maps",
            "gmail" to "com.google.android.gm",
            "camera" to "com.oplus.camera",
            "gallery" to "com.coloros.gallery3d",
            "photos" to "com.google.android.apps.photos",
            "calculator" to "com.coloros.calculator",
            "clock" to "com.coloros.alarmclock",
            "files" to "com.coloros.filemanager"
        )
        shortcuts.entries.firstOrNull { clean.contains(it.key) }?.let { match ->
            if (packageManager.getLaunchIntentForPackage(match.value) != null) return match.value
        }
        val pm = packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        for (info in pm.queryIntentActivities(mainIntent, 0)) {
            val label = info.loadLabel(pm).toString().lowercase()
            if (label == clean || label.contains(clean) || clean.contains(label)) {
                return info.activityInfo.packageName
            }
        }
        return null
    }

    private fun clickByDescOrId(node: AccessibilityNodeInfo?, keyword: String): Boolean {
        if (node == null) return false
        val desc = node.contentDescription?.toString()?.lowercase() ?: ""
        val id = node.viewIdResourceName?.lowercase() ?: ""
        if ((desc.contains(keyword) || id.contains(keyword)) && node.isClickable) {
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            return true
        }
        for (i in 0 until node.childCount) {
            if (clickByDescOrId(node.getChild(i), keyword)) return true
        }
        return false
    }

    private fun clickNodeByText(node: AccessibilityNodeInfo?, target: String): Boolean {
        if (node == null) return false
        val txt = node.text?.toString() ?: ""
        if (txt.contains(target, ignoreCase = true)) {
            var current: AccessibilityNodeInfo? = node
            while (current != null) {
                if (current.isClickable) {
                    current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return true
                }
                current = current.parent
            }
        }
        for (i in 0 until node.childCount) {
            if (clickNodeByText(node.getChild(i), target)) return true
        }
        return false
    }

    private fun typeInEditable(node: AccessibilityNodeInfo?, text: String, pressEnter: Boolean): Boolean {
        if (node == null) return false
        if (node.isEditable) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (pressEnter && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
            return true
        }
        for (i in 0 until node.childCount) {
            if (typeInEditable(node.getChild(i), text, pressEnter)) return true
        }
        return false
    }

    private fun hasAdultKeyword(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        val prefs = getSharedPreferences("AuraOLED", Context.MODE_PRIVATE)
        val customWords = prefs.getString("custom_words", "")
            ?.split(",")
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() } ?: emptyList()
        val allBlocked = defaultBlocked + customWords

        val t = node.text?.toString()?.lowercase() ?: ""
        val d = node.contentDescription?.toString()?.lowercase() ?: ""
        if (allBlocked.any { t.contains(it) || d.contains(it) }) return true
        for (i in 0 until node.childCount) {
            if (hasAdultKeyword(node.getChild(i))) return true
        }
        return false
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale.forLanguageTag("hi-IN")
    }

    override fun onInterrupt() {}
    override fun onDestroy() {
        hideFloatingBubble()
        speechRecognizer?.destroy()
        tts?.shutdown()
        scope.cancel()
        instance = null
        super.onDestroy()
    }
}
