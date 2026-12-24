package io.nebulosa.smsbymail;

import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Format;
import io.nebulosa.smsbymail.core.Mail;
import io.nebulosa.smsbymail.core.Rule;
import io.nebulosa.smsbymail.core.Transport;
import io.nebulosa.smsbymail.core.TransportException;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.function.Consumer;

/** One mail to every address in use, right now, with the outcome for the screen. */
final class TestMail {
    private TestMail() {}

    static Set<String> addresses(Config config) {
        Set<String> to = new LinkedHashSet<>();
        for (Rule r : config.rules) {
            to.addAll(r.to);
        }
        return to;
    }

    /** @param done gets null when every mail went out, or why not; on the main thread */
    static void send(Screen screen, Config config, Consumer<String> done) {
        new Thread(() -> {
            String error = send(screen, config);
            screen.runOnUiThread(() -> {
                if (!screen.isDestroyed()) {
                    done.accept(error);
                }
            });
        }, "test-mail").start();
    }

    private static String send(Screen screen, Config config) {
        long now = System.currentTimeMillis();
        TimeZone zone = TimeZone.getDefault();
        Engine engine = screen.engine();
        Set<String> to = addresses(config);
        int sent = 0;
        engine.log("test mail to " + to.size() + " address(es)");
        try (Transport.Session session =
                Sender.transport(config, engine.texts, Sender.TIMEOUT_MS).open()) {
            for (String address : to) {
                session.send(new Mail(config.from, address,
                        Format.testSubject(now, zone, engine.texts),
                        screen.words(R.string.test_body), "test-" + UUID.randomUUID(), now));
                sent++;
            }
        } catch (TransportException | IOException e) {
            engine.log("test mail, " + sent + " sent, error: " + e.getMessage());
            // Every mail was taken and only the goodbye failed: nothing to tell a person.
            return sent == to.size() ? null : e.getMessage();
        }
        return null;
    }
}
