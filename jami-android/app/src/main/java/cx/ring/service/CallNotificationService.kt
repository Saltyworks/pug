/*
 *  Copyright (C) 2004-2025 Savoir-faire Linux Inc.
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cx.ring.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import cx.ring.services.NotificationServiceImpl
import cx.ring.backup.RuntimeServiceGuard
import dagger.hilt.android.AndroidEntryPoint
import net.jami.services.NotificationService
import javax.inject.Inject

@AndroidEntryPoint
class CallNotificationService : Service() {

    private fun PackageManager.hasPermission(permission: String, pn: String = packageName): Boolean =
        checkPermission(permission, pn) == PackageManager.PERMISSION_GRANTED

    private fun PackageManager.hasPermissions(vararg permissions: String): Boolean {
        val pn = packageName
        return permissions.all { checkPermission(it, pn) == PackageManager.PERMISSION_GRANTED }
    }

    @Inject
    lateinit var mNotificationService: NotificationService

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        if (!::mNotificationService.isInitialized || !RuntimeServiceGuard.canInitialize(this)) {
            return RuntimeServiceGuard.rejectStart(this, startId)
        }
        super.onStartCommand(intent, flags, startId)
        if (ACTION_START == intent.action) {
            val confId = intent.getStringExtra(NotificationService.KEY_CALL_ID)
            val notification = mNotificationService.showCallNotification(intent.getIntExtra(NotificationService.KEY_NOTIFICATION_ID, -1)) as Notification?
            val startScreenshare = intent.getBooleanExtra(NotificationService.KEY_SCREENSHARE, false)
            try {
                // We were started with startForegroundService(), so startForeground() must be
                // called even if the call is already gone, otherwise the system kills the process.
                if (notification == null) {
                    startCallForeground(mNotificationService.serviceNotification as Notification, false)
                    lastNotification = null
                    mediaGranted = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                } else {
                    lastNotification = notification
                    lastScreenshare = startScreenshare
                    startCallForeground(notification, startScreenshare)
                    if (startScreenshare && confId != null)
                        mNotificationService.startPendingScreenshare(confId)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start foreground service", e)
            }
        } else if (ACTION_REFRESH == intent.action) {
            // The call screen is in front: take the microphone and camera for the call now,
            // so that they keep working when Pug goes to the background.
            val notification = lastNotification
            if (notification == null) {
                stopSelf(startId)
            } else try {
                startCallForeground(notification, lastScreenshare)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to refresh foreground service", e)
            }
        } else if (ACTION_STOP == intent.action && mNotificationService.tryCancelCallNotification()) {
            lastNotification = null
            mediaGranted = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    @SuppressLint("ForegroundServiceType")
    private fun startCallForeground(notification: Notification, startScreenshare: Boolean) {
        if (Build.VERSION.SDK_INT >= 37) {
            // API 37+: microphone and camera FGS types require an eligible foreground
            // state and crash when starting from a background push wakeup. So they are
            // left out while Pug is in the background, and taken as soon as the call
            // screen is in front (ACTION_REFRESH). Without them, the system cuts the
            // call's microphone and camera the moment the call screen is left.
            val pm = packageManager
            // Once the microphone and camera are held, later updates ask for them again
            // so they are not given up; if the system refuses, the call service still starts.
            if (isAppInForeground() || mediaGranted) {
                val types = (if (pm.hasPermission(Manifest.permission.FOREGROUND_SERVICE_PHONE_CALL))
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL else 0) or
                    (if (pm.hasPermissions(Manifest.permission.FOREGROUND_SERVICE_MICROPHONE, Manifest.permission.RECORD_AUDIO))
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or
                    (if (pm.hasPermissions(Manifest.permission.FOREGROUND_SERVICE_CAMERA, Manifest.permission.CAMERA))
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0) or
                    (if (startScreenshare && pm.hasPermission(Manifest.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION))
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
                try {
                    startForeground(NotificationServiceImpl.NOTIF_CALL_ID, notification, types)
                    mediaGranted = true
                    return
                } catch (e: Exception) {
                    Log.w(TAG, "Unable to take the microphone and camera for the call", e)
                    mediaGranted = false
                }
            }
            val callServiceType =
                if (pm.hasPermission(Manifest.permission.FOREGROUND_SERVICE_PHONE_CALL))
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL else 0
            val screenShareType = if (startScreenshare && pm.hasPermission(Manifest.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION))
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            startForeground(
                NotificationServiceImpl.NOTIF_CALL_ID,
                notification,
                callServiceType or screenShareType
            )
            // Since API 34, foreground services
            // should not be specified before user grants permission.
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pm = packageManager
            val cameraServiceType = if (pm.hasPermissions(Manifest.permission.FOREGROUND_SERVICE_CAMERA, Manifest.permission.CAMERA))
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0
            val microphoneServiceType = if (pm.hasPermissions(Manifest.permission.FOREGROUND_SERVICE_MICROPHONE, Manifest.permission.RECORD_AUDIO))
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            val callServiceType = if (pm.hasPermission(Manifest.permission.FOREGROUND_SERVICE_PHONE_CALL))
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL else 0
            val screenShareType = if (startScreenshare && pm.hasPermission(Manifest.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION))
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
            startForeground(
                NotificationServiceImpl.NOTIF_CALL_ID,
                notification,
                callServiceType
                        or microphoneServiceType
                        or cameraServiceType
                        or screenShareType
            )
            // Since API 30, microphone and camera should be specified for app to use them.
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            startForeground(
                NotificationServiceImpl.NOTIF_CALL_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                        or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                        or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                        or (if (startScreenshare) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
            )
        // Since API 29, should specify foreground service type.
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            startForeground(
                NotificationServiceImpl.NOTIF_CALL_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                        or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        else // Before API 29, just start foreground service.
            startForeground(NotificationServiceImpl.NOTIF_CALL_ID, notification)
    }

    private fun isAppInForeground(): Boolean {
        val state = android.app.ActivityManager.RunningAppProcessInfo()
        android.app.ActivityManager.getMyMemoryState(state)
        return state.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private var lastNotification: Notification? = null
    private var lastScreenshare = false
    private var mediaGranted = false

    override fun onBind(intent: Intent): IBinder? = null

    override fun onCreate() {
        if (!RuntimeServiceGuard.canInitialize(this)) return
        super.onCreate()
        ActiveServiceMonitor.onServiceStarted()
    }

    override fun onDestroy() {
        if (::mNotificationService.isInitialized) ActiveServiceMonitor.onServiceStopped()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "CallNotificationService"
        const val ACTION_START = "START"
        const val ACTION_STOP = "STOP"
        const val ACTION_REFRESH = "REFRESH"

        /** Called when the call screen comes to the front. */
        fun refresh(context: android.content.Context) {
            try {
                context.startService(Intent(ACTION_REFRESH, null, context, CallNotificationService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Unable to refresh the call service", e)
            }
        }
    }
}
