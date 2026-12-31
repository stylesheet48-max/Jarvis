package com.jarvis.assistant.ui.settings

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.jarvis.assistant.JarvisApp
import com.jarvis.assistant.R
import com.jarvis.assistant.data.model.GeminiConstants
import com.jarvis.assistant.databinding.FragmentSettingsBinding
import com.jarvis.assistant.ui.memory.MemoryActivity
import com.jarvis.assistant.ui.permission.PermissionActivity
import com.jarvis.assistant.ui.voice.VoiceEnrollmentActivity
import com.jarvis.assistant.vision.ScreenCaptureManager
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val preferences by lazy { JarvisApp.instance.preferences }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)

        loadUserData()
        setupClickListeners()
        observeCaptureFps()
    }

    private fun observeCaptureFps() {
        val captureManager = ScreenCaptureManager.getInstance()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                captureManager.measuredCaptureFps.collect { liveFps ->
                    if (_binding == null) return@collect
                    updateCaptureFpsLabel(liveFps)
                }
            }
        }
    }

    private fun updateCaptureFpsLabel(liveFps: Float = ScreenCaptureManager.getInstance().measuredCaptureFps.value) {
        val target = preferences.targetCaptureFps
        binding.tvCaptureFpsValue.text = if (ScreenCaptureManager.getInstance().isScreenShareActive() && liveFps > 0f) {
            "$target FPS target • Live: ${"%.1f".format(liveFps)} FPS"
        } else {
            "$target FPS target • Change-driven upload"
        }
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.root.visibility = View.VISIBLE
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
            loadUserData()
        } else if (hidden && _binding != null) {
            binding.root.visibility = View.GONE
        }
    }

    private fun loadUserData() {
        val userName = preferences.userName.ifBlank { "Mahesh" }
        binding.tvProfileName.text = userName
        binding.tvProfileSubtitle.text = "JARVIS OPERATOR • PRIMARY USER"

        // Owner Voice Profile Status
        val hasVoiceProfile = preferences.hasOwnerVoiceProfile()
        if (hasVoiceProfile) {
            binding.tvOwnerVoiceBadge.text = "ACTIVE"
            binding.tvOwnerVoiceBadge.setTextColor(Color.parseColor("#10B981"))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.tvOwnerVoiceSubtitle.text = "Voice Profile Active • Only you can speak"

            binding.tvProfileVoiceStatus.text = "VOICE ENROLLED"
            binding.tvProfileVoiceStatus.setTextColor(Color.parseColor("#10B981"))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_jarvis_status_badge_green)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_verified_badge)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#10B981"))
        } else {
            binding.tvOwnerVoiceBadge.text = "SETUP"
            binding.tvOwnerVoiceBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.tvOwnerVoiceBadge.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.tvOwnerVoiceSubtitle.text = "Not enrolled • Tap to record voice profile"

            binding.tvProfileVoiceStatus.text = "ENROLL VOICE"
            binding.tvProfileVoiceStatus.setTextColor(ContextCompat.getColor(requireContext(), R.color.accent_sapphire))
            binding.chipProfileVoiceStatus.setBackgroundResource(R.drawable.bg_jarvis_status_badge)
            binding.ivProfileVoiceBadgeIcon.setImageResource(R.drawable.ic_settings_owner_voice)
            binding.ivProfileVoiceBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), R.color.accent_sapphire)
            )
        }

        // Language
        binding.tvCurrentLanguage.text = preferences.language

        // Persona & Voice
        val currentPersona = preferences.personality
        val currentVoice = preferences.voice
        binding.tvCurrentPersona.text = "$currentPersona • Voice: $currentVoice"
        binding.tvProfilePersonaChip.text = currentPersona.uppercase()

        // Silent Execution Mode (avoid firing listener Toast while syncing UI state)
        binding.switchSilentMode.setOnCheckedChangeListener(null)
        binding.switchSilentMode.isChecked = preferences.isSilentExecutionMode
        binding.switchSilentMode.setOnCheckedChangeListener { _, isChecked ->
            preferences.isSilentExecutionMode = isChecked
            val msg = if (isChecked) "Silent Execution Mode Enabled" else "Silent Execution Mode Disabled"
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        // Model
        val autoMode = preferences.isAutoModelMode
        val activeModelDisplay = (if (autoMode) preferences.lastWorkingModel else preferences.aiModel).removePrefix("models/")
        binding.tvCurrentModel.text = if (autoMode) {
            "Auto • $activeModelDisplay"
        } else {
            "$activeModelDisplay • Manual"
        }

        // Performance & Screen Control
        binding.switchAutoModelMode.setOnCheckedChangeListener(null)
        binding.switchAutoModelMode.isChecked = autoMode
        binding.tvAutoModelStatus.text = if (autoMode) {
            "Active: $activeModelDisplay (auto-fallback enabled)"
        } else {
            "Manual model lock • Fallback disabled"
        }
        binding.switchAutoModelMode.setOnCheckedChangeListener { _, isChecked ->
            preferences.isAutoModelMode = isChecked
            val shown = (if (isChecked) preferences.lastWorkingModel else preferences.aiModel).removePrefix("models/")
            binding.tvAutoModelStatus.text = if (isChecked) {
                "Active: $shown (auto-fallback enabled)"
            } else {
                "Manual model lock • Fallback disabled"
            }
            binding.tvCurrentModel.text = if (isChecked) "Auto • $shown" else "$shown • Manual"
            Toast.makeText(
                requireContext(),
                if (isChecked) "Auto Model Fallback enabled" else "Manual model mode enabled",
                Toast.LENGTH_SHORT
            ).show()
        }

        updateCaptureFpsLabel()

        binding.switchVisualGuidanceOverlay.setOnCheckedChangeListener(null)
        binding.switchVisualGuidanceOverlay.isChecked = preferences.isVisualGuidanceOverlayEnabled
        binding.switchVisualGuidanceOverlay.setOnCheckedChangeListener { _, isChecked ->
            preferences.isVisualGuidanceOverlayEnabled = isChecked
            Toast.makeText(
                requireContext(),
                if (isChecked) "Visual pointer & ink overlay enabled" else "Visual pointer & ink overlay hidden",
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.tvSessionTimeoutValue.text = "${preferences.sessionTimeoutMinutes} minutes max live session"

        // Theme
        binding.tvCurrentTheme.text = when (preferences.appTheme) {
            "dark" -> "Dark Theme"
            "red" -> "Red Theme"
            "sunset" -> "Sunset Theme"
            "custom" -> "Custom (${preferences.customThemeColor})"
            else -> "Light Theme"
        }
    }

    private fun setupClickListeners() {
        // Profile Card -> Change Name
        binding.cardProfile.setOnClickListener {
            showEditNameDialog()
        }

        // Voice Status Chip on Profile Card -> Opens Voice Enrollment
        binding.chipProfileVoiceStatus.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        // Section 1: AI & Voice Intelligence
        binding.rowOwnerVoice.setOnClickListener {
            startActivity(Intent(requireContext(), VoiceEnrollmentActivity::class.java))
        }

        binding.rowLanguage.setOnClickListener {
            showLanguageDialog()
        }

        binding.rowPersonaVoice.setOnClickListener {
            startActivity(Intent(requireContext(), PersonaActivity::class.java))
        }

        // Section 2B: Performance & Screen Control
        binding.rowCaptureFps.setOnClickListener {
            showCaptureFpsDialog()
        }

        binding.rowSessionTimeout.setOnClickListener {
            showSessionTimeoutDialog()
        }

        binding.rowShortcutsInfo.setOnClickListener {
            showShortcutsInfoDialog()
        }

        // Section 2: System & Intelligence Data
        binding.rowApiConnection.setOnClickListener {
            startActivity(Intent(requireContext(), ApiConnectionActivity::class.java))
        }

        binding.rowMemory.setOnClickListener {
            startActivity(Intent(requireContext(), MemoryActivity::class.java))
        }

        binding.rowPermissions.setOnClickListener {
            startActivity(Intent(requireContext(), PermissionActivity::class.java))
        }

        binding.rowOverlayAvatars.setOnClickListener {
            startActivity(Intent(requireContext(), OverlayAvatarActivity::class.java))
        }

        binding.rowApplications.setOnClickListener {
            startActivity(Intent(requireContext(), HandsFreeActivity::class.java))
        }

        // Section 3: Appearance & Security
        binding.rowAppTheme.setOnClickListener {
            ThemeSelectionBottomSheet.newInstance().show(childFragmentManager, ThemeSelectionBottomSheet.TAG)
        }

        binding.rowPrivacyPolicy.setOnClickListener {
            startActivity(Intent(requireContext(), PrivacyShieldActivity::class.java))
        }

        binding.rowAppIdentity.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("JARVIS App Identity")
                .setMessage(com.jarvis.assistant.security.AppIdentityVerifier.report(requireContext()))
                .setPositiveButton("Close", null)
                .show()
        }

        // Social Media Community Buttons
        binding.btnSocialTelegram.setOnClickListener {
            openUrl("https://t.me/+sYana61LvHdmZmE1")
        }

        binding.btnSocialInstagram.setOnClickListener {
            openUrl("https://instagram.com/_mahesh_356")
        }

        binding.btnSocialYoutube.setOnClickListener {
            openUrl("https://youtube.com/@TechGptX")
        }

        binding.tvFooterCredit.setOnClickListener {
            openUrl("https://t.me/+sYana61LvHdmZmE1")
        }
    }

    private fun showCaptureFpsDialog() {
        val fpsOptions = intArrayOf(1, 5, 15, 30)
        val labels = arrayOf(
            "1 FPS (Lowest battery)",
            "5 FPS (Balanced)",
            "15 FPS (Recommended • Fast)",
            "30 FPS (Maximum local smoothness)"
        )
        val currentIndex = fpsOptions.indexOf(preferences.targetCaptureFps).let { if (it >= 0) it else 2 }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Local Screen Capture FPS")
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                val selected = fpsOptions[which]
                preferences.targetCaptureFps = selected
                ScreenCaptureManager.getInstance().setTargetCaptureFps(selected)
                updateCaptureFpsLabel()
                Toast.makeText(requireContext(), "Local capture set to $selected FPS", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSessionTimeoutDialog() {
        val minuteOptions = intArrayOf(10, 30, 60, 120)
        val labels = arrayOf("10 minutes", "30 minutes", "60 minutes (Default)", "120 minutes")
        val currentIndex = minuteOptions.indexOf(preferences.sessionTimeoutMinutes).let { if (it >= 0) it else 2 }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Session Time Limit")
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                val selected = minuteOptions[which]
                preferences.sessionTimeoutMinutes = selected
                binding.tvSessionTimeoutValue.text = "$selected minutes max live session"
                Toast.makeText(requireContext(), "Session limit set to $selected minutes", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showShortcutsInfoDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Quick Tile & Home Widget")
            .setMessage(
                "• Quick Settings Tile: Pull down your notification shade, tap Edit (pencil), and drag the 'JARVIS' tile into your active tiles.\n\n" +
                "• 1×1 Home Widget: Long-press your home screen → Widgets → JARVIS → add the Start/Stop widget for one-tap control."
            )
            .setPositiveButton("Got It", null)
            .show()
    }

    private fun showLanguageDialog() {
        val languages = GeminiConstants.SUPPORTED_LANGUAGES.toTypedArray()
        val currentIndex = languages.indexOfFirst { it.equals(preferences.language, ignoreCase = true) }.let { if (it >= 0) it else 0 }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Select Conversation Language")
            .setSingleChoiceItems(languages, currentIndex) { dialog, which ->
                val chosen = languages[which]
                preferences.language = chosen
                binding.tvCurrentLanguage.text = chosen
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showWakeWordDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Wake Words & Sensitivity")
            .setMessage("• Wake Words: 'Jarvis', 'Hey Jarvis'\n• Acoustic Trigger: Double Clap detection\n• Standby Mode: Low-power local Vosk offline engine\n\nWhen standby listening is active, Jarvis awakens instantly upon hearing your voice.")
            .setPositiveButton("Got It", null)
            .show()
    }

    private fun showAppAutomationDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Autonomous App Automation")
            .setMessage("Jarvis is integrated with your device capabilities:\n\n• WhatsApp: Hands-free messaging & calls\n• YouTube: Search and playback automation\n• Phone Controls: Flashlight, Volume, Brightness, Bluetooth\n• Apps & Tools: Launch, search, and manage apps via voice")
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showEditNameDialog() {
        val input = EditText(requireContext()).apply {
            setText(preferences.userName.ifBlank { "Mahesh" })
            setSelection(text.length)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Operator Name")
            .setMessage("Enter the name Jarvis should use to address you:")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotBlank()) {
                    preferences.userName = newName
                    loadUserData()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "Unable to open link", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
