package ua.bortoblik.app;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private EditText code, location;
    private TextView result;
    private android.content.SharedPreferences records;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        records = getSharedPreferences("inventory", MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad * 2, pad, pad);
        scroll.addView(layout);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("Бортоблік");
        title.setTextSize(32);
        layout.addView(title);
        code = new EditText(this);
        code.setHint("Чотиризначний номер");
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        layout.addView(code);
        button(layout, "Знайти обладнання", view -> show());
        location = new EditText(this);
        location.setHint("Місце зберігання");
        location.setSingleLine(true);
        layout.addView(location);
        button(layout, "Зберегти місце", view -> save());
        result = new TextView(this);
        result.setTextSize(18);
        layout.addView(result);
    }

    private void button(LinearLayout layout, String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setOnClickListener(listener);
        layout.addView(button);
    }

    private String number() {
        String value = code.getText().toString();
        if (value.matches("[0-9]{4}")) return value;
        code.setError("Введіть чотири цифри");
        return null;
    }

    private void show() {
        String number = number();
        if (number == null) return;
        String place = records.getString("place." + number, null);
        result.setText(place == null ? "Запис не знайдено" :
                "№ " + number + "\nМісце зберігання: " + place + "\n\nІсторія\n" +
                records.getString("history." + number, ""));
    }

    private void save() {
        String number = number();
        if (number == null) return;
        String place = location.getText().toString().trim();
        if (place.isEmpty()) {
            location.setError("Вкажіть місце зберігання");
            return;
        }
        String timestamp = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT,
                Locale.forLanguageTag("uk-UA")).format(new Date());
        String history = records.getString("history." + number, "");
        boolean saved = records.edit().putString("place." + number, place)
                .putString("history." + number, timestamp + " — " + place + "\n" + history)
                .commit();
        if (saved) {
            location.setText("");
            show();
        } else {
            result.setText("Не вдалося зберегти запис");
        }
    }
}
