package org.airysdark.apide;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Initial AP-IDE screen; editor and build integration will be added in later milestones. */
public final class MainActivity extends Activity {
    private EditText sketchEditor;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(12));
        root.setBackgroundColor(0xFF101820);

        TextView title = new TextView(this);
        title.setText("AP-IDE");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(this);
        subtitle.setText("Arduino development on Android");
        subtitle.setTextColor(0xFFB8C7D1);
        subtitle.setTextSize(14);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
        subtitleParams.bottomMargin = dp(12);
        root.addView(subtitle, subtitleParams);

        sketchEditor = new EditText(this);
        sketchEditor.setGravity(Gravity.TOP | Gravity.START);
        sketchEditor.setTypeface(Typeface.MONOSPACE);
        sketchEditor.setTextSize(14);
        sketchEditor.setTextColor(0xFFE6EDF3);
        sketchEditor.setHintTextColor(0xFF91A0AA);
        sketchEditor.setHint("// Your Arduino sketch\nvoid setup() {\n  pinMode(LED_BUILTIN, OUTPUT);\n}\n\nvoid loop() {\n  digitalWrite(LED_BUILTIN, HIGH);\n  delay(500);\n  digitalWrite(LED_BUILTIN, LOW);\n  delay(500);\n}");
        sketchEditor.setBackgroundColor(0xFF1B2630);
        sketchEditor.setPadding(dp(12), dp(12), dp(12), dp(12));
        root.addView(sketchEditor, new LinearLayout.LayoutParams(-1, 0, 1));

        Button buildButton = new Button(this);
        buildButton.setText("Build sketch");
        buildButton.setOnClickListener(v -> status.setText(
                "Build engine not installed yet. This starter APK confirms the Android build pipeline works."));
        root.addView(buildButton, new LinearLayout.LayoutParams(-1, -2));

        status = new TextView(this);
        status.setText("Ready · Editor prototype · Compiler integration pending");
        status.setTextColor(0xFFB8C7D1);
        status.setTextSize(12);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(8);
        root.addView(status, statusParams);

        setContentView(root);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
