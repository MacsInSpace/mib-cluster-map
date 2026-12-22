#include "../player/cluster_source.h"
#include <assert.h>
#include <fstream>
#include <iterator>
#include <vector>

namespace source = cluster_source;
using Route = source::Route;

static source::View live;
static int binding, changes, selections;
static bool lose_readback, fail_after_select, camera_after_change, apply_unconfirmed, fail_record;
static Route::State journal;
static Route::Mutation change_result, select_result;

static void reset() {
    live = {24, 73, 33, false};
    binding = 33;
    changes = selections = 0;
    lose_readback = fail_after_select = camera_after_change = apply_unconfirmed = fail_record = false;
    journal = Route::none;
    change_result = select_result = Route::acknowledged;
}

static bool read_view(source::View& view) {
    view = live;
    return !lose_readback;
}

static int read_binding() { return binding; }

static Route::Mutation change_binding(char target) {
    assert(source::main_allows_switch(live, 73));
    assert(journal == (target == source::phone ? Route::claim_pending : Route::restore_pending));
    ++changes;
    if (change_result == Route::acknowledged || (change_result == Route::unconfirmed && apply_unconfirmed))
        binding = target == source::audi ? 33 : 3;
    if (camera_after_change) live.main_camera = true;
    return change_result;
}

static Route::Mutation select_map() {
    assert(live.cluster == 73 && source::main_allows_switch(live, 73));
    if (binding == 33) assert(journal == Route::select_pending || journal == Route::reselect_pending);
    else assert(journal == Route::phone_owned);
    ++selections;
    if (select_result == Route::acknowledged) live.window = binding;
    if (fail_after_select) lose_readback = true;
    return select_result;
}

static bool record(Route::State state) {
    if (fail_record) return false;
    journal = state;
    return true;
}

static Route make_route() {
    return Route(73, 33, 3, read_view, read_binding, change_binding, select_map, record, journal);
}

static void selections_and_oem_replacement() {
    reset();
    Route route = make_route();
    assert(route.request(source::query) == source::audi && changes == 0);
    assert(route.hud_source(source::hud_android_auto) == source::unavailable);
    assert(route.request(source::phone) == source::phone && changes == 1 && selections == 1);
    assert(route.hud_source(source::hud_android_auto) == source::hud_android_auto);
    assert(route.hud_source(source::hud_carplay) == source::hud_carplay);
    assert(route.request(source::audi) == source::audi && changes == 2 && selections == 2);
    assert(route.hud_source(source::hud_android_auto) == source::unavailable);
    assert(route.request(source::phone) == source::phone && changes == 3 && selections == 3);

    live.cluster = 75;
    assert(route.request(source::query) == source::unavailable);
    assert(route.request(source::phone) == source::unavailable);
    assert(!route.observe_stock() && route.hud_source(source::hud_carplay) == source::hud_carplay);
    binding = 33;
    lose_readback = true;
    assert(!route.observe_stock() && route.hud_source(source::hud_carplay) == source::hud_carplay);
    lose_readback = false;
    assert(route.observe_stock() && route.hud_source(source::hud_carplay) == source::unavailable);
    assert(route.restore() == Route::clean && journal == Route::none && changes == 3 && selections == 3);

    live = {24, 73, 33, false};
    assert(route.request(source::phone) == source::phone);
    binding = 33;
    assert(!route.observe_stock()); // the configured and active routes disagree
    live.window = 33;
    live.main_camera = true; // observation can retire ownership without writing
    assert(route.observe_stock() && route.hud_source(source::hud_android_auto) == source::unavailable);
    assert(route.restore() == Route::clean);
}

static void restore_known_binding() {
    reset();
    Route route = make_route();
    select_result = Route::unconfirmed;
    assert(route.request(source::phone) == source::unavailable);
    assert(route.held() && journal == Route::phone_owned && binding == 3);
    select_result = Route::acknowledged;
    assert(route.request(source::phone) == source::unavailable && changes == 1);
    assert(route.hud_source(source::hud_android_auto) == source::unavailable);
    assert(route.restore() == Route::restored && changes == 2 && selections == 2 && live.window == 33);
    assert(journal == Route::none && route.restore() == Route::clean);

    reset();
    route = make_route();
    fail_after_select = true;
    assert(route.request(source::phone) == source::unavailable && live.window == 3);
    fail_after_select = lose_readback = false;
    live.cluster = 75;
    Route replacement = make_route();
    assert(replacement.recover_previous() == Route::restored);
    assert(binding == 33 && live.cluster == 75 && changes == 2 && selections == 1);

    reset();
    route = make_route();
    camera_after_change = true;
    assert(route.request(source::phone) == source::unavailable && selections == 0);
    assert(route.restore() == Route::unresolved && changes == 1 && journal == Route::phone_owned);
    live.main_camera = false;
    live.main = 73; // independently unsafe, even with no camera window
    assert(route.restore() == Route::unresolved && changes == 1 && selections == 0);
    live.main = 24;
    camera_after_change = false;
    assert(route.restore() == Route::restored && live.window == 33 && changes == 2 && selections == 1);
}

