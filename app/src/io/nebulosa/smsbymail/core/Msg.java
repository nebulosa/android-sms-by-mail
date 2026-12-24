package io.nebulosa.smsbymail.core;

/** What the core says to people. Each one is the name of a string in res/values. */
public enum Msg {
    cfg_no_equals, cfg_unknown_key, cfg_host, cfg_range, cfg_security, cfg_address, cfg_rule,
    unknown_sender, unknown_sim, mail_subject, mail_body, test_subject, test_body,
    late_subject, late_body, chat_attachment, err_counters, err_no_server, err_settings, err_send, err_bad_sms,
    err_store_sms, err_inbox, net_refused,
    net_login, net_sender, net_certificate, net_tls, net_unknown_host, net_timeout,
    net_connection, net_no_starttls, net_clear_data, net_not_smtp, net_too_long, net_closed,
    net_mail_refused
}
