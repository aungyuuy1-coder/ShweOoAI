package com.shweoo.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var tvChatHistory: TextView
    private lateinit var etMessage: EditText
    private lateinit var scrollView: ScrollView
    private var tts: TextToSpeech? = null
    private val client = OkHttpClient()

    private val geminiApiKey = ""

    private val speechLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            if (!matches.isNullOrEmpty()) {
                val spokenText = matches[0]
                etMessage.setText(spokenText)
                sendMessage(spokenText)
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            startVoiceInput()
        } else {
            Toast.makeText(this, "အသံဖမ်းရန် Microphone ခွင့်ပြုချက် လိုအပ်ပါသည်", Toast.LENGTH_SHORT).show()
        }
    }

    private val overlayLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
            startService(Intent(this, FloatingRobotService::class.java))
            Toast.makeText(this, "ရွှေအိုး Robot ကို ဖွင့်လိုက်ပါပြီ", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvChatHistory = findViewById(R.id.tvChatHistory)
        etMessage = findViewById(R.id.etMessage)
        scrollView = findViewById(R.id.scrollView)

        val btnSend = findViewById<Button>(R.id.btnSend)
        val btnMic = findViewById<Button>(R.id.btnMic)
        val btnFloating = findViewById<Button>(R.id.btnFloating)

        tts = TextToSpeech(this, this)

        btnSend.setOnClickListener {
            val text = etMessage.text.toString().trim()
            if (text.isNotEmpty()) {
                sendMessage(text)
                etMessage.text.clear()
            }
        }

        btnMic.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startVoiceInput()
            } else {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        btnFloating.setOnClickListener {
            checkAndStartFloatingRobot()
        }
    }

    private fun checkAndStartFloatingRobot() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "မျက်နှာပြင်ပေါ် Robot ပြသရန် ခွင့်ပြုချက် ဖွင့်ပေးပါ", Toast.LENGTH_LONG).show()
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            overlayLauncher.launch(intent)
        } else {
            startService(Intent(this, FloatingRobotService::class.java))
            Toast.makeText(this, "ရွှေအိုး Robot ကို ဖွင့်လိုက်ပါပြီ", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "my-MM")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "ရွှေအိုး AI ကို မြန်မာလို မေးမြန်းပါ...")
        }
        try {
            speechLauncher.launch(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "သင့်ဖုန်းတွင် Google Voice Typing ထည့်သွင်းထားရန် လိုအပ်ပါသည်", Toast.LENGTH_LONG).show()
        }
    }

    private fun sendMessage(userText: String) {
        appendChat("သင်: $userText\n\n")
        appendChat("ရွှေအိုး AI: စဉ်းစားနေပါသည်...\n\n")

        CoroutineScope(Dispatchers.IO).launch {
            val reply = fetchAiReply(userText)
            withContext(Dispatchers.Main) {
                val currentText = tvChatHistory.text.toString()
                tvChatHistory.text = currentText.replace("ရွှေအိုး AI: စဉ်းစားနေပါသည်...\n\n", "")
                appendChat("ရွှေအိုး AI: $reply\n\n")
                speakOut(reply)
            }
        }
    }

    private fun fetchAiReply(prompt: String): String {
        return try {
            val systemInstruction = "သင်သည် မြန်မာစကားပြော AI Assistant 'ရွှေအိုး' ဖြစ်သည်။ မေးခွန်းအားလုံးကို ယဉ်ကျေးချိုသာသော မြန်မာဘာသာစကားဖြင့်သာ တိုတိုတုတ်တုတ်နှင့် နားလည်လွယ်အောင် ပြန်ဖြေပေးပါ။ မေးခွန်း: "
            if (geminiApiKey.isNotEmpty()) {
                val url = "https://googleapis.com"
                val jsonBody = JSONObject().apply {
                    put("contents", JSONArray().put(JSONObject().apply {
                        put("parts", JSONArray().put(JSONObject().apply {
                            put("text", systemInstruction + prompt)
                        }))
                    }))
                }
                val request = Request.Builder()
                    .url(url)
                    .post(jsonBody.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                val response = client.newCall(request).execute()
                val resStr = response.body?.string() ?: ""
                val jsonRes = JSONObject(resStr)
                jsonRes.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
            } else {
                val encodedPrompt = URLEncoder.encode(systemInstruction + prompt, "UTF-8")
                val url = "https://pollinations.ai"
                val request = Request.Builder().url(url).build()
                val response = client.newCall(request).execute()
                response.body?.string() ?: "တောင်းပန်ပါတယ်၊ အဖြေရှာမတွေ့ပါခင်ဗျာ။"
            }
        } catch (e: Exception) {
            "အင်တာနက် ချိတ်ဆက်မှု စစ်ဆေးပေးပါခင်ဗျာ။ (${e.localizedMessage})"
        }
    }

    private fun appendChat(text: String) {
        tvChatHistory.append(text)
        scrollView.post {
            scrollView.fullScroll(View.FOCUS_DOWN)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("my", "MM"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale.US)
            }
        }
    }

    private fun speakOut(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "")
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
