package com.auraai.oled

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.TextUtils
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var tvIslandText: TextView
    private lateinit var dotStatus: View
    private lateinit var tvStreakCount: TextView
    private lateinit var tvBlockedCount: TextView
    private lateinit var btnToggleBlocker: Button
    private lateinit var btnVoiceOrb: FrameLayout
    private lateinit var viewOrbHalo: View
    private lateinit var tvOrbLabel: TextView
    private lateinit var tvMentorReply: TextView
    private lateinit var btnPanicMotivation: Button
    private lateinit var btnApiKey: TextView
    private lateinit var btnCustomBlock: TextView
    private lateinit var rgLanguage: RadioGroup

    private var speechRecognizer: SpeechRecognizer? = null
    private var currentDays = 1L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvIslandText = findViewById(R.id.tvIslandText)
        dotStatus = findViewById(R.id.dotStatus)
        tvStreakCount = findViewById(R.id.tvStreakCount)
        tvBlockedCount = findViewById(R.id.tvBlockedCount)
        btnToggleBlocker = findViewById(R.id.btnToggleBlocker)
        btnVoiceOrb = findViewById(R.id.btnVoiceOrb)
        viewOrbHalo = findViewById(R.id.viewOrbHalo)
        tvOrbLabel = findViewById(R.id.tvOrbLabel)
        tvMentorReply = findViewById(R.id.tvMentorReply)
        btnPanicMotivation = findViewById(R.id.btnPanicMotivation)
        btnApiKey = findViewById(R.id.btnApiKey)
        btnCustomBlock = findViewById(R.id.btnCustomBlock)
        rgLanguage = findViewById(R.id.rgLanguage)

        setupStreak()
        checkPermissions()
        startDualOrbAnimations()

        findViewById<TextView>(R.id.chipYoutube).setOnClickListener {
            hapticTap()
            BlockerAccessibilityService.instance?.openAppAndSearch("youtube", "") ?: askAccessibilityFirst()
        }
        findViewById<TextView>(R.id.chipWifi).setOnClickListener {
            hapticTap()
            BlockerAccessibilityService.instance?.openPhoneSetting("wifi") ?: askAccessibilityFirst()
        }
        findViewById<TextView>(R.id.chipTermux).setOnClickListener {
            hapticTap()
            BlockerAccessibilityService.instance?.openTermuxAndCode("") ?: askAccessibilityFirst()
        }
        findViewById<TextView>(R.id.chipSettings).setOnClickListener {
            hapticTap()
            BlockerAccessibilityService.instance?.openPhoneSetting("main") ?: askAccessibilityFirst()
        }

        rgLanguage.setOnCheckedChangeListener { _, _ ->
            hapticTap()
            getSharedPreferences("AuraOLED", Context.MODE_PRIVATE).edit().putString("lang", getLang()).apply()
        }

        btnApiKey.setOnClickListener {
            hapticTap()
            showApiKeyDialog()
        }

        btnCustomBlock.setOnClickListener {
            hapticTap()
            showCustomBlockDialog()
        }

        btnToggleBlocker.setOnClickListener {
            hapticTap()
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                Toast.makeText(this, "Floating Bubble mate 'Display over other apps' ON karo", Toast.LENGTH_LONG).show()
            } else {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                Toast.makeText(this, "Installed Apps ma 'Aura AI' ON karo", Toast.LENGTH_LONG).show()
            }
        }

        btnVoiceOrb.setOnClickListener {
            hapticTap()
            startVoiceListening()
        }

        btnPanicMotivation.setOnClickListener {
            hapticTap()
            val prompt = when (getLang()) {
                "gu-IN" -> "મને અત્યારે ખોટી આદત તરફ આકર્ષણ થઈ રહ્યું છે. મને 3 વાક્યોમાં મજબૂત પ્રેરણા આપો."
                "en-IN" -> "Give me a powerful 3-sentence motivational boost to stay disciplined right now."
                else -> "मुझे अभी भटकाव महसूस हो रहा है। मुझे 3 वाक्यों में मजबूत प्रेरणा दें।"
            }
            sendToService(prompt)
        }

        if (intent.getBooleanExtra("BLOCKED", false)) {
            tvMentorReply.text = "Aura Shield ने आपके लिए साइट ब्लॉक कर दी है। अपने लक्ष्य पर ध्यान केंद्रित रखें!"
        }
    }

    private fun hapticTap() {
        val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        vib.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun startDualOrbAnimations() {
        ObjectAnimator.ofPropertyValuesHolder(
            btnVoiceOrb,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1.0f, 1.06f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.0f, 1.06f)
        ).apply {
            duration = 1700
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }

        ObjectAnimator.ofPropertyValuesHolder(
            viewOrbHalo,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 0.94f, 1.12f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.94f, 1.12f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.35f, 0.95f)
        ).apply {
            duration = 2000
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }

    override fun onResume() {
        super.onResume()
        val prefs = getSharedPreferences("AuraOLED", Context.MODE_PRIVATE)
        val blockedCount = prefs.getInt("blocked_count", 0)
        tvBlockedCount.text = "$blockedCount Threats Blocked"

        val active = isAccessibilityEnabled()
        if (active) {
            dotStatus.setBackgroundColor(0xFF30D158.toInt())
            tvIslandText.text = "Aura Shield: Active  •  ${currentDays}d Streak"
            btnToggleBlocker.text = if (Settings.canDrawOverlays(this)) "Shield + Bubble ON" else "Enable Bubble"
            BlockerAccessibilityService.instance?.showFloatingBubble()
        } else {
            dotStatus.setBackgroundColor(0xFFFF453A.toInt())
            tvIslandText.text = "Aura Shield: Off  •  ${currentDays}d Streak"
            btnToggleBlocker.text = "Turn On Shield"
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val service = "$packageName/${BlockerAccessibilityService::class.java.canonicalName}"
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            if (splitter.next().equals(service, ignoreCase = true)) return true
        }
        return false
    }

    private fun setupStreak() {
        val prefs = getSharedPreferences("AuraOLED", Context.MODE_PRIVATE)
        var start = prefs.getLong("start", 0L)
        if (start == 0L) {
            start = System.currentTimeMillis()
            prefs.edit().putLong("start", start).apply()
        }
        currentDays = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - start) + 1
        tvStreakCount.text = "$currentDays Days"
    }

    private fun getLang(): String = when (rgLanguage.checkedRadioButtonId) {
        R.id.rbGujarati -> "gu-IN"
        R.id.rbEnglish -> "en-IN"
        else -> "hi-IN"
    }

    private fun startVoiceListening() {
        val key = getSharedPreferences("AuraOLED", Context.MODE_PRIVATE).getString("key", "") ?: ""
        if (key.isBlank()) {
            showApiKeyDialog()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            checkPermissions()
            return
        }

        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, getLang())
        }
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { tvOrbLabel.text = "Listening..." }
            override fun onResults(results: Bundle?) {
                tvOrbLabel.text = "Tap to Speak"
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                if (text.isNotEmpty()) {
                    tvMentorReply.text = "You: $text"
                    sendToService(text)
                }
            }
            override fun onError(error: Int) { tvOrbLabel.text = "Tap to Speak" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        speechRecognizer?.startListening(intent)
    }

    private fun sendToService(text: String) {
        val key = getSharedPreferences("AuraOLED", Context.MODE_PRIVATE).getString("key", "") ?: ""
        val service = BlockerAccessibilityService.instance
        if (service != null) {
            service.processVoiceCommand(text, key, getLang()) { reply ->
                tvMentorReply.text = reply
            }
        } else {
            askAccessibilityFirst()
        }
    }

    private fun askAccessibilityFirst() {
        Toast.makeText(this, "Pehla 'Turn On Shield' dabavine Accessibility ON karo", Toast.LENGTH_LONG).show()
    }

    private fun showApiKeyDialog() {
        val prefs = getSharedPreferences("AuraOLED", Context.MODE_PRIVATE)
        val input = EditText(this).apply {
            hint = "AIzaSy..."
            setText(prefs.getString("key", ""))
        }
        AlertDialog.Builder(this)
            .setTitle("Gemini API Key")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("key", input.text.toString().trim()).apply()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showCustomBlockDialog() {
        val prefs = getSharedPreferences("AuraOLED", Context.MODE_PRIVATE)
        val input = EditText(this).apply {
            hint = "e.g. instagram, reels, badsite.com"
            setText(prefs.getString("custom_words", ""))
        }
        AlertDialog.Builder(this)
            .setTitle("Custom Blocked Words / Sites")
            .setMessage("Comma (,) thi alag karine words lakho:")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("custom_words", input.text.toString().trim()).apply()
                Toast.makeText(this, "Block List Updated!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun checkPermissions() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        super.onDestroy()
    }
}
