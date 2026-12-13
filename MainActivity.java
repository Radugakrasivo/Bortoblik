package ua.bortoblik.app;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.*;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    // These values identify the Android app in Firebase; they are not a user password.
    private static final String PROJECT_ID = "bortoblik";
    private static final String FIREBASE_API_KEY = "AIzaSyCRpSS0U0qHliVrQSw_zqKyal5JowAWF3w";

    private android.content.SharedPreferences auth, local;
    private LinearLayout layout;
    private TextView result, cloudStatus;
    private EditText code, location;
    private JSONObject entries = new JSONObject();
    private String token, uid, email;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        auth = getSharedPreferences("firebase_auth", MODE_PRIVATE);
        local = getSharedPreferences("inventory", MODE_PRIVATE);
        token = auth.getString("token", "");
        uid = auth.getString("uid", "");
        email = auth.getString("email", "");
        if (token.isEmpty() || uid.isEmpty()) showLogin(); else showInventory();
    }

    private LinearLayout baseLayout() {
        ScrollView scroll = new ScrollView(this);
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        layout.setPadding(pad, dp(36), pad, pad);
        scroll.addView(layout);
        setContentView(scroll);
        return layout;
    }

    private TextView title(String value) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(30);
        layout.addView(view);
        return view;
    }

    private void showLogin() {
        baseLayout();
        title("Бортоблік");
        TextView note = new TextView(this);
        note.setText("Увійдіть поштою та паролем, створеними у Firebase.");
        note.setTextSize(17);
        layout.addView(note);

        EditText loginEmail = new EditText(this);
        loginEmail.setHint("Електронна пошта");
        loginEmail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        layout.addView(loginEmail);
        EditText password = new EditText(this);
        password.setHint("Пароль");
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        layout.addView(password);
        Button signIn = button("Увійти");
        TextView status = new TextView(this);
        status.setTextSize(17);
        layout.addView(status);
        signIn.setOnClickListener(v -> {
            String enteredEmail = loginEmail.getText().toString().trim();
            String enteredPassword = password.getText().toString();
            if (enteredEmail.isEmpty()) { loginEmail.setError("Вкажіть пошту"); return; }
            if (enteredPassword.isEmpty()) { password.setError("Вкажіть пароль"); return; }
            signIn.setEnabled(false);
            status.setText("Перевіряю вхід…");
            signIn(enteredEmail, enteredPassword, signIn, status);
        });
    }

    private void signIn(String enteredEmail, String enteredPassword, Button signIn, TextView status) {
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("email", enteredEmail);
                body.put("password", enteredPassword);
                body.put("returnSecureToken", true);
                JSONObject response = request("POST",
                        "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + FIREBASE_API_KEY,
                        body.toString(), null);
                if (response.has("error")) throw new Exception(firebaseMessage(response));
                token = response.getString("idToken");
                uid = response.getString("localId");
                email = response.optString("email", enteredEmail);
                auth.edit().putString("token", token).putString("uid", uid).putString("email", email).apply();
                runOnUiThread(this::showInventory);
            } catch (Exception e) {
                runOnUiThread(() -> { signIn.setEnabled(true); status.setText("Не вдалося увійти: " + friendly(e.getMessage())); });
            }
        }).start();
    }

    private void showInventory() {
        baseLayout();
        title("Бортоблік");
        TextView account = new TextView(this);
        account.setText("Обліковий запис: " + email);
        account.setTextSize(15);
        layout.addView(account);

        code = new EditText(this);
        code.setHint("Код: 4 латинські літери або цифри");
        code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        layout.addView(code);
        Button find = button("Знайти обладнання");
        find.setOnClickListener(v -> showRecord());
        location = new EditText(this);
        location.setHint("Місце зберігання");
        location.setSingleLine(true);
        layout.addView(location);
        Button save = button("Зберегти місце");
        save.setOnClickListener(v -> saveRecord());
        Button refresh = button("Оновити з хмари");
        refresh.setOnClickListener(v -> loadRemote());
        Button logout = button("Вийти з облікового запису");
        logout.setOnClickListener(v -> { auth.edit().clear().apply(); token = uid = email = ""; showLogin(); });
        cloudStatus = new TextView(this);
        cloudStatus.setTextSize(16);
        layout.addView(cloudStatus);
        result = new TextView(this);
        result.setTextSize(18);
        layout.addView(result);
        try { entries = new JSONObject(local.getString("entries_json", "{}")); } catch (Exception ignored) { entries = new JSONObject(); }
        loadRemote();
    }

    private Button button(String label) {
        Button button = new Button(this);
        button.setText(label);
        layout.addView(button);
        return button;
    }

    private String number() {
        String value = code.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (value.matches("[A-Z0-9]{4}")) { code.setText(value); return value; }
        code.setError("Введіть рівно 4 латинські літери або цифри");
        return null;
    }

    private void showRecord() {
        String id = number();
        if (id == null) return;
        JSONObject record = entries.optJSONObject(id);
        if (record == null) { result.setText("Запис не знайдено"); return; }
        StringBuilder text = new StringBuilder("№ ").append(id)
                .append("\nМісце зберігання: ").append(record.optString("place", "—"))
                .append("\n\nІсторія\n");
        JSONArray history = record.optJSONArray("history");
        if (history != null) for (int i = history.length() - 1; i >= 0; i--) text.append(history.optString(i)).append("\n");
        result.setText(text.toString());
    }

    private void saveRecord() {
        String id = number();
        if (id == null) return;
        String place = location.getText().toString().trim();
        if (place.isEmpty()) { location.setError("Вкажіть місце зберігання"); return; }
        try {
            JSONObject record = entries.optJSONObject(id);
            if (record == null) record = new JSONObject();
            JSONArray history = record.optJSONArray("history");
            if (history == null) history = new JSONArray();
            String time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.forLanguageTag("uk-UA")).format(new Date());
            history.put(time + " — " + place);
            record.put("place", place);
            record.put("history", history);
            entries.put(id, record);
            local.edit().putString("entries_json", entries.toString()).apply();
            location.setText("");
            showRecord();
            saveRemote();
        } catch (Exception e) { result.setText("Не вдалося зберегти запис"); }
    }

    private void loadRemote() {
        if (cloudStatus == null) return;
        cloudStatus.setText("Завантажую дані з хмари…");
        new Thread(() -> {
            try {
                JSONObject doc = request("GET", firestoreUrl(), null, token);
                JSONObject error = doc.optJSONObject("error");
                if (error != null && error.optInt("code") == 404) {
                    runOnUiThread(() -> cloudStatus.setText("Хмара порожня. Наступне збереження створить запис."));
                    return;
                }
                if (error != null) throw new Exception(firebaseMessage(doc));
                String saved = doc.getJSONObject("fields").getJSONObject("inventoryJson").getString("stringValue");
                entries = new JSONObject(saved);
                local.edit().putString("entries_json", entries.toString()).apply();
                runOnUiThread(() -> { cloudStatus.setText("Дані синхронізовано з хмарою"); if (code.getText().length() == 4) showRecord(); });
            } catch (Exception e) {
                runOnUiThread(() -> cloudStatus.setText("Хмару не підключено: " + friendly(e.getMessage())));
            }
        }).start();
    }

    private void saveRemote() {
        cloudStatus.setText("Зберігаю в хмарі…");
        final String snapshot = entries.toString();
        new Thread(() -> {
            try {
                JSONObject fields = new JSONObject();
                fields.put("inventoryJson", new JSONObject().put("stringValue", snapshot));
                fields.put("updatedAt", new JSONObject().put("timestampValue", isoTime()));
                JSONObject body = new JSONObject().put("fields", fields);
                JSONObject response = request("PATCH", firestoreUrl(), body.toString(), token);
                if (response.has("error")) throw new Exception(firebaseMessage(response));
                runOnUiThread(() -> cloudStatus.setText("Збережено на телефоні та в хмарі"));
            } catch (Exception e) {
                runOnUiThread(() -> cloudStatus.setText("На телефоні збережено. Хмара: " + friendly(e.getMessage())));
            }
        }).start();
    }

    private String firestoreUrl() {
        return "https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/(default)/documents/users/" + uid;
    }

    private String isoTime() { return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(new Date()); }

    private JSONObject request(String method, String endpoint, String body, String bearer) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("Content-Type", "application/json");
        if (bearer != null && !bearer.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + bearer);
        if (body != null) {
            connection.setDoOutput(true);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }
        }
        int status = connection.getResponseCode();
        InputStream input = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        StringBuilder text = new StringBuilder();
        if (input != null) try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line; while ((line = reader.readLine()) != null) text.append(line);
        }
        connection.disconnect();
        return new JSONObject(text.length() == 0 ? "{}" : text.toString());
    }

    private String firebaseMessage(JSONObject response) {
        JSONObject error = response.optJSONObject("error");
        return error == null ? "Невідома помилка" : error.optString("message", "Невідома помилка");
    }

    private String friendly(String message) {
        if (message == null) return "перевірте інтернет";
        if (message.contains("INVALID_LOGIN_CREDENTIALS") || message.contains("EMAIL_NOT_FOUND") || message.contains("INVALID_PASSWORD")) return "невірна пошта або пароль";
        if (message.contains("PERMISSION_DENIED")) return "доступ до Firestore заборонено правилами";
        if (message.contains("401")) return "сеанс закінчився — увійдіть знову";
        return message;
    }

    private int dp(int value) { return (int) (value * getResources().getDisplayMetrics().density); }
}
