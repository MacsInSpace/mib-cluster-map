/* Linux HOST test: compile with -D_GNU_SOURCE -ffunction-sections
 * -fdata-sections -Wl,--gc-sections to discard unrelated QNX hooks. */
#include <assert.h>
#include "../src/video_sink_hook.c"

static gal_secondary_config config;

const gal_secondary_config *gal_hook_config(void)
{
    return &config;
}

void gal_hook_logf(const char *format, ...)
{
    (void)format;
}

int main(void)
{
    static const unsigned char ui[] = {
        0x5a, 22, 0x0a, 4, 8, 91, 16, 91,
        0x12, 6, 24, 0xb4, 1, 32, 0xb4, 1,
        0x1a, 6, 24, 0xb4, 1, 32, 0xb4, 1,
    };
    /* A MediaSink with a VideoConfiguration carrying the legacy margin. */
    static const unsigned char sink[] = {0x22, 3, 0x20, 0xb6, 1};
    unsigned char vconf[96] = {0};
    unsigned char result[96];
    discovery_rewrite_stats stats = {0};
    pb_out out = {result, 0, sizeof result, 0};

    config.width = 800;
    config.height = 480;
    config.margin_height = 182;
    config.ui_config_payload_len = sizeof ui;
    memcpy(config.ui_config_payload, ui, sizeof ui);
    g_receiver = &k_receiver_p4521;
    store_u32(vconf, 0x1c, 15);

    apply_video_config_insets(vconf, &config, "host");
    assert(g_ui_config_deferred_to_wire && load_u32(vconf, 0x18) == 0);
    assert(rewrite_media_sink(sink, sizeof sink, 1, &out, &stats) == 0);
    assert(out.len == sizeof sink + sizeof ui);
    assert(result[0] == 0x22 && result[1] == 3 + sizeof ui);
    assert(memcmp(result + 2, sink + 2, 3) == 0);
    assert(memcmp(result + sizeof sink, ui, sizeof ui) == 0);

    out.len = 0;
    assert(rewrite_media_sink(sink, sizeof sink, 0, &out, &stats) == 0);
    assert(out.len == sizeof sink && memcmp(result, sink, sizeof sink) == 0);

    config.ui_config_payload_len = 0;
    config.insets_top = config.insets_bottom = 40;
    config.insets_left = config.insets_right = 127;
    apply_video_config_insets(vconf, &config, "ordinary insets");
    assert(!g_ui_config_deferred_to_wire && load_u32(vconf, 0x18) == 12);
    puts("PASS: explicit UI config on 800x480; MAIN and ordinary insets preserved");
    return 0;
}
