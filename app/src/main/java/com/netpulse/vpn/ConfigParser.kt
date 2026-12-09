package com.netpulse.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray

class NetPulseVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var coreController: CoreController? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            stopVpn()
            return START_NOT_STICKY
        }

        val configUri = intent?.getStringExtra("configUri") ?: ""
        startForegroundNotification()
        startTunnel(configUri)
        return START_STICKY
    }

    private fun startTunnel(configUri: String) {
        Thread {
            try {
                val builder = Builder()
                    .setSession("NetPulse")
                    .setMtu(1500)
                    .addAddress("10.0.0.2", 24)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("1.1.1.1")
                    .addDnsServer("8.8.8.8")
                    .addDisallowedApplication(packageName)

                vpnInterface = builder.establish()
                val fd = vpnInterface?.fd ?: throw IllegalStateException("TUN FD is null")

                val xrayJson = ConfigParser.parseToXrayJson(configUri, fd)

                val callback = object : CoreCallbackHandler {
                    override fun startup(): Long = 0
                    override fun shutdown(): Long = 0
                    override fun onEmitStatus(status: Long, msg: String?): Long = 0
                }

                coreController = Libv2ray.newCoreController(callback)
                coreController?.startLoop(xrayJson)

                sendStatus("connected", "0 KB/s", "0 KB/s")
            } catch (e: Exception) {
                sendStatus("disconnected", "0 KB/s", "0 KB/s")
                stopSelf()
            }
        }.start()
    }

    private fun stopVpn() {
        try {
            coreController?.stopLoop()
            vpnInterface?.close()
        } catch (_: Exception) {
        }
        sendStatus("disconnected", "0 KB/s", "0 KB/s")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun sendStatus(status: String, down: String, up: String) {
        val intent = Intent("com.netpulse.vpn.VPN_STATUS").apply {
            setPackage(packageName)
            putExtra("status", status)
            putExtra("down", down)
            putExtra("up", up)
        }
        sendBroadcast(intent)
    }

    private fun startForegroundNotification() {
        val channelId = "netpulse_vpn_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "NetPulse VPN",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("NetPulse VPN")
                .setContentText("Защищённое соединение активно")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("NetPulse VPN")
                .setContentText("Защищённое соединение активно")
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .build()
        }

        startForeground(1, notification)
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}