static void unknown_mutations() {
    reset();
    Route route = make_route();
    change_result = Route::unconfirmed;
    apply_unconfirmed = true;
    assert(route.request(source::phone) == source::unavailable && binding == 3);
    assert(route.held() && journal == Route::claim_pending);
    assert(route.restore() == Route::unresolved && changes == 1 && selections == 0);
    Route replacement = make_route();
    assert(replacement.recover_previous() == Route::unresolved);
    assert(replacement.request(source::phone) == source::unavailable && changes == 1);
    binding = 33; // OEM leaves us a verified stock route
    assert(replacement.restore() == Route::restored && changes == 1 && selections == 0);

    reset();
    route = make_route();
    live.window = binding = 3;
    assert(route.request(source::query) == source::unavailable);
    assert(route.request(source::audi) == source::unavailable);
    assert(route.restore() == Route::clean && changes == 0);

    reset();
    route = make_route();
    assert(route.request(source::phone) == source::phone);
    select_result = Route::unconfirmed;
    assert(route.request(source::audi) == source::unavailable && journal == Route::select_pending);
    live.window = 33; // gs can already list the stock windows after DC
    assert(route.restore() == Route::unresolved && changes == 2 && selections == 2);
    live.cluster = 75;
    assert(route.restore() == Route::restored && changes == 2 && selections == 2);

    reset();
    route = make_route();
    assert(route.request(source::phone) == source::phone);
    select_result = Route::unconfirmed;
    assert(route.request(source::audi) == source::unavailable && journal == Route::select_pending);
    select_result = Route::acknowledged;
    assert(binding == 33 && live.window == 3); // positive mismatch authorizes one guarded SC
    assert(route.restore() == Route::restored && changes == 2 && selections == 3 && live.window == 33);

    reset();
    route = make_route();
    assert(route.request(source::phone) == source::phone);
    change_result = Route::unconfirmed;
    assert(route.request(source::audi) == source::unavailable && binding == 3);
    assert(route.restore() == Route::unresolved && changes == 2 && selections == 1);
    binding = 33; // fresh inventory resolves DC, and no stock SC was started
    assert(route.restore() == Route::restored && changes == 2 && selections == 2);

    reset();
    route = make_route();
    fail_record = true;
    assert(route.request(source::phone) == source::unavailable && changes == 0);
    assert(route.restore() == Route::clean);
}

static void carplay_preference() {
    unsigned long long generation = 0;
    const char* same = "gen2=1\ncontrol_session=41\ncommand_ready=1\nprojection_desired=1\n"
                       "stream_gen=12\ncodec_gen=22\nconsumer_gen=24\n";
    assert(source::carplay_session(same, generation) && generation == 41);
    assert(source::carplay_start(41, true, generation) == source::keep_audi);
    assert(source::carplay_start(0, true, generation) == source::select_phone); // no explicit choice
    assert(source::carplay_start(41, false, 0) == source::wait_for_session);
    assert(!source::carplay_session(
        "gen2=1\ncontrol_session=41\ncommand_ready=1\nprojection_desired=1", generation));
    assert(source::carplay_session(
        "gen2=1\ncontrol_session=41\ncommand_ready=0\nprojection_desired=0\n", generation));
    assert(source::carplay_start(41, true, generation) == source::wait_for_session); // teardown
    assert(source::carplay_session(
        "gen2=1\ncontrol_session=42\ncommand_ready=1\nprojection_desired=1\n", generation));
    assert(source::carplay_start(41, true, generation) == source::select_phone); // new session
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
    char missing_main[] = "number of displays: 2\n display 0:\n context id: 24\n"
                          " display 1:\n context id: 73\n 33 (Map)\n";
    assert(!source::parse_view(missing_main, view));
    char inventory[] = "displaymanager knows 2 contexts:\n 73 | 0\n 3 (Phone)\n 75 | 0\n 33 (Map)\n";
    assert(source::context_window(inventory, 73) == 3);
    if (argc == 3) {
        auto gs = load(argv[1]);
        auto gc = load(argv[2]);
        assert(source::parse_view(gs.data(), view));
        assert(source::observed(view, 73, 33, 3) == source::audi);
        assert(source::context_window(gc.data(), 73) == 33);
    }

    selections_and_oem_replacement();
    restore_known_binding();
    unknown_mutations();
    carplay_preference();
    puts("PASS: private source guards, partial and unknown routing, HUD ownership, CarPlay session preference");
}
