package ua.bortoblik.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final int EXPORT_CSV = 2001;
    private static final String PROJECT_ID = "bortoblik";
    private static final String API_KEY = "AIzaSyCRpSS0U0qHliVrQSw_zqKyal5JowAWF3w";
    private android.content.SharedPreferences auth, local;
    private LinearLayout layout, results;
    private TextView cloud;
    private EditText code;
    private JSONObject records = new JSONObject();
    private String token, uid, email;
    private String pendingCsv;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        auth = getSharedPreferences("firebase_auth", MODE_PRIVATE);
        local = getSharedPreferences("inventory", MODE_PRIVATE);
        token = auth.getString("token", ""); uid = auth.getString("uid", ""); email = auth.getString("email", "");
        try { readRecords(local.getString("records_json", local.getString("entries_json", "{}"))); }
        catch (Exception ignored) { records = new JSONObject(); }
        if (token.isEmpty() || uid.isEmpty()) loginScreen(); else inventoryScreen();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != EXPORT_CSV || resultCode != RESULT_OK || data == null || pendingCsv == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        try (OutputStream stream = getContentResolver().openOutputStream(uri);
             Writer writer = new OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
            writer.write(pendingCsv);
            Toast.makeText(this, "Звіт збережено", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Не вдалося зберегти звіт", Toast.LENGTH_LONG).show();
        }
    }

    private void base() {
        ScrollView scroll = new ScrollView(this);
        layout = new LinearLayout(this); layout.setOrientation(LinearLayout.VERTICAL);
        int p = dp(20); layout.setPadding(p, dp(36), p, p);
        scroll.addView(layout); setContentView(scroll);
    }
    private void title(String value) { TextView v = new TextView(this); v.setText(value); v.setTextSize(29); layout.addView(v); }
    private TextView label(String value, int size) { TextView v = new TextView(this); v.setText(value); v.setTextSize(size); layout.addView(v); return v; }
    private Button button(String value) { Button b = new Button(this); b.setText(value); layout.addView(b); return b; }
    private int dp(int value) { return (int)(value * getResources().getDisplayMetrics().density); }

    private void loginScreen() {
        base(); title("Бортоблік");
        label("Увійдіть поштою та паролем, створеними у Firebase.", 17);
        EditText mail = new EditText(this); mail.setHint("Електронна пошта");
        mail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); layout.addView(mail);
        EditText pass = new EditText(this); pass.setHint("Пароль");
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD); layout.addView(pass);
        Button enter = button("Увійти"); TextView status = label("", 17);
        enter.setOnClickListener(v -> {
            String m = mail.getText().toString().trim(), p = pass.getText().toString();
            if (m.isEmpty()) { mail.setError("Вкажіть пошту"); return; }
            if (p.isEmpty()) { pass.setError("Вкажіть пароль"); return; }
            enter.setEnabled(false); status.setText("Перевіряю вхід…");
            new Thread(() -> {
                try {
                    JSONObject body = new JSONObject().put("email", m).put("password", p).put("returnSecureToken", true);
                    JSONObject answer = request("POST", "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=" + API_KEY, body.toString(), null);
                    if (answer.has("error")) throw new Exception(message(answer));
                    token = answer.getString("idToken"); uid = answer.getString("localId"); email = answer.optString("email", m);
                    auth.edit().putString("token", token).putString("uid", uid).putString("email", email).apply();
                    runOnUiThread(this::inventoryScreen);
                } catch (Exception e) { runOnUiThread(() -> { enter.setEnabled(true); status.setText("Не вдалося увійти: " + friendly(e.getMessage())); }); }
            }).start();
        });
    }

    private void inventoryScreen() {
        base(); title("Бортоблік"); label("Обліковий запис: " + email, 15);
        label("Пошук за останніми чотирма символами", 17);
        code = new EditText(this); code.setHint("Наприклад: 78A0 або ABCD"); code.setSingleLine(true);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)}); layout.addView(code);
        Button find = button("Знайти борт"); find.setOnClickListener(v -> find());
        Button add = button("Додати новий борт"); add.setOnClickListener(v -> editor(null));
        Button export = button("Вивантажити базу для Excel"); export.setOnClickListener(v -> exportCsv());
        Button refresh = button("Оновити з хмари"); refresh.setOnClickListener(v -> loadRemote());
        Button exit = button("Вийти з облікового запису"); exit.setOnClickListener(v -> {
            auth.edit().clear().apply(); token = uid = email = ""; loginScreen();
        });
        cloud = label("", 16);
        results = new LinearLayout(this); results.setOrientation(LinearLayout.VERTICAL); layout.addView(results);
        loadRemote();
    }

    private void find() {
        String search = canonical(code.getText().toString());
        if (!search.matches("[A-Z0-9]{4}")) { code.setError("Введіть чотири латинські літери або цифри"); return; }
        code.setText(search);
        results.removeAllViews(); JSONArray ids = withCode(search);
        if (ids.length() == 0) { addResultText("Борт із кодом " + search + " не знайдено"); return; }
        if (ids.length() == 1) { editor(ids.optString(0)); return; }
        addResultText("Знайдено кілька бортів. Оберіть потрібний:");
        for (int i = 0; i < ids.length(); i++) {
            String id = ids.optString(i); JSONObject record = records.optJSONObject(id); if (record == null) continue;
            Button choose = new Button(this);
            choose.setText("№ " + search + " — " + shownSerial(record) + "\n" + record.optString("place", "Місце не вказано"));
            choose.setOnClickListener(v -> editor(id)); results.addView(choose);
        }
    }
    private void addResultText(String s) { TextView v = new TextView(this); v.setText(s); v.setTextSize(17); results.addView(v); }

    private void editor(String oldId) {
        final boolean fresh = oldId == null; final String id = fresh ? UUID.randomUUID().toString() : oldId;
        JSONObject old = records.optJSONObject(id); if (old == null) old = new JSONObject();
        base(); title(fresh ? "Новий борт" : "Картка борта");
        label("Повний серійний номер", 17);
        EditText serial = new EditText(this); serial.setHint("Повний номер; останні 4 символи — код пошуку");
        serial.setSingleLine(true); serial.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        serial.setText(old.optString("serial", "")); layout.addView(serial);
        EditText place = new EditText(this); place.setHint("Місце зберігання"); place.setSingleLine(true);
        place.setText(old.optString("place", "")); layout.addView(place);
        label("Примітки про стан, поломки або особливості", 17);
        EditText notes = multi("Наприклад: не працює гімбал; камера не вмикається", 3);
        notes.setText(old.optString("notes", ""));
        label("Історія. Один запис на рядок: можна виправити, видалити або дописати.", 17);
        EditText history = multi("", 7); history.setText(historyText(old.optJSONArray("history")));
        TextView status = label("", 16);
        Button save = button("Зберегти картку та історію");
        save.setOnClickListener(v -> saveCard(id, fresh, serial, place, notes, history, status));
        Button back = button("Повернутися до пошуку"); back.setOnClickListener(v -> inventoryScreen());
    }
    private EditText multi(String hint, int rows) {
        EditText e = new EditText(this); e.setHint(hint); e.setMinLines(rows); e.setGravity(Gravity.TOP);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        layout.addView(e); return e;
    }

    private void saveCard(String id, boolean fresh, EditText serialField, EditText placeField, EditText noteField, EditText historyField, TextView status) {
        String serial = canonical(serialField.getText().toString());
        if (!serial.matches(".*[A-Z0-9]{4}$")) {
            serialField.setError("Номер має закінчуватися чотирма латинськими літерами або цифрами"); return;
        }
        if (serialInUse(serial, id)) { serialField.setError("Такий серійний номер уже є у базі"); return; }
        try {
            JSONObject record = records.optJSONObject(id); if (record == null) record = new JSONObject();
            String previous = record.optString("place", "").trim(), place = placeField.getText().toString().trim();
            JSONArray history = historyFromText(historyField.getText().toString());
            if (fresh) history.put(now() + " — Борт додано" + (place.isEmpty() ? "" : ": " + place));
            else if (!place.equals(previous)) history.put(now() + " — Місце змінено: " + shownPlace(previous) + " → " + shownPlace(place));
            String shortCode = serial.substring(serial.length() - 4);
            record.put("serial", serial).put("shortCode", shortCode).put("place", place)
                    .put("notes", noteField.getText().toString().trim()).put("history", history);
            records.put(id, record); saveLocal(); saveRemote();
            serialField.setText(serial); historyField.setText(historyText(history));
            status.setText("Збережено. Код для пошуку: " + shortCode);
        } catch (Exception e) { status.setText("Не вдалося зберегти картку"); }
    }

    private String canonical(String s) { return s == null ? "" : s.replaceAll("\\s+", "").toUpperCase(Locale.ROOT); }
    private String shownPlace(String s) { return s.isEmpty() ? "не вказано" : s; }
    private String shownSerial(JSONObject r) { String s = r.optString("serial", ""); return s.isEmpty() ? "серійний номер не внесено" : s; }
    private boolean serialInUse(String serial, String exceptId) {
        Iterator<String> it = records.keys();
        while (it.hasNext()) { String id = it.next(); JSONObject r = records.optJSONObject(id);
            if (!id.equals(exceptId) && r != null && serial.equals(canonical(r.optString("serial")))) return true; }
        return false;
    }
    private JSONArray withCode(String c) {
        JSONArray found = new JSONArray(); Iterator<String> it = records.keys();
        while (it.hasNext()) { String id = it.next(); JSONObject r = records.optJSONObject(id);
            if (r != null && c.equals(r.optString("shortCode"))) found.put(id); }
        return found;
    }
    private JSONArray historyFromText(String text) {
        JSONArray out = new JSONArray();
        for (String line : text.split("\\r?\\n")) if (!line.trim().isEmpty()) out.put(line.trim());
        return out;
    }
    private String historyText(JSONArray a) {
        if (a == null) return ""; StringBuilder out = new StringBuilder();
        for (int i = 0; i < a.length(); i++) { if (i > 0) out.append("\n"); out.append(a.optString(i)); }
        return out.toString();
    }
    private String now() { return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.forLanguageTag("uk-UA")).format(new Date()); }

    private void exportCsv() {
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("Код;Повний серійний номер;Місце;Примітки;Історія\n");
        Iterator<String> it = records.keys();
        while (it.hasNext()) {
            JSONObject r = records.optJSONObject(it.next());
            if (r == null) continue;
            String history = historyText(r.optJSONArray("history")).replace("\r", "").replace("\n", " | ");
            csv.append(csvCell(r.optString("shortCode"))).append(';')
                    .append(csvCell(r.optString("serial"))).append(';')
                    .append(csvCell(r.optString("place"))).append(';')
                    .append(csvCell(r.optString("notes"))).append(';')
                    .append(csvCell(history)).append('\n');
        }
        pendingCsv = csv.toString();
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_TITLE, "Bortoblik-report.csv");
        startActivityForResult(intent, EXPORT_CSV);
    }

    private String csvCell(String value) {
        if (value == null) value = "";
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private JSONObject payload() throws Exception { return new JSONObject().put("schema", 2).put("records", records); }
    private void readRecords(String source) throws Exception {
        JSONObject root = new JSONObject(source == null || source.isEmpty() ? "{}" : source);
        if (root.optInt("schema") == 2 && root.optJSONObject("records") != null) { records = root.getJSONObject("records"); return; }
        records = new JSONObject(); Iterator<String> it = root.keys();
        while (it.hasNext()) {
            String oldCode = it.next(); JSONObject r = root.optJSONObject(oldCode); if (r == null) continue;
            r.put("serial", r.optString("serial", "")).put("shortCode", r.optString("shortCode", oldCode));
            if (r.optJSONArray("history") == null) r.put("history", new JSONArray());
            records.put(UUID.randomUUID().toString(), r);
        }
    }
    private void saveLocal() { try { local.edit().putString("records_json", payload().toString()).apply(); } catch (Exception ignored) {} }

    private void loadRemote() {
        if (cloud == null) return; cloud.setText("Завантажую дані з хмари…");
        new Thread(() -> {
            try {
                JSONObject doc = request("GET", firestoreUrl(), null, token); JSONObject error = doc.optJSONObject("error");
                if (error != null && error.optInt("code") == 404) { runOnUiThread(() -> cloud.setText("Хмара порожня. Наступне збереження створить запис.")); return; }
                if (error != null) throw new Exception(message(doc));
                readRecords(doc.getJSONObject("fields").getJSONObject("inventoryJson").getString("stringValue")); saveLocal();
                runOnUiThread(() -> cloud.setText("Дані синхронізовано з хмарою"));
            } catch (Exception e) { runOnUiThread(() -> cloud.setText("Хмару не підключено: " + friendly(e.getMessage()))); }
        }).start();
    }
    private void saveRemote() {
        if (cloud == null) return; cloud.setText("Зберігаю в хмарі…");
        final String snapshot; try { snapshot = payload().toString(); } catch (Exception e) { return; }
        new Thread(() -> {
            try {
                JSONObject fields = new JSONObject();
                fields.put("inventoryJson", new JSONObject().put("stringValue", snapshot));
                fields.put("updatedAt", new JSONObject().put("timestampValue", isoTime()));
                JSONObject response = request("PATCH", firestoreUrl(), new JSONObject().put("fields", fields).toString(), token);
                if (response.has("error")) throw new Exception(message(response));
                runOnUiThread(() -> cloud.setText("Збережено на телефоні та в хмарі"));
            } catch (Exception e) { runOnUiThread(() -> cloud.setText("На телефоні збережено. Хмара: " + friendly(e.getMessage()))); }
        }).start();
    }
    private String firestoreUrl() { return "https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/(default)/documents/users/" + uid; }
    private String isoTime() { return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(new Date()); }

    private JSONObject request(String method, String endpoint, String body, String bearer) throws Exception {
        HttpURLConnection c = (HttpURLConnection)new URL(endpoint).openConnection();
        c.setRequestMethod(method); c.setConnectTimeout(15000); c.setReadTimeout(15000); c.setRequestProperty("Content-Type", "application/json");
        if (bearer != null && !bearer.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + bearer);
        if (body != null) { c.setDoOutput(true); byte[] bytes = body.getBytes(StandardCharsets.UTF_8); c.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = c.getOutputStream()) { out.write(bytes); } }
        InputStream input = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream(); StringBuilder out = new StringBuilder();
        if (input != null) try (BufferedReader r = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line; while ((line = r.readLine()) != null) out.append(line); }
        c.disconnect(); return new JSONObject(out.length() == 0 ? "{}" : out.toString());
    }
    private String message(JSONObject answer) { JSONObject e = answer.optJSONObject("error"); return e == null ? "Невідома помилка" : e.optString("message", "Невідома помилка"); }
    private String friendly(String s) {
        if (s == null) return "перевірте інтернет";
        if (s.contains("INVALID_LOGIN_CREDENTIALS") || s.contains("EMAIL_NOT_FOUND") || s.contains("INVALID_PASSWORD")) return "невірна пошта або пароль";
        if (s.contains("PERMISSION_DENIED")) return "доступ до Firestore заборонено правилами";
        if (s.contains("401")) return "сеанс закінчився — увійдіть знову";
        return s;
    }
}
