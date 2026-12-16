package cl.rapina.app;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/** Descarga el pronóstico en segundo plano y calcula el veredicto para el widget. */
public class RapinaWorker extends Worker {
    static final String PERIODIC = "rapina_widget";

    public RapinaWorker(@NonNull Context c, @NonNull WorkerParameters p) { super(c, p); }

    static void schedule(Context c) {
        Constraints k = new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
        PeriodicWorkRequest r = new PeriodicWorkRequest.Builder(RapinaWorker.class, 30, TimeUnit.MINUTES).setConstraints(k).build();
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, r);
    }

    static void runNow(Context c) {
        OneTimeWorkRequest r = new OneTimeWorkRequest.Builder(RapinaWorker.class)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build();
        WorkManager.getInstance(c).enqueueUniqueWork("rapina_widget_now", ExistingWorkPolicy.REPLACE, r);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context c = getApplicationContext();
        try {
            JSONObject s = compute(c);
            RapinaWidget.prefs(c).edit().putString("sum", s.toString()).apply();
        } catch (Exception e) {
            // Se mantiene el último dato; el widget muestra la hora de la última actualización.
        }
        RapinaWidget.refreshAll(c);
        return Result.success();
    }

    // ---------- Descarga
    static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "RaPinA/1.0 (widget)");
        int code = c.getResponseCode();
        if (code >= 400) throw new IOException("HTTP " + code);
        InputStream in = c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        c.disconnect();
        return bo.toString("UTF-8");
    }

    // ---------- Cálculo (mismos criterios básicos que la app)
    static double val(JSONObject h, String k, int i) {
        JSONArray a = h.optJSONArray(k);
        if (a == null || a.isNull(i)) return Double.NaN;
        return a.optDouble(i, Double.NaN);
    }

    static double windAt(JSONObject h, int i, double alt) {
        double[] hs = {10, 80, 120, 180};
        String[] ks = {"wind_speed_10m", "wind_speed_80m", "wind_speed_120m", "wind_speed_180m"};
        double prevH = -1, prevV = Double.NaN;
        for (int j = 0; j < 4; j++) {
            double v = val(h, ks[j], i);
            if (Double.isNaN(v)) continue;
            if (alt <= hs[j]) {
                if (Double.isNaN(prevV)) return v;
                double f = Math.log(alt / prevH) / Math.log(hs[j] / prevH);
                return prevV + (v - prevV) * f;
            }
            prevH = hs[j];
            prevV = v;
        }
        return Double.isNaN(prevV) ? 0 : prevV;
    }

    static int levelAt(JSONObject h, int i, JSONObject cfg, double[] outWG) {
        double alt = cfg.optDouble("alt", 60), W = cfg.optDouble("w", 43), G = cfg.optDouble("g", 50);
        double w10 = val(h, "wind_speed_10m", i), g10 = val(h, "wind_gusts_10m", i);
        if (Double.isNaN(w10)) w10 = 0;
        if (Double.isNaN(g10)) g10 = w10;
        double w = windAt(h, i, alt), g = Math.max(g10, w + (g10 - w10));
        if (outWG != null) { outWG[0] = w; outWG[1] = g; }
        int l = 0;
        if (w >= W) l = 2; else if (w >= .8 * W) l = Math.max(l, 1);
        if (g >= G) l = 2; else if (g >= .8 * G) l = Math.max(l, 1);
        int code = (int) val(h, "weather_code", i);
        double pp = val(h, "precipitation_probability", i), mm = val(h, "precipitation", i);
        if (Double.isNaN(pp)) pp = 0;
        if (Double.isNaN(mm)) mm = 0;
        boolean ip = cfg.optBoolean("ip", true);
        if (code >= 95 || code == 56 || code == 57 || code == 66 || code == 67 || (code >= 71 && code <= 77) || code == 85 || code == 86) l = 2;
        else if (mm >= .1 || pp >= 60) l = Math.max(l, (!ip || mm > 2) ? 2 : 1);
        else if (pp >= 30) l = Math.max(l, 1);
        double vis = val(h, "visibility", i);
        if (!Double.isNaN(vis)) { if (vis < 1000) l = 2; else if (vis < cfg.optDouble("vis", 3) * 1000) l = Math.max(l, 1); }
        double T = val(h, "temperature_2m", i);
        if (!Double.isNaN(T) && (T < cfg.optDouble("tn", -20) || T > cfg.optDouble("tx", 50))) l = 2;
        double day = val(h, "is_day", i);
        if (day == 0 && !cfg.optBoolean("night", false)) l = Math.max(l, 1);
        return l;
    }

    static String fmtW(double kmh, String unit) {
        if ("ms".equals(unit)) return String.format(Locale.US, "%.1f", kmh / 3.6).replace('.', ',') + " m/s";
        if ("kt".equals(unit)) return Math.round(kmh / 1.852) + " kt";
        return Math.round(kmh) + " km/h";
    }

    static Double kpNow() {
        try {
            JSONArray a = new JSONArray(get("https://services.swpc.noaa.gov/products/noaa-planetary-k-index-forecast.json"));
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            long now = System.currentTimeMillis();
            Double best = null;
            for (int i = 0; i < a.length(); i++) {
                String t; double kp;
                Object o = a.get(i);
                if (o instanceof JSONArray) {
                    if (i == 0) continue;
                    t = ((JSONArray) o).getString(0); kp = ((JSONArray) o).optDouble(1, Double.NaN);
                } else {
                    t = ((JSONObject) o).optString("time_tag"); kp = ((JSONObject) o).optDouble("kp", Double.NaN);
                }
                Date d = f.parse(t.replace('T', ' ').replace("Z", "").substring(0, 19));
                if (d != null && d.getTime() <= now && now < d.getTime() + 3 * 3600_000L && !Double.isNaN(kp)) best = kp;
            }
            return best;
        } catch (Exception e) {
            return null;
        }
    }

    static JSONObject compute(Context c) throws Exception {
        JSONObject cfg = new JSONObject(RapinaWidget.prefs(c).getString("cfg",
                "{\"lat\":-36.827,\"lon\":-73.05,\"name\":\"Concepción\",\"alt\":60,\"w\":43,\"g\":50,\"ip\":true}"));
        double lat = cfg.getDouble("lat"), lon = cfg.getDouble("lon");
        String unit = cfg.optString("unit", "kmh");
        String url = String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&hourly=temperature_2m,precipitation_probability,precipitation,weather_code,visibility,is_day," +
                "wind_speed_10m,wind_speed_80m,wind_speed_120m,wind_speed_180m,wind_gusts_10m" +
                "&forecast_days=2&timezone=auto&wind_speed_unit=kmh", lat, lon);
        JSONObject j = new JSONObject(get(url));
        JSONObject h = j.getJSONObject("hourly");
        JSONArray times = h.getJSONArray("time");
        int off = j.optInt("utc_offset_seconds", 0);
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        String key = f.format(new Date(System.currentTimeMillis() + off * 1000L)) + ":00";
        int i0 = 0;
        for (int i = 0; i < times.length(); i++) if (times.getString(i).equals(key)) { i0 = i; break; }

        double[] wg = new double[2];
        int lvl = levelAt(h, i0, cfg, wg);
        Double kp = kpNow();
        double kpMax = cfg.optDouble("kp", 5);
        if (kp != null) { if (kp >= kpMax) lvl = 2; else if (kp >= kpMax - 1) lvl = Math.max(lvl, 1); }

        // Ventana y franja de próximas horas
        JSONArray hours = new JSONArray();
        int n = times.length();
        int[] lv = new int[n];
        for (int i = i0; i < n; i++) lv[i] = levelAt(h, i, cfg, null);
        lv[i0] = lvl;
        for (int k = 0; k < 6 && i0 + k < n; k++)
            hours.put(new JSONObject().put("h", times.getString(i0 + k).substring(11, 13)).put("l", lv[i0 + k]));
        String win;
        if (lvl == 0) {
            int e = -1;
            for (int i = i0 + 1; i < Math.min(n, i0 + 24); i++) if (lv[i] > 0) { e = i; break; }
            win = e < 0 ? "Apto las próximas 24 h" : "Apto hasta las " + times.getString(e).substring(11, 16);
        } else {
            int s = -1;
            for (int i = i0 + 1; i < Math.min(n, i0 + 24); i++) if (lv[i] == 0) { s = i; break; }
            if (s < 0) win = "Sin ventana apta en 24 h";
            else {
                boolean tomorrow = !times.getString(s).substring(0, 10).equals(times.getString(i0).substring(0, 10));
                win = "Apto desde las " + times.getString(s).substring(11, 16) + (tomorrow ? " (mañana)" : "");
            }
        }
        double pp = val(h, "precipitation_probability", i0);
        String extra = "Lluvia " + (Double.isNaN(pp) ? "—" : Math.round(pp) + "%") +
                (kp != null ? " · Kp " + String.format(Locale.US, "%.1f", kp).replace('.', ',') : "");

        return new JSONObject()
                .put("lvl", lvl)
                .put("t", System.currentTimeMillis())
                .put("place", cfg.optString("name", "RaPiñA"))
                .put("alt", (int) Math.round(cfg.optDouble("alt", 60)))
                .put("wind", fmtW(wg[0], unit))
                .put("gust", fmtW(wg[1], unit))
                .put("win", win)
                .put("extra", extra)
                .put("hours", hours);
    }
}
