// Codecs Spectrum adds to the OPD2515 Bluetooth stack, plus the two pieces that differ from the
// upstream plugins: Huawei's libl2hcV2.so is replaced by the MIT clean-room encoder, and the SSC
// codec table uses ColorOS 17's 12-slot A2dpCodecConfig vtable.

#include <stdio.h>
#include <string.h>
#include <sys/system_properties.h>

#include "l2hc_codec.h"
#include "l2hc_codec_state.h"
#include "l2hc_native.h"
#include "l2hc_vendor.h"
#include "port_api.h"
#include "slots.h"
#include "ssc_codec.h"
#include "ssc_codec_state.h"
#include "ssc_codec_table.h"

// On unless Spectrum saved 0; BtCodecs reads the same properties.
static bool enabled(const char* property) {
    char value[PROP_VALUE_MAX]{};
    __system_property_get(property, value);
    return strcmp(value, "0") != 0;
}

int32_t spectrum_ssc_slot = 15, spectrum_l2hc_slot = 14;

static bool free_slot(int slot) { return slot >= 8 && slot <= 15; }

static void read_slots() {
    char value[PROP_VALUE_MAX]{};
    int ssc = 0, l2hc = 0;
    __system_property_get("persist.spectrum.bt.slots", value);
    if (sscanf(value, "%d,%d", &ssc, &l2hc) != 2 || !free_slot(ssc) || !free_slot(l2hc) || ssc == l2hc) return;
    spectrum_ssc_slot = ssc;
    spectrum_l2hc_slot = l2hc;
}

void port_codecs(const port::CodecPlugin* const** codecs, size_t* count) {
    static const port::CodecPlugin* kCodecs[2];
    static port::CodecPlugin l2hc_codec = *l2hc::plugin(), ssc_codec = *ssc::plugin();
    read_slots();
    l2hc_codec.index = spectrum_l2hc_slot;
    ssc_codec.index = spectrum_ssc_slot;
    *count = 0;
    if (enabled("persist.spectrum.bt.l2hc")) kCodecs[(*count)++] = &l2hc_codec;
    if (enabled("persist.spectrum.bt.ssc")) kCodecs[(*count)++] = &ssc_codec;
    // The clean-room encoder is noisy at 96 kHz upstream; start every L2HC link at 48 kHz.
    l2hc::set_rate_preference(48000);
    port::note_preferred_rate(48000);
    *codecs = kCodecs;
}

namespace l2hc {
namespace {
l2hc_native_t encoder;
uint32_t frame_bytes;
}  // namespace

bool vendor_open() {
    if (!encoder) encoder = l2hc_native_create();
    if (!encoder) port::info("l2hc_vendor_unavailable", 0, 0);
    return encoder != nullptr;
}

void vendor_close() {
    if (encoder) l2hc_native_destroy(encoder);
    encoder = nullptr;
    frame_bytes = 0;
}

bool vendor_configure(uint32_t rate, int bits, int channels, int frame, int bitrate) {
    // Only the profile CodecProbe checks: 48 kHz, 24-bit stereo, 10 ms frames.
    if (!encoder || rate != 48000 || bits != 24 || channels != 2 || frame != 480 || bitrate <= 0 ||
        bitrate > 1120) {
        port::info("l2hc_vendor_reject", static_cast<int>(rate), bitrate);
        return false;
    }
    const L2hcEncParam param{rate, 24, 2, 480, static_cast<int16_t>(bitrate)};
    if (l2hc_native_set_param(encoder, &param) != 0) return false;
    frame_bytes = static_cast<uint32_t>(bitrate) * 10 / 8;
    port::info("l2hc_vendor_config", static_cast<int>(rate), bitrate);
    return true;
}

int vendor_encode(const uint8_t* pcm, uint32_t bytes, uint8_t* out, uint32_t capacity) {
    // The encoder writes frame_bytes without taking a capacity; check before it runs.
    if (!encoder || !frame_bytes || frame_bytes > capacity || bytes != 480 * 2 * 3) return -1;
    uint32_t size = 0;
    if (l2hc_native_encode(encoder, pcm, bytes, out, &size) != 0 || size != frame_bytes) return -1;
    return static_cast<int>(size);
}

bool vendor_ready() { return encoder != nullptr; }
}  // namespace l2hc

namespace ssc {
namespace {
int32_t bitrate(const void*) { return 192000; }
bool no_marker(const void*) { return false; }
bool no_offload_extension(const void*) { return false; }
void no_abr_blacklist(void*, uint8_t) {}
void no_hdt_status(void*, bool) {}
void no_lossless_status(void*, bool) {}
void debug(void*, int32_t) {}
}  // namespace

CodecTable make_ssc_codec_table(void (*destroy)(void*), void (*delete_object)(void*)) {
    return {destroy,          delete_object,    bitrate,
            no_marker,        no_offload_extension,
            no_abr_blacklist, no_hdt_status,    no_lossless_status,
            select_ssc_codec, set_ssc_peer_capability, init_ssc_codec, debug};
}
}  // namespace ssc
