package io.nebulosa.smsbymail;

/** Which SIMs are forwarded, and to whom. */
public final class SimsActivity extends Screen {
    @Override
    void build(Snapshot s) {
        top(words(R.string.your_sims), true, 0, 0, null);
        margins(16, 0);
        SimCards cards = new SimCards(this, s);
        cards.present(page);
        cards.away(page);
        page.addView(look.text(words(R.string.only_sms), 14, R.color.muted), look.under(16));
    }
}
