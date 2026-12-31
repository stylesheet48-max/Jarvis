package com.jarvis.assistant.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.widget.ProgressBar
import androidx.lifecycle.lifecycleScope
import com.jarvis.assistant.BuildConfig
import com.jarvis.assistant.update.AppUpdateManager
import com.jarvis.assistant.databinding.FragmentUpdatesBinding

class UpdatesFragment : Fragment() {

    private var _binding: FragmentUpdatesBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentUpdatesBinding.inflate(inflater, container, false)
        renderFeatureUpdates()
        return binding.root
    }

    private data class FeatureNotice(val feature: String, val title: String, val details: String, val kind: String = "FEATURE")

    private fun renderFeatureUpdates() {
        val features = listOf(
            FeatureNotice("Vision & Touch", "Precision coordinate mapping & orientation guard", "Replaced hardcoded 1080×2408 coordinates with API 30+ WindowMetrics bounds, unified 768px capture scaling, added frame orientation validation, and smart 42dp snap-to-icon targeting."),
            FeatureNotice("Screen Capture", "15–30 FPS local capture engine", "Double-buffered reusable frames with 8×8 luminance change detection and priority post-action snapshots. Configurable in Settings → Performance & Screen Control."),
            FeatureNotice("AI Models", "Auto Model Fallback chain", "Automatically switches across gemini-3.1-flash-live-preview, gemini-3.8-live, gemini-live-1, and 2.5 native audio on rejection/429 with cooldown — configurable in API & Connection."),
            FeatureNotice("Typing & Control", "No-clipboard IME typing & drag state machine", "Android 13+ commitText typing avoids overwriting your clipboard; single-pointer held-drag gestures expire safely after 10 seconds."),
            FeatureNotice("Overlay & Shortcuts", "Visual pointer, ink overlay, Quick Tile & Widget", "Live tap pointer, highlight boxes, captions, configurable session time limit, Quick Settings shade tile, and 1×1 Home Screen Start/Stop widget."),
            FeatureNotice("Security", "Guardrails & hardened WebView", "Sensitive fields, PermissionController, and PackageInstaller stay blocked. Home & HUD WebViews now load assets via WebViewAssetLoader with file access disabled."),
            FeatureNotice("Agent tasks", "Verified actions and recovery", "JARVIS observes the current screen, checks action results, tracks progress, and stops safely when the UI is unclear."),
            FeatureNotice("Floating avatar", "Always-on or working-only display", "Choose an avatar, double-tap for compact task progress, drag it anywhere on screen, and choose a dock edge in Settings."),
            FeatureNotice("Task progress", "Four-step compact status", "The task HUD shows the goal, recent steps, a running indicator, completed checks, and a subdued dark progress line."),
            FeatureNotice("Silent execution", "Quiet task automation", "When enabled, task narration is muted while ordinary conversation stays audible."),
            FeatureNotice("WhatsApp", "Saved contact lookup", "Contact aliases are supported. Grant Contacts permission first; JARVIS will report a missing permission separately from a name mismatch."),
            FeatureNotice("Phone calls", "Permission-aware calling", "Normal calls require Contacts and Phone permissions. WhatsApp calls use WhatsApp and do not place a cellular call."),
            FeatureNotice("Google Flow / AI Studio", "Browser input diagnostics", "The captured Flow run could not verify the prompt input in Chrome. Some editor fields are not exposed to Accessibility; screen sharing must be active and have a fresh frame for visual targeting. The captured logs did not show a Google AI Studio page, so that failure still needs a fresh log capture.", "DIAGNOSTIC"),
            FeatureNotice("Instagram", "Bulk action safety", "Bulk tasks track list progress and require end-of-list evidence. The captured run repeatedly reached the action limit and did not establish completion; avoid treating an unverified result as done.", "DIAGNOSTIC"),
            FeatureNotice("Spotify", "Song search and playback checks", "Searches can inspect results and verify playback before reporting success; physical-device behavior still depends on the Spotify screen and account."),
            FeatureNotice("Permissions", "Per-feature access status", "The System Authorizations page lists microphone, location, notifications, overlay, Accessibility, contacts, phone, camera, Bluetooth, battery, and brightness access."),
            FeatureNotice("AI persona", "Operator profile preview", "Preview your selected assistant voice and the name it will use before activating the persona."),
            FeatureNotice("Appearance", "Sunset theme by default", "Fresh installs start with the sunset theme; you can still select other themes in Settings.")
        )
        val list = binding.updatesList
        list.removeAllViews()

        renderOtaUpdateCard(list)

        features.forEach { feature ->
            val card = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                background = androidx.core.content.ContextCompat.getDrawable(requireContext(), com.jarvis.assistant.R.drawable.bg_jarvis_card)
                setPadding(dp(18), dp(18), dp(18), dp(18))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(14)
                }
            }
            card.addView(TextView(requireContext()).apply {
                text = feature.feature.uppercase() + if (feature.kind == "DIAGNOSTIC") "  ·  DIAGNOSTIC" else ""
                textSize = 12f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(themeColor(com.jarvis.assistant.R.attr.themeAccent))
            })
            card.addView(TextView(requireContext()).apply {
                text = feature.title
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(themeColor(com.jarvis.assistant.R.attr.themeTextPrimary))
                setPadding(0, dp(8), 0, dp(5))
            })
            card.addView(TextView(requireContext()).apply {
                text = feature.details
                textSize = 13f
                setTextColor(themeColor(com.jarvis.assistant.R.attr.themeTextMuted))
                setLineSpacing(dp(2).toFloat(), 1f)
            })
            list.addView(card)
        }
    }

    private fun renderOtaUpdateCard(list: LinearLayout) {
        val ctx = requireContext()
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = androidx.core.content.ContextCompat.getDrawable(ctx, com.jarvis.assistant.R.drawable.bg_jarvis_card)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(18)
            }
        }

        val tvTag = TextView(ctx).apply {
            text = "DIRECT OTA UPDATE  ·  GITHUB CLOUD"
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(themeColor(com.jarvis.assistant.R.attr.themeAccent))
        }
        card.addView(tvTag)

        val tvTitle = TextView(ctx).apply {
            text = "Over-The-Air In-App Updates"
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(themeColor(com.jarvis.assistant.R.attr.themeTextPrimary))
            setPadding(0, dp(6), 0, dp(4))
        }
        card.addView(tvTitle)

        val tvVersion = TextView(ctx).apply {
            text = "Installed: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})\nRepository: @${AppUpdateManager.GITHUB_OWNER}/${AppUpdateManager.GITHUB_REPO}"
            textSize = 12f
            setTextColor(themeColor(com.jarvis.assistant.R.attr.themeTextMuted))
            setPadding(0, 0, 0, dp(8))
        }
        card.addView(tvVersion)

        val tvStatus = TextView(ctx).apply {
            text = "Tap below to check GitHub for seamless in-place updates without uninstalling."
            textSize = 13f
            setTextColor(themeColor(com.jarvis.assistant.R.attr.themeTextPrimary))
            setPadding(0, 0, 0, dp(12))
        }
        card.addView(tvStatus)

        val progressBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = View.GONE
            isIndeterminate = false
            max = 100
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)).apply {
                bottomMargin = dp(12)
            }
        }
        card.addView(progressBar)

        var latestUpdate: AppUpdateManager.UpdateInfo? = null

        val btnAction = Button(ctx).apply {
            text = "CHECK FOR UPDATES"
            background = androidx.core.content.ContextCompat.getDrawable(ctx, com.jarvis.assistant.R.drawable.bg_jarvis_pill_button)
            setTextColor(android.graphics.Color.WHITE)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(20), dp(10), dp(20), dp(10))
        }

        btnAction.setOnClickListener {
            val update = latestUpdate
            if (update != null) {
                btnAction.isEnabled = false
                btnAction.text = "DOWNLOADING..."
                progressBar.visibility = View.VISIBLE
                progressBar.progress = 0
                tvStatus.text = "Downloading latest APK update from GitHub..."

                AppUpdateManager.downloadAndInstall(
                    context = requireContext(),
                    scope = viewLifecycleOwner.lifecycleScope,
                    downloadUrl = update.downloadUrl,
                    onProgress = { progress ->
                        progressBar.progress = progress
                        tvStatus.text = "Downloading update: $progress%"
                        if (progress >= 100) {
                            btnAction.text = "INSTALLING..."
                            tvStatus.text = "Download complete! Opening Android installer..."
                        }
                    },
                    onError = { err ->
                        btnAction.isEnabled = true
                        btnAction.text = "RETRY UPDATE"
                        progressBar.visibility = View.GONE
                        tvStatus.text = "Update error: $err"
                    }
                )
            } else {
                btnAction.isEnabled = false
                btnAction.text = "CHECKING..."
                tvStatus.text = "Querying GitHub releases API..."

                AppUpdateManager.checkForUpdate(viewLifecycleOwner.lifecycleScope) { result ->
                    btnAction.isEnabled = true
                    result.onSuccess { info ->
                        if (info != null && info.downloadUrl.isNotBlank()) {
                            latestUpdate = info
                            tvStatus.text = "✓ New update ready: ${info.tagName}\nDirect in-place update will retain all your data."
                            btnAction.text = "DOWNLOAD & INSTALL UPDATE"
                        } else {
                            tvStatus.text = "✓ JARVIS is up to date! (v${BuildConfig.VERSION_NAME})"
                            btnAction.text = "CHECK AGAIN"
                        }
                    }.onFailure { err ->
                        tvStatus.text = "Could not check updates: ${err.message}"
                        btnAction.text = "RETRY CHECK"
                    }
                }
            }
        }

        card.addView(btnAction)
        list.addView(card)
    }

    private fun themeColor(attribute: Int): Int {
        val value = TypedValue()
        requireContext().theme.resolveAttribute(attribute, value, true)
        return value.data
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _binding != null) {
            binding.root.visibility = View.VISIBLE
            com.jarvis.assistant.util.ThemeManager.applyDynamicBackground(binding.root)
        } else if (hidden && _binding != null) {
            binding.root.visibility = View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
