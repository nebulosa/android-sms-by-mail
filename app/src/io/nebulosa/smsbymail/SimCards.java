package io.nebulosa.smsbymail;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Router;
import io.nebulosa.smsbymail.core.Rule;
import io.nebulosa.smsbymail.core.Sim;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The SIMs, each with its switch: off means that nothing of it leaves the phone. */
final class SimCards {
    private final Screen screen;
    private final Look look;
    private final Screen.Snapshot s;
    private final Config config;

    SimCards(Screen screen, Screen.Snapshot s) {
        this.screen = screen;
        this.look = screen.look;
        this.s = s;
        this.config = s.configOrEmpty();
    }

    private static Rule rule(Config config, Sim sim) {
        return Router.route(sim.subId, sim, config.rules).rule;
    }

    /** The ones in the phone. */
    void present(LinearLayout to) {
        if (s.sims.isEmpty()) {
            to.addView(look.text(screen.words(R.string.no_sims), 17, R.color.text),
                    look.under(12));
        }
        for (Sim sim : s.sims) {
            to.addView(card(sim, rule(config, sim)), look.under(12));
        }
    }

    /** The ones that have a rule and are not in the phone now. */
    void away(LinearLayout to) {
        Set<Integer> here = new HashSet<>();
        for (Sim sim : s.sims) {
            if (rule(config, sim) != null) {
                here.add(sim.subId);
            }
        }
        boolean first = true;
        for (Rule r : config.rules) {
            if (here.contains(r.subId)) {
                continue;
            }
            if (first) {
                to.addView(look.section(screen.words(R.string.not_here)), look.under(16));
                first = false;
            }
            LinearLayout card = look.column();
            card.setBackground(look.outline(18));
            card.addView(head(false, r.label, screen.words(R.string.if_back,
                    String.join(", ", r.to)), null));
            LinearLayout foot = look.row();
            foot.setPadding(look.dp(8), 0, look.dp(8), look.dp(4));
            foot.addView(look.link(screen.words(R.string.forget), () -> screen.confirm(
                    screen.words(R.string.forget_sure, r.label),
                    () -> screen.save(config.withoutRule(r.subId)))));
            card.addView(foot);
            to.addView(card, look.under(12));
        }
    }

    private LinearLayout head(boolean on, String name, String about, View end) {
        LinearLayout r = look.row();
        r.setPadding(look.dp(16), look.dp(13), look.dp(16), look.dp(8));
        r.addView(look.icon(R.drawable.i_sim, 24, on ? R.color.primary : R.color.muted));
        LinearLayout t = look.column();
        t.addView(look.medium(name, 19, R.color.text));
        t.addView(look.text(about, 15, R.color.muted));
        LinearLayout.LayoutParams p = look.rest();
        p.setMarginStart(look.dp(14));
        p.setMarginEnd(look.dp(8));
        r.addView(t, p);
        if (end != null) {
            r.addView(end);
        }
        return r;
    }

    private View card(Sim sim, Rule rule) {
        boolean on = rule != null;
        LinearLayout card = look.column();
        card.setBackground(on ? look.round(R.color.surface, 18) : look.outline(18));
        long last = s.stats.lastFrom(sim.subId);
        String about = screen.words(R.string.sim_n, sim.slot + 1)
                + (last == 0 ? "" : " \u00b7 " + screen.words(R.string.sim_last,
                        screen.when(last)));
        card.addView(head(on, sim.name, about, toggle(sim, on)));
        LinearLayout foot = look.row();
        foot.setPadding(look.dp(16), 0, look.dp(8), look.dp(on ? 2 : 14));
        if (on) {
            LinearLayout t = look.column();
            t.addView(look.text(screen.words(R.string.sent_to), 16, R.color.muted));
            t.addView(look.medium(String.join("\n", rule.to), 16, R.color.text));
            t.setPadding(0, 0, 0, look.dp(12));
            foot.addView(t, look.rest());
            TextView change = look.link(screen.words(R.string.change),
                    () -> AddressSheet.show(screen, config, sim, rule.to));
            foot.addView(change);
        } else {
            foot.addView(look.text(screen.words(R.string.not_sent), 16, R.color.muted));
        }
        card.addView(foot);
        return card;
    }

    private Switch toggle(Sim sim, boolean on) {
        Switch w = new Unfilled.Toggle(screen);
        w.setChecked(on);
        w.setContentDescription(sim.name);
        w.setMinHeight(look.dp(48));
        w.setTrackDrawable(screen.getDrawable(R.drawable.switch_track));
        w.setThumbDrawable(new Knob(look));
        w.setSwitchMinWidth(look.dp(52));
        w.setOnCheckedChangeListener((x, checked) -> {
            if (checked == on) {
                return;
            }
            if (!checked) {
                screen.save(config.switchedOff(sim.subId));
                return;
            }
            // It is on once it has an address, not before.
            w.setChecked(false);
            AddressSheet.show(screen, config, sim, Collections.emptyList());
        });
        return w;
    }
}
