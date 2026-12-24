import android.os.IBinder;
import java.lang.reflect.Method;

/**
 * Tells Android's own SIM list that a second SIM is in slot 2: the emulator has only one modem SIM.
 * With a number after the name, it gives that name to the SIM of that subscription instead.
 */
public class AddSim {
    public static void main(String[] a) throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "isub");
        Object isub = Class.forName("com.android.internal.telephony.ISub$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
        for (Method m : isub.getClass().getMethods()) {
            if (a.length > 1) {
                if (m.getName().equals("setDisplayNameUsingSrc")) {
                    m.invoke(isub, a[0], Integer.parseInt(a[1]), 2);
                }
                continue;
            }
            if (m.getName().equals("addSubInfo")) {
                System.out.println(m);
                System.out.println(m.invoke(isub, "8900000000000000009", a[0], 1, 0));
            }
        }
    }
}
