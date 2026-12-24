package app.morphe.extension.qobuzlastfm;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/** Sign-in screen with its own launcher icon. Sign-in happens in the browser. */
public final class LastFmActivity extends Activity {
    private SharedPreferences prefs;
    private EditText key, secret;
    private TextView status;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = Scrobbler.store(this);
        setTitle("Qobuz Last.fm");
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(48, 48, 48, 48);

        key = field(list, "API key", prefs.getString("key", ""));
        secret = field(list, "Shared secret", prefs.getString("secret", ""));
        button(list, "1. Approve in browser", this::requestToken);
        button(list, "2. Finish sign-in", this::finishSignIn);
        button(list, "Sign out", () -> {
            prefs.edit().remove("session").remove("token").remove("queue").apply();
            status.setText("Signed out");
        });
        status = new TextView(this);
        status.setTextSize(16);
        list.addView(status);
        status.setText(prefs.getString("session", "").isEmpty() ? "Not signed in"
                : "Signed in as " + prefs.getString("user", "?") + "\n" + prefs.getString("status", ""));

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(list);
        setContentView(scroll);
    }

    private EditText field(LinearLayout list, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setText(value);
        list.addView(e);
        return e;
    }

    private void button(LinearLayout list, String title, Runnable action) {
        Button b = new Button(this);
        b.setText(title);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
    }

    private void requestToken() {
        String apiKey = key.getText().toString().trim(), apiSecret = secret.getText().toString().trim();
        prefs.edit().putString("key", apiKey).putString("secret", apiSecret).apply();
        status.setText("Contacting Last.fm...");
        Map<String, String> params = new LinkedHashMap<>();
        params.put("method", "auth.getToken");
        params.put("api_key", apiKey);
        send(params, apiSecret, reply -> {
            String token = reply.getString("token");
            prefs.edit().putString("token", token).apply();
            status.setText("Approve in the browser, then come back and tap Finish sign-in.");
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                    "https://www.last.fm/api/auth/?api_key=" + Uri.encode(apiKey)
                            + "&token=" + Uri.encode(token))));
        });
    }

    private void finishSignIn() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("method", "auth.getSession");
        params.put("api_key", prefs.getString("key", ""));
        params.put("token", prefs.getString("token", ""));
        send(params, prefs.getString("secret", ""), reply -> {
            JSONObject session = reply.getJSONObject("session");
            prefs.edit().putString("session", session.getString("key"))
                    .putString("user", session.getString("name")).remove("token").apply();
            status.setText("Signed in as " + session.getString("name"));
        });
    }

    private interface Reply {
        void accept(JSONObject reply) throws Exception;
    }

    private void send(Map<String, String> params, String apiSecret, Reply then) {
        Scrobbler.network.execute(() -> {
            try {
                JSONObject reply = LastFm.call(params, apiSecret);
                runOnUiThread(() -> {
                    try {
                        if (reply.optInt("error") != 0) status.setText(reply.optString("message"));
                        else then.accept(reply);
                    } catch (Exception e) {
                        status.setText("Unexpected reply: " + e.getMessage());
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Could not reach Last.fm: " + e.getMessage()));
            }
        });
    }
}
