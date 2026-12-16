package cl.rapina.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.widget.RemoteViews;

import androidx.work.WorkManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Widget de pantalla de inicio: veredicto de vuelo, ráfagas, viento en altura y próximas 6 horas. */
public class RapinaWidget extends AppWidgetProvider {
    static final String PREFS = "rapina_widget";
    static final int[] COLORS = {0xFF22A35A, 0xFFFF8A00, 0xFFE5383B};
    static final String[] VERDICT = {"Apto para volar", "Precaución", "No apto"};
    static final int[] HOURS = {R.id.h0, R.id.h1, R.id.h2, R.id.h3, R.id.h4, R.id.h5};

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        refreshAll(c);
        RapinaWorker.schedule(c);
        RapinaWorker.runNow(c);
    }

    @Override
    public void onEnabled(Context c) {
        RapinaWorker.schedule(c);
        RapinaWorker.runNow(c);
    }

    @Override
    public void onDisabled(Context c) {
        WorkManager.getInstance(c).cancelUniqueWork(RapinaWorker.PERIODIC);
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean hasWidgets(Context c) {
        int[] ids = AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, RapinaWidget.class));
        return ids != null && ids.length > 0;
    }

    static void refreshAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, RapinaWidget.class));
        if (ids == null) return;
        for (int id : ids) m.updateAppWidget(id, views(c));
    }

    static String hhmm(long ms) {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ms));
    }

    static RemoteViews views(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_rapina);
        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));

        String raw = prefs(c).getString("sum", null);
        if (raw == null) {
            v.setTextViewText(R.id.w_verdict, "Cargando…");
            v.setTextViewText(R.id.w_win, "Abre RaPiñA una vez para elegir el lugar");
            return v;
        }
        try {
            JSONObject s = new JSONObject(raw);
            int lvl = Math.max(0, Math.min(2, s.optInt("lvl", 1)));
            int col = COLORS[lvl];
            long t = s.optLong("t", 0);
            boolean stale = System.currentTimeMillis() - t > 2 * 3600_000L;
            v.setTextViewText(R.id.w_place, s.optString("place", "RaPiñA"));
            v.setTextViewText(R.id.w_upd, (stale ? "sin actualizar " : "") + hhmm(t));
            v.setTextViewText(R.id.w_verdict, VERDICT[lvl]);
            v.setTextColor(R.id.w_verdict, col);
            v.setInt(R.id.w_bar, "setBackgroundColor", col);
            v.setTextViewText(R.id.w_win, s.optString("win", ""));
            v.setTextViewText(R.id.w_gust, "Ráfagas " + s.optString("gust", "—"));
            v.setTextViewText(R.id.w_wind, "Viento " + s.optString("alt", "") + " m: " + s.optString("wind", "—"));
            v.setTextViewText(R.id.w_extra, s.optString("extra", ""));
            JSONArray h = s.optJSONArray("hours");
            for (int k = 0; k < HOURS.length; k++) {
                if (h != null && k < h.length()) {
                    JSONObject o = h.getJSONObject(k);
                    v.setTextViewText(HOURS[k], o.optString("h"));
                    v.setInt(HOURS[k], "setBackgroundColor", COLORS[Math.max(0, Math.min(2, o.optInt("l")))]);
                } else {
                    v.setTextViewText(HOURS[k], "");
                    v.setInt(HOURS[k], "setBackgroundColor", 0xFF2C2C2C);
                }
            }
        } catch (Exception e) {
            v.setTextViewText(R.id.w_verdict, "Sin datos");
            v.setTextViewText(R.id.w_win, "Abre RaPiñA para actualizar");
        }
        return v;
    }
}
