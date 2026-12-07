package space.p314b.tallercito

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Widget de la pantalla de inicio: nota, poema, dictar, semilla. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val v = RemoteViews(ctx.packageName, R.layout.widget)
        listOf(R.id.w_nota to ACCION_NOTA, R.id.w_poema to ACCION_POEMA, R.id.w_dictar to ACCION_DICTAR, R.id.w_semilla to ACCION_SEMILLA)
            .forEachIndexed { k, (id, accion) ->
                val i = Intent(ctx, MainActivity::class.java).setAction(accion).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                v.setOnClickPendingIntent(id, PendingIntent.getActivity(ctx, k, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
        ids.forEach { mgr.updateAppWidget(it, v) }
    }
}
