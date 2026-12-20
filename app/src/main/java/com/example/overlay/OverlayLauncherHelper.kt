package com.example.overlay

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.example.model.SocialNetwork

sealed interface NativeLaunchResult {
    data class Launched(val network: SocialNetwork, val overlayStarted: Boolean) : NativeLaunchResult
    data class NeedsOverlayPermission(val network: SocialNetwork?) : NativeLaunchResult
    data class AppNotInstalled(val network: SocialNetwork) : NativeLaunchResult
}

object OverlayLauncherHelper {

    fun hasOverlayPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    fun openOverlayPermissionSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        runCatching { context.startActivity(intent) }.onFailure {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(fallback) }
        }
    }

    fun findInstalledLaunchIntent(context: Context, network: SocialNetwork): Intent? {
        if (network.nativePackages.isEmpty()) return null
        val pm = context.packageManager
        for (pkg in network.nativePackages) {
            val intent = runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()
            if (intent != null) {
                return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return null
    }

    fun isNativeAppInstalled(context: Context, network: SocialNetwork): Boolean {
        if (network.nativePackages.isEmpty()) return false
        val pm = context.packageManager
        for (pkg in network.nativePackages) {
            val installed = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                true
            }.getOrDefault(false)
            if (installed) return true
        }
        return false
    }

    fun startOverlay(context: Context, network: SocialNetwork? = null): Boolean {
        if (!hasOverlayPermission(context)) return false
        return runCatching {
            val intent = Intent(context, ShieldOverlayService::class.java).apply {
                action = ShieldOverlayService.ACTION_START_OR_UPDATE
                if (network != null) {
                    putExtra(ShieldOverlayService.EXTRA_NETWORK_ID, network.id)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            true
        }.getOrDefault(false)
    }

    fun stopOverlay(context: Context) {
        runCatching {
            val intent = Intent(context, ShieldOverlayService::class.java).apply {
                action = ShieldOverlayService.ACTION_STOP
            }
            context.startService(intent)
        }
    }

    fun launchNativeAppWithOverlay(
        context: Context,
        network: SocialNetwork,
    ): NativeLaunchResult {
        if (!hasOverlayPermission(context)) {
            return NativeLaunchResult.NeedsOverlayPermission(network)
        }
        val launchIntent = findInstalledLaunchIntent(context, network)
            ?: return NativeLaunchResult.AppNotInstalled(network)

        val started = startOverlay(context, network)
        runCatching { context.startActivity(launchIntent) }
        return NativeLaunchResult.Launched(network, started)
    }
}
