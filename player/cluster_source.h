#ifndef CLUSTER_SOURCE_H
#define CLUSTER_SOURCE_H

#include <stdio.h>
#include <string.h>

namespace cluster_source {

// Local, one-byte requests and replies. Only a readback may report a source.
enum { port = 19824, query = '?', audi = 'A', phone = 'P', unavailable = '-' };
// The HUD bridge polls this cached ownership state without running dmdt.
enum { hud_query = 'H', hud_android_auto = 'a', hud_carplay = 'c' };
enum { route_unresolved_exit = 4 };

// The CarPlay controller keeps this generation across consumer/codec restarts,
// and advances it after teardown. Require complete lines from its status file.
inline bool carplay_session(const char* status, unsigned long long& generation) {
    unsigned ready, desired;
    int used = 0;
    if (sscanf(status, "gen2=1\ncontrol_session=%llu\ncommand_ready=%u\nprojection_desired=%u%n",
               &generation, &ready, &desired, &used) != 3 || status[used] != '\n')
        return false;
    if (desired != 1) generation = 0;
    return true;
}

enum CarPlayStart { select_phone, keep_audi, wait_for_session };

inline CarPlayStart carplay_start(unsigned long long saved, bool observed, unsigned long long session) {
    if (!saved) return select_phone;
    if (!observed || !session) return wait_for_session;
    return session == saved ? keep_audi : select_phone;
}

inline bool supports_input(const char* url, bool no_ack) {
    // carplay_cluster.sh starts the buffered, no-ACK player on this endpoint.
    // Other no-ACK inputs (e.g. diagnostic streams) must not gain menu control.
    if (no_ack) return strcmp(url, "tcp://127.0.0.1:19820") == 0;
    const char loopback[] = "tcp://127.0.0.1:";
    return strcmp(url, "unix:///tmp/gal_video.sock") == 0 ||
           strncmp(url, loopback, sizeof(loopback) - 1) == 0;
}

struct View {
    int main;
    int cluster;
    int window;
    bool main_camera;
};

// `gs` enumerates display indices 0 (MAIN) and 1 (cluster). Those are
// observations, not the logical display ID passed to `sc`.
inline bool parse_view(char* text, View& view) {
    view = View{-1, -1, -1, false};
    int displays = -1, screen = -1;
    unsigned seen = 0;
    bool main_windows = false;
    char* save = NULL;
    for (char* line = strtok_r(text, "\r\n", &save); line; line = strtok_r(NULL, "\r\n", &save)) {
        int value, used = 0;
        if (sscanf(line, " number of displays: %d", &value) == 1) {
            if (displays != -1) return false;
            displays = value;
        } else if (sscanf(line, " display %d:%n", &value, &used) == 1 && used) {
            if (value < 0 || value > 1 || (seen & (1u << value))) return false;
            screen = value;
            seen |= 1u << value;
        } else if (sscanf(line, " context id: %d", &value) == 1) {
            if (screen < 0 || value < 0) return false;
            int& context = screen == 0 ? view.main : view.cluster;
            if (context != -1) return false;
            context = value;
        } else if (sscanf(line, " %d (%n", &value, &used) == 1 && used) {
            if (screen == 0) {
                if (view.main < 0 || value < 0) return false;
                main_windows = true;
                if (value == 17) view.main_camera = true; // DISPLAYABLE_REAR_VIEW_CAM
            }
            if (screen == 1 && view.cluster >= 0) {
                // A multi-window layout is not ours to replace.
                if (value < 0) return false;
                view.window = view.window == -1 ? value : -2;
            }
        }
    }
    return displays == 2 && seen == 3 && main_windows && view.cluster >= 0;
}

inline int context_window(char* text, unsigned context) {
    int declared = -1, count = 0, window = -1;
    bool found = false, in_context = false;
    char* save = NULL;
    for (char* line = strtok_r(text, "\r\n", &save); line; line = strtok_r(NULL, "\r\n", &save)) {
        int value, flags;
        int used = 0;
        if (sscanf(line, " displaymanager knows %d contexts:%n", &declared, &used) == 1 && used) continue;
        if (sscanf(line, " %d | %d", &value, &flags) == 2) {
            ++count;
            in_context = value == (int)context;
            if (in_context && found) return -1;
            found = found || in_context;
        } else if (in_context && sscanf(line, " %d (%n", &value, &used) == 1 && used) {
            if (value < 0 || window != -1) return -1;
            window = value;
        }
    }
    return found && declared == count ? window : -1;
}

inline bool main_allows_switch(const View& view, unsigned context) {
    return view.main >= 0 && view.main != (int)context && !view.main_camera;
}

inline char observed(const View& view, unsigned context, unsigned stock_window, unsigned phone_window) {
    if (!main_allows_switch(view, context) || view.cluster != (int)context) return unavailable;
    if (view.window == (int)stock_window) return audi;
    if (view.window == (int)phone_window) return phone;
    return unavailable;
}

// One worker owns all private display changes. The journal stores only the
// authority earned at each step, and is written before starting a mutation.
class Route {
public:
    enum State {
        none = '0', claim_pending = '1', phone_owned = '2', restore_pending = '3',
        stock_bound = '4', select_pending = '5', stock_selected = '6', reselect_pending = '7'
    };
    enum Mutation { not_started, acknowledged, unconfirmed };
    enum RestoreResult { clean, restored, unresolved };
    typedef bool (*Read)(View&);
    typedef int (*Binding)();
    typedef Mutation (*Change)(char);
    typedef Mutation (*Select)();
    typedef bool (*Record)(State);

