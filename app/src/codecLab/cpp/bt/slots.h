#pragma once

#include <stdint.h>

// Places of the two codecs in the stack. CMakeLists.txt points their state files here; CodecSlots.java has the same rule.
extern int32_t spectrum_ssc_slot, spectrum_l2hc_slot;
