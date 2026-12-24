package e2e.saver;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/** An app that tries the door that is only for adb. */
public class Knock extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            Log.i("E2eKnock", "in: " + getContentResolver().call(
                    Uri.parse("content://io.nebulosa.smsbymail"), "sim", "2 off", null));
        } catch (RuntimeException e) {
            Log.i("E2eKnock", String.valueOf(e.getMessage()));
        }
        finish();
    }
}
