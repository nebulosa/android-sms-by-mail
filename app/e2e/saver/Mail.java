package e2e.saver;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Base64;
import android.view.WindowInsets;
import android.widget.*;

/** Shows a mail as any mail app would: for the picture of the README. */
public class Mail extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackgroundColor(0xffffffff);
        l.setOnApplyWindowInsetsListener((v, in) -> {
            v.setPadding(40, in.getInsets(WindowInsets.Type.systemBars()).top + 40, 40, 0);
            return in;
        });
        String[] parts = new String(Base64.decode(getIntent().getStringExtra("mail"), 0),
                java.nio.charset.StandardCharsets.UTF_8).split("\n", 4);
        int[] sizes = {23, 15, 15, 18};
        for (int i = 0; i < parts.length; i++) {
            TextView t = new TextView(this);
            t.setText(parts[i]);
            t.setTextSize(sizes[i]);
            t.setTextColor(i == 1 || i == 2 ? 0xff5f6368 : 0xff202124);
            t.setTypeface(i == 0 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            t.setPadding(0, i == 3 ? 50 : i == 1 ? 30 : 6, 0, 0);
            t.setLineSpacing(0, 1.2f);
            l.addView(t);
        }
        setContentView(l);
        getWindow().getInsetsController().setSystemBarsAppearance(24, 24);
    }
}
