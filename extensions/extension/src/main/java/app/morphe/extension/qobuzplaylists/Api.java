package app.morphe.extension.qobuzplaylists;

import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/**
 * Calls Qobuz with the session the app is already signed in with. The token is read
 * when needed, sent only to www.qobuz.com, and never stored or logged.
 */
@SuppressWarnings("unused")
public final class Api {
    private static volatile Object interceptor; // Qobuz's request signer, names for 10.3.0.2

    public static void onAuth(Object qobuzInterceptor) { interceptor = qobuzInterceptor; }

    static boolean ready() { return interceptor != null; }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void authorise(HttpURLConnection http, Object store) throws Exception {
        String token = (String) field(store, "d");
        if (token != null && !token.isEmpty()) {
            http.setRequestProperty("Authorization", "Bearer " + token);
            return;
        }
        Method m = store.getClass().getMethod("b");
        m.setAccessible(true);
        String legacy = ((SharedPreferences) m.invoke(store)).getString("user_auth", null);
        if (legacy == null) throw new IOException("Not signed in. Open Qobuz and sign in first.");
        http.setRequestProperty("X-User-Auth-Token", legacy);
    }

    /** pairs are name, value, name, value. */
    static JSONObject call(boolean post, String endpoint, String... pairs) throws Exception {
        Object signer = interceptor;
        if (signer == null) throw new IOException("Open Qobuz, load any page, then come back.");
        StringBuilder form = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            form.append('&').append(pairs[i]).append('=').append(URLEncoder.encode(pairs[i + 1], "UTF-8"));
        }
        String url = "https://www.qobuz.com/api.json/0.2/" + endpoint + "?app_id="
                + URLEncoder.encode((String) field(signer, "b"), "UTF-8") + (post ? "" : form);
        for (int attempt = 0; ; attempt++) {
            Thread.sleep(150); // be gentle with Qobuz's servers
            HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
            http.setConnectTimeout(20_000);
            http.setReadTimeout(30_000);
            http.setRequestProperty("X-Device-Platform", "android");
            http.setRequestProperty("X-App-Version", "10.3.0.2");
            authorise(http, field(signer, "a"));
            try {
                if (post) {
                    http.setDoOutput(true);
                    http.setRequestMethod("POST");
                    try (OutputStream out = http.getOutputStream()) {
                        out.write(form.substring(1).getBytes(StandardCharsets.UTF_8));
                    }
                }
                int status;
                try {
                    status = http.getResponseCode();
                } catch (IOException e) {
                    if (post || attempt >= 3) throw new IOException("Connection problem: " + e.getMessage());
                    Thread.sleep(3_000L * (attempt + 1));
                    continue;
                }
                if (status == 429 && attempt < 4) {
                    Thread.sleep(3_000L * (attempt + 1));
                    continue;
                }
                InputStream in = status < 400 ? http.getInputStream() : http.getErrorStream();
                String body = "";
                if (in != null) {
                    try (Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                        if (s.hasNext()) body = s.next();
                    }
                }
                if (status >= 400) {
                    String why = body.startsWith("{") ? new JSONObject(body).optString("message") : "";
                    throw new IOException(endpoint + " refused (HTTP " + status + ") " + why);
                }
                return new JSONObject(body);
            } finally {
                http.disconnect();
            }
        }
    }
}
