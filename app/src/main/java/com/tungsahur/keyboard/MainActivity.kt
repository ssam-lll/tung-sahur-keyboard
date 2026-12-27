package com.tungsahur.keyboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.tungsahur.keyboard.audio.TungSoundEngine
import com.tungsahur.keyboard.data.TungPrefs
import com.tungsahur.keyboard.databinding.ActivityMainBinding
import java.io.File
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: TungPrefs
    private lateinit var soundEngine: TungSoundEngine

    private var isSyncingUi = false

    private val audioPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importCustomAudio(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applySystemBarInsets()

        prefs = TungPrefs(this)
        soundEngine = TungSoundEngine(this, prefs)

        setupListeners()
        syncUiFromPrefs()
        updateKeyboardSetupStatus()
    }

    override fun onResume() {
        super.onResume()
        syncUiFromPrefs()
        updateKeyboardSetupStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            updateKeyboardSetupStatus()
        }
    }

    override fun onDestroy() {
        soundEngine.release()
        super.onDestroy()
    }

    private fun applySystemBarInsets() {
        val baseLeft = binding.contentContainer.paddingLeft
        val baseTop = binding.contentContainer.paddingTop
        val baseRight = binding.contentContainer.paddingRight
        val baseBottom = binding.contentContainer.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootScroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.contentContainer.setPadding(
                baseLeft + bars.left,
                baseTop + bars.top,
                baseRight + bars.right,
                baseBottom + bars.bottom
            )
            insets
        }
    }

    private fun setupListeners() {
        binding.ivMascot.setOnClickListener {
            animateMascotHit(strong = false)
            soundEngine.testCurrentSound()
        }

        binding.btnEnableKeyboard.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(
                    this,
                    "No se pudieron abrir los ajustes de teclado",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        binding.btnSelectKeyboard.setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }

        binding.rgSoundMode.setOnCheckedChangeListener { _, checkedId ->
            if (isSyncingUi) return@setOnCheckedChangeListener
            val mode = when (checkedId) {
                R.id.rbClassic -> TungPrefs.SoundMode.CLASSIC
                R.id.rbDeep -> TungPrefs.SoundMode.DEEP
                R.id.rbCombo -> TungPrefs.SoundMode.COMBO
                R.id.rbCustom -> TungPrefs.SoundMode.CUSTOM
                else -> return@setOnCheckedChangeListener
            }

            if (mode == TungPrefs.SoundMode.CUSTOM && !hasValidCustomAudio()) {
                Toast.makeText(
                    this,
                    "Primero importa un audio MP3 o WAV 🎵",
                    Toast.LENGTH_SHORT
                ).show()
            }

            prefs.soundMode = mode
            soundEngine.testCurrentSound()
            animateMascotHit(strong = mode == TungPrefs.SoundMode.COMBO)
        }

        binding.btnImportAudio.setOnClickListener {
            audioPickerLauncher.launch(arrayOf("audio/*"))
        }

        binding.btnTestSound.setOnClickListener {
            animateMascotHit(strong = false)
            soundEngine.testCurrentSound()
        }

        binding.btnTestCombo.setOnClickListener {
            animateMascotHit(strong = true)
            soundEngine.playComboBurst()
        }

        binding.sliderVolume.addOnChangeListener { _, value, fromUser ->
            val percent = value.roundToInt().coerceIn(0, 100)
            binding.tvVolumeValue.text = "$percent%"
            if (fromUser && !isSyncingUi) {
                prefs.volume = percent / 100f
                if (percent > 0 && prefs.isMuted) {
                    prefs.isMuted = false
                }
            }
        }

        binding.switchPitchVariation.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingUi) {
                prefs.pitchVariation = isChecked
            }
        }

        binding.switchComboEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingUi) {
                prefs.comboEnabled = isChecked
            }
        }

        binding.switchHaptic.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingUi) {
                prefs.hapticEnabled = isChecked
            }
        }

        binding.switchVisualEffects.setOnCheckedChangeListener { _, isChecked ->
            if (!isSyncingUi) {
                prefs.visualEffectsEnabled = isChecked
            }
        }
    }

    private fun syncUiFromPrefs() {
        isSyncingUi = true
        try {
            val radioId = when (prefs.soundMode) {
                TungPrefs.SoundMode.CLASSIC -> R.id.rbClassic
                TungPrefs.SoundMode.DEEP -> R.id.rbDeep
                TungPrefs.SoundMode.COMBO -> R.id.rbCombo
                TungPrefs.SoundMode.CUSTOM -> R.id.rbCustom
            }
            if (binding.rgSoundMode.checkedRadioButtonId != radioId) {
                binding.rgSoundMode.check(radioId)
            }

            val customName = prefs.customAudioName
            binding.tvCustomAudioName.text = if (hasValidCustomAudio() && !customName.isNullOrBlank()) {
                "🎵 Archivo importado: $customName"
            } else {
                "Ningún audio personalizado importado"
            }

            val volumePercent = (prefs.volume.coerceIn(0f, 1f) * 100f).roundToInt()
            binding.sliderVolume.value = volumePercent.toFloat()
            binding.tvVolumeValue.text = "$volumePercent%"

            binding.switchPitchVariation.isChecked = prefs.pitchVariation
            binding.switchComboEnabled.isChecked = prefs.comboEnabled
            binding.switchHaptic.isChecked = prefs.hapticEnabled
            binding.switchVisualEffects.isChecked = prefs.visualEffectsEnabled
        } finally {
            isSyncingUi = false
        }
    }

    private fun updateKeyboardSetupStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val isEnabled = imm?.enabledInputMethodList?.any { it.packageName == packageName } == true

        val defaultIme = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ).orEmpty()
        val isSelected = defaultIme.startsWith("$packageName/") || defaultIme.contains(packageName)

        binding.tvStep1Status.text = if (isEnabled) {
            "✅ Paso 1: Teclado activado en Ajustes"
        } else {
            "⚠️ Paso 1: Activa \"Tung Tung Tung Sahur\" en Ajustes"
        }

        binding.tvStep2Status.text = if (isSelected) {
            "✅ Paso 2: Teclado seleccionado y listo para sonar"
        } else {
            "⚠️ Paso 2: Selecciona el teclado para empezar a usarlo"
        }
    }

    private fun importCustomAudio(uri: Uri) {
        try {
            val displayName = resolveDisplayName(uri)
            val extension = resolveFileExtension(uri, displayName)

            filesDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("custom_tung_sound.")) {
                    file.delete()
                }
            }

            val destFile = File(filesDir, "custom_tung_sound.$extension")
            val copied = contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false

            if (!copied || destFile.length() == 0L) {
                Toast.makeText(
                    this,
                    "No se pudo leer el archivo de audio",
                    Toast.LENGTH_SHORT
                ).show()
                return
            }

            prefs.customAudioPath = destFile.absolutePath
            prefs.customAudioName = displayName
            prefs.soundMode = TungPrefs.SoundMode.CUSTOM
            soundEngine.reloadCustomSound()

            syncUiFromPrefs()
            animateMascotHit(strong = false)
            soundEngine.testCurrentSound()

            Toast.makeText(
                this,
                "✅ Audio importado: $displayName",
                Toast.LENGTH_SHORT
            ).show()
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Error al importar audio: ${e.localizedMessage ?: "formato no soportado"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) {
                    val name = cursor.getString(index)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "audio_personalizado.mp3"
    }

    private fun resolveFileExtension(uri: Uri, displayName: String): String {
        val fromName = displayName.substringAfterLast('.', "")
            .lowercase()
            .filter { it.isLetterOrDigit() }
        if (fromName.isNotEmpty() && fromName.length <= 6) {
            return fromName
        }
        val mime = contentResolver.getType(uri)
        val fromMime = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            ?.lowercase()
            ?.filter { it.isLetterOrDigit() }
        if (!fromMime.isNullOrEmpty() && fromMime.length <= 6) {
            return fromMime
        }
        return "mp3"
    }

    private fun hasValidCustomAudio(): Boolean {
        val path = prefs.customAudioPath ?: return false
        return File(path).exists()
    }

    private fun animateMascotHit(strong: Boolean) {
        val scale = if (strong) 1.2f else 1.12f
        val rotation = if (strong) 10f else 6f
        binding.ivMascot.animate().cancel()
        binding.ivMascot.animate()
            .scaleX(scale)
            .scaleY(scale)
            .rotation(rotation)
            .setDuration(75L)
            .withEndAction {
                binding.ivMascot.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .rotation(0f)
                    .setDuration(110L)
                    .start()
            }
            .start()
    }
}
