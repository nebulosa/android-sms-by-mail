package io.nebulosa.smsbymail.core;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;

/**
 * Runs every public test* method, each on a fresh object. Plain Java on purpose: the same classes
 * run on a JVM and, turned into dex, on a phone's own runtime and TLS stack.
 *
 * Arguments: the folder with the test certificates (see test.sh), the res folder of the
 * app and a scratch folder.
 */
public final class AllTests {
    static File certs;
    static File res;
    static File scratch;

    private AllTests() {}

    public static void main(String[] args) throws Exception {
        certs = new File(args[0]);
        res = new File(args[1]);
        scratch = new File(args[2]);
        Class<?>[] suites = {TextsTest.class, RouterTest.class, ConfigTest.class, FormatTest.class,
            MimeTest.class, QueueTest.class, StatsTest.class, HealthTest.class,
            SetupTest.class, JournalTest.class, IntakeTest.class, CourierTest.class,
            ArrivalsTest.class, MissedTest.class, LedgerTest.class,
            SoonTest.class, ChatsTest.class, SmtpTest.class};
        long start = System.nanoTime();
        int run = 0;
        int failed = 0;
        for (Class<?> suite : suites) {
            Method[] methods = suite.getMethods();
            Arrays.sort(methods, Comparator.comparing(Method::getName));
            for (Method m : methods) {
                if (!m.getName().startsWith("test")) {
                    continue;
                }
                run++;
                long t = System.nanoTime();
                String name = suite.getSimpleName() + "." + m.getName();
                try {
                    m.invoke(suite.getDeclaredConstructor().newInstance());
                    System.out.println("ok    " + name + " " + (System.nanoTime() - t) / 1000000
                            + " ms");
                } catch (InvocationTargetException e) {
                    failed++;
                    System.out.println("FAIL  " + name);
                    e.getCause().printStackTrace(System.out);
                }
            }
        }
        long ms = (System.nanoTime() - start) / 1000000;
        System.out.println(run + " tests, " + failed + " failed, in " + ms / 60000 + " min "
                + ms % 60000 / 1000 + "." + ms % 1000 / 100 + " s");
        System.exit(failed == 0 && run > 0 ? 0 : 1);
    }

    /** A new empty folder for one test. */
    static File folder() throws Exception {
        return Files.createTempDirectory(scratch.toPath(), "t").toFile();
    }
}
