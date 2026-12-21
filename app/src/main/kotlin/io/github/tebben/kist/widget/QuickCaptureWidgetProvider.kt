package io.github.tebben.kist.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import io.github.tebben.kist.MainActivity
import io.github.tebben.kist.R

/**
 * Lightweight platform `AppWidgetProvider` (no Glance dependency): a static 4x1 strip whose buttons
 * deep-link into the writing line, the camera or the photo picker. It never reads the vault, so it needs no updates.
 */
class QuickCaptureWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = buildViews(context)
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, views) }
    }

    private fun buildViews(context: Context): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_quick_capture).apply {
            setOnClickPendingIntent(R.id.widget_open_app, openAppIntent(context))
            setOnClickPendingIntent(R.id.widget_action_note, captureIntent(context, QuickCaptureMode.NOTE))
            setOnClickPendingIntent(R.id.widget_action_camera, captureIntent(context, QuickCaptureMode.CAMERA))
            setOnClickPendingIntent(R.id.widget_action_gallery, captureIntent(context, QuickCaptureMode.GALLERY))
        }

    private fun captureIntent(context: Context, mode: QuickCaptureMode): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_CODE_BASE + mode.ordinal,
            mode.launchIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun openAppIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            REQUEST_CODE_BASE - 1,
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private companion object {
        const val REQUEST_CODE_BASE = 3300
    }
}
