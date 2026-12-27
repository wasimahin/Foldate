// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.debug

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.RemoteViews
import app.foldate.R

/** Debug builds only: a widget with a list that scrolls and rows that open something, as calendars and to-do lists have. */
class ListWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) {
            val rows = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
            repeat(30) { i ->
                rows.addItem(i.toLong(), RemoteViews(context.packageName, R.layout.list_widget_row).apply {
                    setTextViewText(R.id.row, "Row ${i + 1}")
                    setOnClickFillInIntent(R.id.row, Intent())
                })
            }
            val views = RemoteViews(context.packageName, R.layout.list_widget)
            views.setRemoteAdapter(R.id.list, rows.build())
            val open = PendingIntent.getActivity(context, 1, Intent(Settings.ACTION_SETTINGS).setPackage("com.android.settings"), PendingIntent.FLAG_MUTABLE)
            views.setPendingIntentTemplate(R.id.list, open)
            manager.updateAppWidget(id, views)
        }
    }
}