    Route(unsigned context, unsigned stock_window, unsigned phone_window, Read read, Binding binding,
          Change change, Select select, Record record, State initial)
        : context_(context), stock_(stock_window), phone_(phone_window), read_(read), binding_(binding),
          change_(change), select_(select), record_(record), state_(initial), held_(false) {}

    char request(char target, bool* audi_selected = NULL) {
        if (audi_selected) *audi_selected = false;
        if (held_) return unavailable;
        View before;
        if (!read_safe(before)) return unavailable;
        if (target == query) {
            char current = source(before);
            return current == phone && state_ != phone_owned ? (char)unavailable : current;
        }

        if (target == audi && state_ == phone_owned) {
            if (restore() == unresolved) return state_ == phone_owned ? (char)unavailable : hold();
            if (audi_selected) *audi_selected = true;
            return last_stock_visible_ ? audi : unavailable;
        }
        if (target != audi && target != phone) return unavailable;

        int binding = binding_();
        View fresh;
        if (!read_safe(fresh) || before.main != fresh.main) return unavailable;
        char current = source(fresh);
        if (current == phone && state_ == phone_owned && binding == (int)phone_) return phone;
        if (binding != (int)stock_ || !stock_visible_or_inactive(fresh)) return unavailable;
        if (state_ == phone_owned && !save(none)) return hold();
        if (target == audi) {
            if (audi_selected) *audi_selected = true;
            return current;
        }
        if (current != audi || before.cluster != (int)context_) return unavailable;

        if (!save(claim_pending)) return hold();
        Mutation changed = change_(phone);
        if (changed == not_started) {
            if (!save(none)) return hold();
            return unavailable;
        }
        if (changed != acknowledged || !confirm(phone_owned)) return hold();
        View after;
        if (!read_safe(after) || after.main != fresh.main || after.cluster != (int)context_ ||
            select_() != acknowledged || !read_safe(after) || after.main != fresh.main || source(after) != phone)
            return hold();
        return phone;
    }

    // This is read-only apart from retiring ownership. An inactive Map view
    // alone does not say whether OEM replaced its binding.
    bool observe_stock() {
        if (state_ != phone_owned || held_ || binding_() != (int)stock_) return false;
        View view;
        if (!read_(view) || view.main == (int)context_ ||
            (view.cluster == (int)context_ && view.window != (int)stock_)) return false;
        if (!save(none)) hold();
        return true;
    }

    RestoreResult restore() {
        last_stock_visible_ = false;
        if (state_ == none) return clean;
        int binding = binding_();
        View before;
        if (!read_safe(before)) return unresolved;

        if (state_ == phone_owned && binding == (int)phone_) {
            if (!save(restore_pending)) return unresolved;
            Mutation changed = change_(audi);
            if (changed == not_started) {
                confirm(phone_owned);
                return unresolved;
            }
            if (changed != acknowledged || !confirm(stock_bound)) return unresolved;
            binding = binding_();
            View after;
            if (!read_safe(after) || before.main != after.main) return unresolved;
            before = after;
        }
        if (binding != (int)stock_) return unresolved;

        // A failed/unknown SC can leave the encoder pointing at the old
        // picture even when the table lists 33. Only a fresh, positive mismatch
        // (stock table, active phone) authorizes one guarded reconciliation.
        if (before.cluster == (int)context_) {
            if (state_ == reselect_pending) return unresolved;
            bool retry = state_ == select_pending;
            if (retry && source(before) != phone) return unresolved;
            if (state_ == stock_bound || state_ == restore_pending || retry) {
                State staged = state_;
                if (!save(retry ? reselect_pending : select_pending)) return unresolved;
                Mutation selected = select_();
                if (selected == not_started) confirm(staged);
                if (selected != acknowledged || !confirm(stock_selected)) return unresolved;
                View after;
                if (!read_safe(after) || before.main != after.main) return unresolved;
                before = after;
            }
        }
        if (!stock_visible_or_inactive(before) || !save(none)) return unresolved;
        last_stock_visible_ = source(before) == audi;
        return restored;
    }

    bool held() const { return held_; }
    RestoreResult recover_previous() {
        RestoreResult result = restore();
        held_ = result == unresolved;
        return result;
    }
    bool watches_binding() const { return state_ == phone_owned && !held_; }
    char hud_source(char provider) const { return watches_binding() ? provider : (char)unavailable; }

private:
    bool read_safe(View& view) const {
        return read_(view) && main_allows_switch(view, context_) &&
               (view.cluster != (int)context_ || source(view) != unavailable);
    }
    bool stock_visible_or_inactive(const View& view) const {
        return view.cluster != (int)context_ || source(view) == audi;
    }
    char source(const View& view) const { return observed(view, context_, stock_, phone_); }
    char hold() { held_ = true; return unavailable; }
    bool save(State state) {
        if (!record_(state)) return false;
        state_ = state;
        return true;
    }
    bool confirm(State state) {
        state_ = state; // confirmed in this process even if recording failed
        return record_(state);
    }
    unsigned context_, stock_, phone_;
    Read read_;
    Binding binding_;
    Change change_;
    Select select_;
    Record record_;
    State state_;
    bool held_;
    bool last_stock_visible_ = false;
};

} // namespace cluster_source
#endif
