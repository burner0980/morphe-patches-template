package app.morphe.extension.qobuzlastfm;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.Scanner;
import java.util.TreeMap;

/** The few calls of the Last.fm API that scrobbling needs. Call off the main thread. */
final class LastFm {
    private static final String ENDPOINT = "https://ws.audioscrobbler.com/2.0/";

    /** md5 of every parameter as name+value in name order, followed by the secret. */
    static String sign(Map<String, String> params, String secret) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> p : new TreeMap<>(params).entrySet()) {
            text.append(p.getKey()).append(p.getValue());
        }
        text.append(secret);
        try {
            byte[] hash = MessageDigest.getInstance("MD5")
                    .digest(text.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b & 255));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Returns the JSON reply, which holds "error" and "message" if Last.fm refused. */
    static JSONObject call(Map<String, String> params, String secret) throws Exception {
        Map<String, String> all = new TreeMap<>(params);
        all.put("api_sig", sign(params, secret));
        all.put("format", "json"); // not part of the signature
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> p : all.entrySet()) {
            if (body.length() > 0) body.append('&');
            body.append(URLEncoder.encode(p.getKey(), "UTF-8")).append('=')
                    .append(URLEncoder.encode(p.getValue(), "UTF-8"));
        }
        HttpURLConnection http = (HttpURLConnection) new URL(ENDPOINT).openConnection();
        http.setConnectTimeout(15_000);
        http.setReadTimeout(15_000);
        http.setDoOutput(true);
        http.setRequestMethod("POST");
        http.setRequestProperty("User-Agent", "QobuzScrobblePatch/1.0");
        try {
            try (OutputStream out = http.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            InputStream in = http.getResponseCode() < 400 ? http.getInputStream() : http.getErrorStream();
            if (in == null) throw new IOException("HTTP " + http.getResponseCode());
            try (Scanner scanner = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                return new JSONObject(scanner.hasNext() ? scanner.next() : "{}");
            }
        } finally {
            http.disconnect();
        }
    }
}
