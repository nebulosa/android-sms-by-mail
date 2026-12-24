package io.nebulosa.smsbymail;

import android.app.Application;

/** Whatever started the process, the service comes back and the inbox is compared. */
public final class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        // Android starts nothing more of an app that crashes twice within minutes, so after a
        // crash it is the alarm of every five minutes that brings it back, not the one of seconds.
        Thread.UncaughtExceptionHandler android = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            try {
                Work.soon(this).cancel();
            } finally {
                android.uncaughtException(thread, e);
            }
        });
        if (Early.locked(this)) {
            Early.start(this, null);
            Early.run(this, () -> {});
            return;
        }
        // The alarm first: it is what brings the app back if the rest is refused.
        Work.at(this, 0);
        KeepService.start(this);
        Sender.run(this, () -> {});
    }
}
