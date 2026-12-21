package com.example.bandnav;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class MainActivity extends Activity {
    private static final int REQUEST_PERMISSIONS = 501;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private EditText destinationInput;
    private TextView statusText;
    private TextView summaryText;
    private WebView mapView;
    private String pendingMapJavascript;
    private boolean mapLoaded = false;
    private Button startButton;
    private Button gpsTestButton;
    private Button watchTestButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildInterface();
        requestNeededPermissions();
    }

    private void buildInterface() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF8FAFC);
        root.setPadding(dp(14), dp(12), dp(14), dp(8));

        TextView heading = new TextView(this);
        heading.setText("BandNav");
        heading.setTextSize(25);
        heading.setTextColor(0xFF0F172A);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(this);
        subtitle.setText("Dẫn đường trên điện thoại • Báo rẽ trên Huawei Band 6");
        subtitle.setTextSize(12);
        subtitle.setTextColor(0xFF64748B);
        subtitle.setPadding(0, dp(2), 0, dp(10));
        root.addView(subtitle);

        destinationInput = new EditText(this);
        destinationInput.setSingleLine(true);
        destinationInput.setTextSize(15);
        destinationInput.setHint("Nhập địa điểm muốn đến");
        destinationInput.setPadding(dp(12), 0, dp(12), 0);
        destinationInput.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF2563EB));
        root.addView(destinationInput, new LinearLayout.LayoutParams(-1, dp(48)));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, dp(6));
        startButton = new Button(this);
        startButton.setText("Bắt đầu chỉ đường");
        startButton.setAllCaps(false);
        actions.addView(startButton, new LinearLayout.LayoutParams(0, dp(48), 1f));

        Button stopButton = new Button(this);
        stopButton.setText("Dừng");
        stopButton.setAllCaps(false);
        actions.addView(stopButton, new LinearLayout.LayoutParams(dp(90), dp(48)));
        root.addView(actions);

        gpsTestButton = new Button(this);
        gpsTestButton.setText("Kiểm tra GPS của điện thoại");
        gpsTestButton.setAllCaps(false);
        root.addView(gpsTestButton, new LinearLayout.LayoutParams(-1, dp(42)));

        watchTestButton = new Button(this);
        watchTestButton.setText("Gửi thông báo thử lên Band 6");
        watchTestButton.setAllCaps(false);
        root.addView(watchTestButton, new LinearLayout.LayoutParams(-1, dp(42)));

        summaryText = new TextView(this);
        summaryText.setText("Chưa có tuyến đường. Vị trí bắt đầu lấy từ GPS của điện thoại.");
        summaryText.setTextSize(13);
        summaryText.setTextColor(0xFF334155);
        summaryText.setPadding(dp(2), dp(4), dp(2), dp(7));
        root.addView(summaryText);

        mapView = new WebView(this);
        WebSettings settings = mapView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        mapView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                mapLoaded = true;
                if (pendingMapJavascript != null) {
                    view.evaluateJavascript(pendingMapJavascript, null);
                    pendingMapJavascript = null;
                }
            }
        });
        mapView.loadUrl("file:///android_asset/map.html");
        LinearLayout.LayoutParams mapParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        mapParams.setMargins(0, dp(2), 0, dp(5));
        root.addView(mapView, mapParams);

        statusText = new TextView(this);
        statusText.setText("Sẵn sàng. Cần Internet và quyền vị trí.");
        statusText.setTextSize(12);
        statusText.setTextColor(0xFF64748B);
        statusText.setGravity(Gravity.CENTER_VERTICAL);
        statusText.setPadding(0, dp(3), 0, dp(3));
        root.addView(statusText, new LinearLayout.LayoutParams(-1, dp(28)));

        TextView disclaimer = new TextView(this);
        disclaimer.setText("OSRM dùng tuyến ô tô, chưa tối ưu xe máy tại Việt Nam. Luôn theo biển báo và luật giao thông.");
        disclaimer.setTextSize(10);
        disclaimer.setTextColor(0xFF94A3B8);
        root.addView(disclaimer);

        setContentView(root);
        startButton.setOnClickListener(v -> startRoute());
        gpsTestButton.setOnClickListener(v -> testGps());
        watchTestButton.setOnClickListener(v -> sendWatchTestNotification());
        stopButton.setOnClickListener(v -> {
            stopService(new Intent(this, NavigationService.class));
            statusText.setText("Đã dừng điều hướng.");
            Toast.makeText(this, "Đã dừng", Toast.LENGTH_SHORT).show();
        });
    }

    private void requestNeededPermissions() {
        java.util.ArrayList<String> permissions = new java.util.ArrayList<>();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!permissions.isEmpty()) {
            requestPermissions(permissions.toArray(new String[0]), REQUEST_PERMISSIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_PERMISSIONS) {
            boolean locationGranted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            if (!locationGranted) {
                statusText.setText("Chưa được cấp quyền vị trí. Không thể bắt đầu dẫn đường.");
            }
        }
    }

    private void sendWatchTestNotification() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestNeededPermissions();
            statusText.setText("Hãy cấp quyền thông báo cho BandNav rồi gửi thử lại.");
            return;
        }

        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) {
            statusText.setText("Không truy cập được trình quản lý thông báo của Android.");
            return;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    "bandnav_guidance", "BandNav – Chỉ dẫn rẽ đường", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("Thông báo thử và hướng dẫn rẽ đường để Huawei Health chuyển tiếp lên Band 6.");
            channel.setShowBadge(true);
            manager.createNotificationChannel(channel);
        }

        Intent openApp = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 7110, openApp,
                Build.VERSION.SDK_INT >= 23
                        ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        : PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "bandnav_guidance")
                : new Notification.Builder(this);
        Notification notification = builder
                .setSmallIcon(android.R.drawable.ic_menu_directions)
                .setContentTitle("↱ Rẽ phải sau 600 m")
                .setContentText("Đường Võ Văn Ngân • Đích còn 5,2 km")
                .setStyle(new Notification.BigTextStyle().bigText(
                        "Đường Võ Văn Ngân. Đích còn 5,2 km. Đây là thông báo thử của BandNav."))
                .setContentIntent(pendingIntent)
                .setCategory(Notification.CATEGORY_NAVIGATION)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(false)
                .setOnlyAlertOnce(false)
                .build();
        manager.notify(7110, notification);
        statusText.setText("Đã gửi thông báo thử. Kiểm tra thanh thông báo điện thoại và Huawei Band 6.");
        Toast.makeText(this, "Đã gửi thông báo thử BandNav", Toast.LENGTH_SHORT).show();
    }

    private void testGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestNeededPermissions();
            statusText.setText("Hãy cấp quyền vị trí rồi kiểm tra GPS lại.");
            return;
        }

        gpsTestButton.setEnabled(false);
        statusText.setText("Đang kiểm tra GPS và vị trí mạng...");
        io.execute(() -> {
            try {
                Location location = getCurrentLocation();
                String source = location.getProvider() == null ? "không rõ nguồn" : location.getProvider();
                String result = String.format(java.util.Locale.US,
                        "Đã định vị: %.6f, %.6f • sai số khoảng ±%.0f m • %s",
                        location.getLatitude(), location.getLongitude(), location.getAccuracy(), source);
                runOnUiThread(() -> {
                    statusText.setText("Định vị hoạt động. Có thể bắt đầu tìm tuyến.");
                    summaryText.setText(result);
                    gpsTestButton.setEnabled(true);
                });
            } catch (Exception e) {
                String message = e.getMessage() == null ? "Không xác định được vị trí." : e.getMessage();
                runOnUiThread(() -> {
                    statusText.setText(message);
                    summaryText.setText("Kiểm tra GPS thất bại. Hãy bật Vị trí và thử ở nơi thoáng.");
                    gpsTestButton.setEnabled(true);
                });
            }
        });
    }

    private void startRoute() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestNeededPermissions();
            statusText.setText("Hãy cấp quyền vị trí rồi bấm bắt đầu lại.");
            return;
        }
        String destination = destinationInput.getText().toString().trim();
        if (destination.isEmpty()) {
            destinationInput.setError("Nhập điểm đến trước");
            return;
        }

        startButton.setEnabled(false);
        statusText.setText("Đang lấy GPS và tìm đường...");
        summaryText.setText("Đang tạo tuyến đường...");

        io.execute(() -> {
            try {
                Location start = getCurrentLocation();
                if (start == null) {
                    throw new Exception("Chưa lấy được GPS. Hãy bật vị trí và thử lại ở nơi thoáng.");
                }

                JSONObject destinationObject = geocode(destination);
                double destinationLat = destinationObject.getDouble("lat");
                double destinationLon = destinationObject.getDouble("lon");
                JSONObject routeResponse = requestRoute(start.getLatitude(), start.getLongitude(), destinationLat, destinationLon);
                JSONArray routes = routeResponse.getJSONArray("routes");
                if (routes.length() == 0) throw new Exception("Dịch vụ định tuyến không trả về tuyến đường. Thử nhập địa chỉ cụ thể hơn hoặc đổi điểm đến.");
                JSONObject route = routes.getJSONObject(0);
                JSONObject geometry = route.getJSONObject("geometry");
                JSONArray coordinates = geometry.getJSONArray("coordinates");
                if (coordinates.length() < 2) throw new Exception("Tuyến đường trả về không hợp lệ.");

                JSONArray maneuvers = buildManeuvers(route, coordinates);
                JSONObject routeForService = new JSONObject();
                routeForService.put("coordinates", coordinates);
                routeForService.put("maneuvers", maneuvers);

                JSONObject mapData = new JSONObject();
                mapData.put("coordinates", coordinates);
                mapData.put("start", new JSONArray().put(start.getLongitude()).put(start.getLatitude()));
                mapData.put("end", new JSONArray().put(destinationLon).put(destinationLat));

                double distanceKm = route.optDouble("distance", 0) / 1000.0;
                int minutes = (int) Math.ceil(route.optDouble("duration", 0) / 60.0);
                String placeName = destinationObject.optString("display_name", destination);
                String shortName = placeName.split(",")[0];

                Intent serviceIntent = new Intent(this, NavigationService.class);
                serviceIntent.putExtra(NavigationService.EXTRA_ROUTE_JSON, routeForService.toString());
                serviceIntent.putExtra(NavigationService.EXTRA_DESTINATION, shortName);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent);
                else startService(serviceIntent);

                String summary = String.format(java.util.Locale.US,
                        "Đến %s • %.1f km • khoảng %d phút • %d điểm rẽ • GPS ±%.0f m",
                        shortName, distanceKm, minutes, maneuvers.length(), start.getAccuracy());
                String javascript = "drawRoute(" + mapData.toString() + ");";
                runOnUiThread(() -> {
                    summaryText.setText(summary);
                    if (mapLoaded && mapView != null) {
                        mapView.evaluateJavascript(javascript, null);
                    } else {
                        pendingMapJavascript = javascript;
                    }
                    statusText.setText("Đang dẫn đường. Hãy bật thông báo BandNav trong Huawei Health.");
                    startButton.setEnabled(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    statusText.setText(e.getMessage() == null ? "Có lỗi khi tạo tuyến đường." : e.getMessage());
                    startButton.setEnabled(true);
                });
            }
        });
    }

    private Location getCurrentLocation() throws Exception {
        boolean fineGranted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean coarseGranted = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (!fineGranted && !coarseGranted) {
            throw new Exception("BandNav chưa được cấp quyền vị trí. Vào Cài đặt > Ứng dụng > BandNav > Quyền > Vị trí.");
        }
        if (!fineGranted) {
            throw new Exception("BandNav chỉ được cấp vị trí gần đúng. Hãy vào Quyền ứng dụng > Vị trí và bật 'Vị trí chính xác'.");
        }

        LocationManager manager = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (manager == null) throw new Exception("Không truy cập được dịch vụ định vị của điện thoại.");

        boolean gpsEnabled;
        boolean networkEnabled;
        try {
            gpsEnabled = manager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            networkEnabled = manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (Exception e) {
            throw new Exception("Không kiểm tra được trạng thái GPS. Hãy bật Dịch vụ vị trí trong Cài đặt.");
        }

        if (!gpsEnabled && !networkEnabled) {
            throw new Exception("Dịch vụ vị trí đang tắt. Hãy bật GPS/Vị trí trên điện thoại Huawei rồi thử lại.");
        }

        Location bestCached = null;
        String[] providers = new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER};
        for (String provider : providers) {
            try {
                if (!manager.isProviderEnabled(provider)) continue;
                Location cached = manager.getLastKnownLocation(provider);
                if (cached != null && isUsableLocation(cached)
                        && (bestCached == null || isBetterLocation(cached, bestCached))) {
                    bestCached = cached;
                }
            } catch (SecurityException | IllegalArgumentException ignored) {
                // Continue to the next available provider.
            }
        }

        // A recent, accurate GPS fix can be reused immediately; otherwise actively request
        // a fresh fix instead of relying on a possibly stale last-known location.
        if (bestCached != null) {
            long ageMs = Math.max(0, System.currentTimeMillis() - bestCached.getTime());
            if (ageMs <= 15_000 && bestCached.getAccuracy() <= 50f) return bestCached;
        }

        Location freshGps = null;
        if (gpsEnabled) {
            freshGps = requestFreshLocation(manager, LocationManager.GPS_PROVIDER, 25_000L);
            if (freshGps != null && isUsableLocation(freshGps) && freshGps.getAccuracy() <= 100f) {
                return freshGps;
            }
        }

        Location freshNetwork = null;
        if (networkEnabled) {
            freshNetwork = requestFreshLocation(manager, LocationManager.NETWORK_PROVIDER, 12_000L);
            if (freshNetwork != null && isUsableLocation(freshNetwork) && freshNetwork.getAccuracy() <= 200f) {
                return freshNetwork;
            }
        }

        Location candidate = null;
        if (freshGps != null && isUsableLocation(freshGps)) candidate = freshGps;
        if (freshNetwork != null && isUsableLocation(freshNetwork)
                && (candidate == null || isBetterLocation(freshNetwork, candidate))) candidate = freshNetwork;
        if (bestCached != null && isUsableLocation(bestCached)
                && (candidate == null || isBetterLocation(bestCached, candidate))) candidate = bestCached;

        if (candidate == null) {
            throw new Exception("Không nhận được vị trí mới. Hãy bật Vị trí, cấp quyền chính xác cho BandNav và thử ngoài trời.");
        }
        long ageMs = Math.max(0, System.currentTimeMillis() - candidate.getTime());
        if (ageMs > 60_000 || candidate.getAccuracy() > 250f) {
            throw new Exception("Vị trí chưa đủ chính xác (sai số khoảng ±" + Math.round(candidate.getAccuracy())
                    + " m). Hãy thử ở nơi thoáng, ngoài trời và bật GPS độ chính xác cao.");
        }
        return candidate;
    }

    private Location requestFreshLocation(LocationManager manager, String provider, long timeoutMs) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Location> result = new AtomicReference<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            CancellationSignal cancellationSignal = new CancellationSignal();
            try {
                manager.getCurrentLocation(provider, cancellationSignal, getMainExecutor(), location -> {
                    if (location != null) result.set(location);
                    latch.countDown();
                });
                latch.await(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (SecurityException e) {
                throw new Exception("Android không cho phép BandNav lấy vị trí. Kiểm tra lại quyền Vị trí chính xác.");
            } finally {
                cancellationSignal.cancel();
            }
            return result.get();
        }

        LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location location) {
                if (location != null) {
                    Location previous = result.get();
                    if (previous == null || isBetterLocation(location, previous)) result.set(location);
                    latch.countDown();
                }
            }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onProviderDisabled(String provider) { }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        };
        try {
            manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper());
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (SecurityException | IllegalArgumentException e) {
            return null;
        } finally {
            try { manager.removeUpdates(listener); } catch (SecurityException ignored) { }
        }
        return result.get();
    }

    private boolean isUsableLocation(Location location) {
        if (location == null) return false;
        long ageMs = Math.max(0, System.currentTimeMillis() - location.getTime());
        return ageMs <= 120_000 && location.hasAccuracy() && location.getAccuracy() <= 500f;
    }

    private boolean isBetterLocation(Location candidate, Location current) {
        if (current == null) return true;
        long timeDelta = candidate.getTime() - current.getTime();
        if (timeDelta > 10_000) return true;
        if (timeDelta < -10_000) return false;
        return candidate.getAccuracy() < current.getAccuracy();
    }

    private JSONObject geocode(String query) throws Exception {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name());
        String url = "https://nominatim.openstreetmap.org/search?q=" + encoded
                + "&format=jsonv2&limit=1&countrycodes=vn&accept-language=vi";
        JSONArray results = new JSONArray(httpGet(url));
        if (results.length() == 0) throw new Exception("Không tìm thấy địa điểm. Thử nhập tên đường/quận rõ hơn.");
        return results.getJSONObject(0);
    }

    private JSONObject requestRoute(double startLat, double startLon, double endLat, double endLon) throws Exception {
        String url = String.format(java.util.Locale.US,
                "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true&alternatives=false",
                startLon, startLat, endLon, endLat);
        JSONObject response = new JSONObject(httpGet(url));
        if (!"Ok".equals(response.optString("code"))) {
            throw new Exception("Không tìm được đường đi phù hợp từ dịch vụ bản đồ.");
        }
        return response;
    }

    private JSONArray buildManeuvers(JSONObject route, JSONArray coordinates) throws Exception {
        JSONArray output = new JSONArray();
        JSONArray legs = route.getJSONArray("legs");
        for (int legIndex = 0; legIndex < legs.length(); legIndex++) {
            JSONArray steps = legs.getJSONObject(legIndex).getJSONArray("steps");
            for (int i = 0; i < steps.length(); i++) {
                JSONObject step = steps.getJSONObject(i);
                JSONObject maneuver = step.getJSONObject("maneuver");
                String type = maneuver.optString("type", "");
                if (type.equals("depart") || type.equals("arrive") || type.equals("continue") || type.equals("new name")) continue;
                JSONArray point = maneuver.optJSONArray("location");
                if (point == null || point.length() < 2) continue;
                int index = nearestCoordinateIndex(coordinates, point.getDouble(0), point.getDouble(1));
                JSONObject item = new JSONObject();
                item.put("index", index);
                item.put("type", type);
                item.put("modifier", maneuver.optString("modifier", ""));
                item.put("name", step.optString("name", ""));
                output.put(item);
            }
        }
        return output;
    }

    private int nearestCoordinateIndex(JSONArray coordinates, double lon, double lat) throws Exception {
        int bestIndex = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < coordinates.length(); i++) {
            JSONArray p = coordinates.getJSONArray(i);
            double d = distanceMeters(lat, lon, p.getDouble(1), p.getDouble(0));
            if (d < bestDistance) {
                bestDistance = d;
                bestIndex = i;
            }
        }
        return bestIndex;
    }

    static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earth = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return earth * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private String httpGet(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(18_000);
        connection.setRequestProperty("User-Agent", "BandNav/1.0 (Android navigation prototype)");
        connection.setRequestProperty("Accept-Language", "vi,en;q=0.8");
        try {
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300 ? connection.getInputStream() : connection.getErrorStream();
            if (stream == null) throw new Exception("Dịch vụ bản đồ không phản hồi (HTTP " + code + ").");
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            StringBuilder body = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) body.append(line);
            reader.close();
            if (code == 429) throw new Exception("Dịch vụ bản đồ đang giới hạn yêu cầu. Chờ một chút rồi thử lại.");
            if (code >= 500) throw new Exception("Máy chủ bản đồ đang tạm thời lỗi (HTTP " + code + "). Thử lại sau.");
            if (code < 200 || code >= 300) throw new Exception("Lỗi dịch vụ bản đồ (HTTP " + code + ").");
            return body.toString();
        } finally {
            connection.disconnect();
        }
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        if (mapView != null) {
            mapView.loadUrl("about:blank");
            mapView.destroy();
            mapView = null;
        }
        io.shutdownNow();
        super.onDestroy();
    }
}
