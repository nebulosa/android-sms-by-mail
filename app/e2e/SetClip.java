import android.content.ClipData;
import android.os.IBinder;
import java.lang.reflect.Method;
import java.util.Base64;

/** Copies a text of several lines, as a person does from a chat: "input text" writes only one. */
public class SetClip {
    public static void main(String[] a) throws Exception {
        String text = new String(Base64.getDecoder().decode(a[0]), "UTF-8");
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "clipboard");
        Object clip = Class.forName("android.content.IClipboard$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
        for (Method m : clip.getClass().getMethods()) {
            if (m.getName().equals("setPrimaryClip")) {
                m.invoke(clip, ClipData.newPlainText("", text), "com.android.shell", null, 0, 0);
                System.out.println("copied");
            }
        }
    }
}
