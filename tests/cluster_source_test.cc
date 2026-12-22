#include "../player/cluster_source.h"
#include <assert.h>
#include <fstream>
#include <iterator>
#include <vector>

namespace source = cluster_source;

static source::View live = {24, 73, 33, false};
static int writes, inactive_restores;
static bool lose_readback;

static bool read_view(source::View& view) {
    view = live;
    return !(writes && lose_readback);
}

static bool write_source(char target, int primary) {
    assert(live.main == primary);
    ++writes;
    live.window = target == source::audi ? 33 : 3;
    return true;
}

static source::Route::RestoreResult restore_inactive(const source::View& before) {
    assert(before.cluster == 75 && before.main == 24);
    ++inactive_restores;
    return source::Route::restored;
}

static std::vector<char> load(const char* path) {
    std::ifstream file(path);
    assert(file);
    std::vector<char> bytes((std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
    bytes.push_back(0);
    return bytes;
}

int main(int argc, char** argv) {
    assert(source::supports_input("unix:///tmp/gal_video.sock", false));
    assert(source::supports_input("tcp://127.0.0.1:12346", false));
    assert(source::supports_input("tcp://127.0.0.1:19820", true));
    assert(!source::supports_input("tcp://127.0.0.1:19821", true));
    assert(!source::supports_input("tcp://127.0.0.1:198200", true));
    assert(!source::supports_input("tcp://192.0.2.1:19820", true));
    assert(!source::supports_input("unix:///tmp/gal_video.sock", true));
    assert(!source::supports_input("/tmp/replay.h264", true));

    const char* format = "number of displays: 2\r\n display 0:\r\n  context id: %d\r\n"
                         "    %d (MMI)\r\n display 1:\r\n  context id: 73\r\n    33 (Map)\r\n%s";
    char text[512];
    source::View view;
    snprintf(text, sizeof(text), format, 24, 59, "");
    assert(source::parse_view(text, view));
    assert(source::observed(view, 73, 33, 3) == source::audi);
    snprintf(text, sizeof(text), format, 73, 59, "");
    assert(source::parse_view(text, view));
    assert(source::observed(view, 73, 33, 3) == source::unavailable);
    snprintf(text, sizeof(text), format, 3, 17, "");
    assert(source::parse_view(text, view));
    assert(source::observed(view, 73, 33, 3) == source::unavailable);
    snprintf(text, sizeof(text), format, 24, 59, "   91 (overlay)\r\n");
    assert(source::parse_view(text, view));
    assert(source::observed(view, 73, 33, 3) == source::unavailable);
    char inventory[] = "displaymanager knows 2 contexts:\n 73 | 0\n 3 (Phone)\n 75 | 0\n 33 (Map)\n";
    assert(source::context_window(inventory, 73) == 3);
    if (argc == 3) {
        auto gs = load(argv[1]);
        auto gc = load(argv[2]);
        assert(source::parse_view(gs.data(), view));
        assert(source::observed(view, 73, 33, 3) == source::audi);
        assert(source::context_window(gc.data(), 73) == 33);
    }

    source::Route route(73, 33, 3, read_view, write_source, restore_inactive);
    assert(route.request(source::query) == source::audi && writes == 0);
    assert(route.hud_source(source::hud_android_auto) == source::unavailable);
    assert(route.request(source::phone) == source::phone && writes == 1);
    assert(route.hud_source(source::hud_android_auto) == source::hud_android_auto);
    assert(route.hud_source(source::hud_carplay) == source::hud_carplay && writes == 1);
    assert(route.request(source::audi) == source::audi && writes == 2);
    assert(route.hud_source(source::hud_android_auto) == source::unavailable);
    assert(route.request(source::query) == source::audi && writes == 2);
    assert(route.request(source::phone) == source::phone && writes == 3);
    live.cluster = 75;
    assert(route.request(source::query) == source::unavailable && writes == 3);
    assert(route.request(source::phone) == source::unavailable && writes == 3);
    assert(route.request(source::audi, true) == source::unavailable &&
           inactive_restores == 1 && writes == 3);
    assert(route.hud_source(source::hud_carplay) == source::unavailable);

    live = {24, 73, 3, false};
    assert(route.request(source::query) == source::unavailable); // not our binding
    live.window = 33;
    writes = 0;
    lose_readback = true;
    assert(route.request(source::phone) == source::unavailable && writes == 1);
    assert(route.held());
    assert(route.hud_source(source::hud_android_auto) == source::unavailable);
    lose_readback = false;
    assert(route.request(source::audi, true) == source::unavailable && writes == 1);
    puts("PASS: AA and CarPlay input guards, phone/Audi/phone, inactive restore, and unconfirmed write");
}
