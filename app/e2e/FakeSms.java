import android.content.Intent;
import android.os.IBinder;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.util.Base64;
import java.util.Calendar;
import java.util.TimeZone;

/**
 * Tells the apps about an SMS of any SIM, as Android's telephony does: the emulator has a modem for
 * the first one only. Arguments: subscription, sender, text in base64, time of the network in ms.
 */
public class FakeSms {
    private static int swapped(int n) {
        return n % 10 << 4 | n / 10;
    }

    private static byte[] pdu(String sender, String text, long at) throws Exception {
        ByteArrayOutputStream p = new ByteArrayOutputStream();
        p.write(0);
        p.write(4);
        p.write(sender.length());
        p.write(0x81);
        for (int i = 0; i < sender.length(); i += 2) {
            int low = sender.charAt(i) - '0';
            int high = i + 1 < sender.length() ? sender.charAt(i + 1) - '0' : 15;
            p.write(high << 4 | low);
        }
        p.write(0);
        p.write(8);
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(at);
        for (int n : new int[] {c.get(Calendar.YEAR) % 100, c.get(Calendar.MONTH) + 1,
            c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
            c.get(Calendar.SECOND), 0}) {
            p.write(swapped(n));
        }
        byte[] body = text.getBytes("UTF-16BE");
        p.write(body.length);
        p.write(body);
        return p.toByteArray();
    }

    public static void main(String[] a) throws Exception {
        int sub = Integer.parseInt(a[0]);
        Intent i = new Intent("android.provider.Telephony.SMS_RECEIVED");
        i.addFlags(0x01000000);
        i.putExtra("pdus", new Object[] {pdu(a[1], new String(Base64.getDecoder().decode(a[2]),
                "UTF-8"), Long.parseLong(a[3]))});
        i.putExtra("format", "3gpp");
        i.putExtra("subscription", sub);
        i.putExtra("android.telephony.extra.SUBSCRIPTION_INDEX", sub);
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "activity");
        Object am = Class.forName("android.app.IActivityManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, b);
        for (Method m : am.getClass().getMethods()) {
            if (m.getName().equals("broadcastIntentWithFeature")) {
                System.out.println("told " + m.invoke(am, null, null, i, null, null, 0, null, null,
                        new String[] {"android.permission.RECEIVE_SMS"}, null, null, -1, null, true,
                        false, 0));
            }
        }
    }
}
