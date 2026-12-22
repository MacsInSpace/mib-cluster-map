#ifndef CLUSTER_SOURCE_H
#define CLUSTER_SOURCE_H

#include <stdio.h>
#include <string.h>

namespace cluster_source {

// Local, one-byte requests and replies. Only a readback may report a source.
enum { port = 19824, query = '?', audi = 'A', phone = 'P', unavailable = '-' };
// The HUD bridge polls this cached ownership state without running dmdt.
enum { hud_query = 'H', hud_android_auto = 'a', hud_carplay = 'c' };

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
            if (screen == 0 && value == 17) view.main_camera = true; // DISPLAYABLE_REAR_VIEW_CAM
            if (screen == 1 && view.cluster >= 0) {
                // A multi-window layout is not ours to replace.
                if (value < 0) return false;
                view.window = view.window == -1 ? value : -2;
            }
        }
    }
    return displays == 2 && seen == 3 && view.main >= 0 && view.cluster >= 0;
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

// All display changes run in the same worker. A partial write closes its
// authority for this player lifetime, including automatic cleanup.
class Route {
public:
    enum RestoreResult { skipped, restored, uncertain };
    typedef bool (*Read)(View&);
    typedef bool (*Write)(char, int);
    typedef RestoreResult (*RestoreInactive)(const View&);

    Route(unsigned context, unsigned stock_window, unsigned phone_window, Read read, Write write,
          RestoreInactive restore_inactive)
        : context_(context), stock_(stock_window), phone_(phone_window), read_(read), write_(write),
          restore_inactive_(restore_inactive), held_(false), owns_phone_(false) {}

    char request(char target, bool closing = false) {
        if (held_ || (closing && !owns_phone_)) return unavailable;
        View before;
        if (!read_(before)) return unavailable;
        if (target == audi && owns_phone_ && before.cluster != (int)context_ &&
            main_allows_switch(before, context_)) {
            RestoreResult restored_binding = restore_inactive_(before);
            if (restored_binding == restored) owns_phone_ = false;
            if (restored_binding == uncertain) held_ = true;
            return unavailable; // no active Map picture to report
        }
        char current = source(before);
        if (current == audi) owns_phone_ = false;
        if (current == phone && !owns_phone_) return unavailable;
        if (current == unavailable || target == query || target == current) return current;
        if (target != audi && target != phone) return unavailable;

        View after;
        if (!write_(target, before.main) || !read_(after) || after.main != before.main || source(after) != target) {
            held_ = true;
            return unavailable;
        }
        owns_phone_ = target == phone;
        return target;
    }

    bool held() const { return held_; }
    char hud_source(char provider) const { return owns_phone_ && !held_ ? provider : (char)unavailable; }

private:
    char source(const View& view) const { return observed(view, context_, stock_, phone_); }
    unsigned context_, stock_, phone_;
    Read read_;
    Write write_;
    RestoreInactive restore_inactive_;
    bool held_, owns_phone_;
};

} // namespace cluster_source
#endif
