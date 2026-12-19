package com.example.shortcuts

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.model.SocialNetwork

sealed interface ShortcutResult {
    data class Requested(val networkName: String) : ShortcutResult
    data class Unsupported(val deepLink: String) : ShortcutResult
}

object PinnedShortcutHelper {

    fun requestCloneShortcut(context: Context, network: SocialNetwork): ShortcutResult {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            return ShortcutResult.Unsupported(network.deepLinkUri)
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(network.deepLinkUri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        val iconBitmap = createCloneShortcutBitmap(network)
        val shortcutInfo = ShortcutInfoCompat.Builder(context, "clone_${network.id}")
            .setShortLabel(network.displayName.substringBefore(" /"))
            .setLongLabel("${network.displayName} (AI Shield)")
            .setIcon(IconCompat.createWithBitmap(iconBitmap))
            .setIntent(launchIntent)
            .build()

        val pinned = ShortcutManagerCompat.requestPinShortcut(context, shortcutInfo, null)
        return if (pinned) {
            ShortcutResult.Requested(network.displayName)
        } else {
            ShortcutResult.Unsupported(network.deepLinkUri)
        }
    }

    private fun createCloneShortcutBitmap(network: SocialNetwork): Bitmap {
        val size = 192
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Official dark theme rounded icon background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = network.defaultStatusBarColor.toInt()
        }
        val fullRect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        canvas.drawRoundRect(fullRect, 46f, 46f, bgPaint)

        // Subtle brand border glow
        val accentInt = network.accentColor.toArgb()
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentInt
            style = Paint.Style.STROKE
            strokeWidth = 6f
            alpha = 180
        }
        val borderRect = RectF(8f, 8f, size - 8f, size - 8f)
        canvas.drawRoundRect(borderRect, 40f, 40f, borderPaint)

        // Brand monogram centered
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentInt
            textSize = if (network.shortCode.length >= 3) 48f else 66f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val baseline = (size / 2f) - ((textPaint.descent() + textPaint.ascent()) / 2f)
        canvas.drawText(network.shortCode, size / 2f, baseline, textPaint)

        // Tiny emerald shield dot badge on bottom-right corner
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#10B981")
        }
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = network.defaultStatusBarColor.toInt()
        }
        canvas.drawCircle(size - 34f, size - 34f, 24f, ringPaint)
        canvas.drawCircle(size - 34f, size - 34f, 18f, badgePaint)

        return bitmap
    }
}
