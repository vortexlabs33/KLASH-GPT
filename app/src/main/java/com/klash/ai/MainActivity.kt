package com.klash.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var memoryManager: MemoryManager
    private lateinit var statusText: TextView
    private lateinit var toggleListening: Switch
    private lateinit var apiKeyInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        memoryManager = MemoryManager(this)
        statusText = findViewById(R.id.statusText)
        toggleListening = findViewById(R.id.toggleListening)
        apiKeyInput = findViewById(R.id.apiKeyInput)

        val btnSaveKey: Button = findViewById(R.id.btnSaveKey)
        val btnPermissions: Button = findViewById(R.id.btnPermissions)
        val btnAccessibility: Button = findViewById(R.id.btnAccessibility)

        // Load saved API key once
        if (memoryManager.apiKey.isNotEmpty()) {
            apiKeyInput.setText(memoryManager.apiKey)
        }

        // Load saved listening state
        toggleListening.isChecked = memoryManager.isListeningEnabled
        updateStatusLabel(toggleListening.isChecked)

        toggleListening.setOnCheckedChangeListener { _, isChecked ->
            memoryManager.isListeningEnabled = isChecked
            updateStatusLabel(isChecked)
            val serviceIntent = Intent(this, KlashService::class.java)
            if (isChecked) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
            } else {
                stopService(serviceIntent)
            }
        }

        btnSaveKey.setOnClickListener {
            val key = apiKeyInput.text.toString().trim()
            if (key.isNotEmpty()) {
                memoryManager.apiKey = key
                Toast.makeText(this, "API key saved permanently", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Enter an API key first", Toast.LENGTH_SHORT).show()
            }
        }

        btnPermissions.setOnClickListener {
            requestCorePermissions()
        }

        btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    private fun updateStatusLabel(isOn: Boolean) {
        statusText.text = if (isOn) {
            "Listening is ON\nSay \"Heyy KLASH AI\" or hold Volume Up + Down"
        } else {
            "Listening is OFF"
        }
    }

    private fun requestCorePermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CONTACTS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101)
        } else {
            Toast.makeText(this, "All standard permissions granted", Toast.LENGTH_SHORT).show()
        }
    }
}
