package com.netpulse.vpn

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import go.Seq
import libv2ray.Libv2ray

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var pendingConfigUri: String = ""

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            startVpnService(pendingConfigUri)
        } else {
            updateHtmlState("disconnected", "0 KB/s", "0 KB/s")
        }
    }

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val status = intent?.getStringExtra("status") ?: "disconnected"
            val down = intent?.getStringExtra("down") ?: "0 KB/s"
            val up = intent?.getStringExtra("up") ?: "0 KB/s"
            updateHtmlState(status, down, up)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Seq.setContext(applicationContext)

        webView = WebView(this)
        setContentView(webView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
        }

        webView.webViewClient = WebViewClient()
        webView.addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        webView.loadUrl("file:///android_asset/index.html")

        val filter = IntentFilter("com.netpulse.vpn.VPN_STATUS")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(statusReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(statusReceiver, filter)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(statusReceiver)
    }

    inner class AndroidBridge {

        @JavascriptInterface
        fun connectVpn(configUri: String) {
            runOnUiThread {
                pendingConfigUri = configUri
                updateHtmlState("connecting", "0 KB/s", "0 KB/s")

                val intent = VpnService.prepare(this@MainActivity)
                if (intent != null) {
                    vpnPermissionLauncher.launch(intent)
                } else {
                    startVpnService(configUri)
                }
            }
        }

        @JavascriptInterface
        fun disconnectVpn() {
            runOnUiThread {
                val intent = Intent(this@MainActivity, NetPulseVpnService::class.java).apply {
                    action = "STOP"
                }
                startService(intent)
                updateHtmlState("disconnected", "0 KB/s", "0 KB/s")
            }
        }

        @JavascriptInterface
        fun pingServer(configUri: String) {
            Thread {
                try {
                    val delay = Libv2ray.measureOutboundDelay(configUri, "https://google.com")
                    webView.post {
                        webView.evaluateJavascript("if(window.onServerPingResult) window.onServerPingResult('$configUri', $delay);", null)
                    }
                } catch (e: Exception) {
                    webView.post {
                        webView.evaluateJavascript("if(window.onServerPingResult) window.onServerPingResult('$configUri', -1);", null)
                    }
                }
            }.start()
        }

        @JavascriptInterface
        fun updateSettings(jsonSettings: String) {
            getSharedPreferences("netpulse_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("settings", jsonSettings)
                .apply()
        }
    }

    private fun startVpnService(configUri: String) {
        val intent = Intent(this, NetPulseVpnService::class.java).apply {
            action = "START"
            putExtra("configUri", configUri)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun updateHtmlState(status: String, down: String, up: String) {
        webView.post {
            webView.evaluateJavascript(
                "if(window.onVpnStateChanged) window.onVpnStateChanged('$status', '$down', '$up');",
                null
            )
        }
    }
}
