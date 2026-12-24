package e2e.saver;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.*;

/** A user and a password marked "not important for autofill", which Android may disregard. */
public class Form extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(40, 300, 40, 0);
        for (int type : new int[] {InputType.TYPE_CLASS_TEXT, InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD}) {
            EditText f = new EditText(this);
            f.setInputType(type);
            f.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            l.addView(f);
        }
        Button done = new Button(this);
        done.setText("Done");
        done.setOnClickListener(v -> finish());
        l.addView(done);
        setContentView(l);
    }
}
