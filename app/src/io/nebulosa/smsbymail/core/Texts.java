package io.nebulosa.smsbymail.core;

/** The words, in the phone's language. */
public interface Texts {
    /** Stands for the name of the app inside a text, so the name is written in one place. */
    String APP = "{app}";

    String get(Msg message, Object... args);
}
