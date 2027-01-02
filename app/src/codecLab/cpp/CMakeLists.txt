cmake_minimum_required(VERSION 3.22)
project(spectrum_codecs C CXX)
include(FetchContent)

# Fetch source only. Neither upstream's build scripts nor its Android hooks are used.
FetchContent_Populate(ssc
    URL https://codeload.github.com/wxxsfxyzm/CodecInjector/zip/a2d652fb3ed250c07eb32a8f50f5693cbced2f9d
    URL_HASH SHA256=fca0419a34e87ece1f8da14f0b5417e6f5a6c8347f43f98c70beb3055bc0ffe5)
FetchContent_Populate(l2hc
    URL https://codeload.github.com/LostMyMind/l2hc-android-cleanroom/zip/0f79e6a105c1018a8b03587c85ab3a97442ef2f9
    URL_HASH SHA256=f436582d312c171f72c3fd702cbd2b702cd37feb1065d5c5f5ed77551ad5221b)

set(opus ${ssc_SOURCE_DIR}/third_party/opus)
set(open ${ssc_SOURCE_DIR}/codec-ssc/src/main/cpp/open)
set(native ${l2hc_SOURCE_DIR}/l2hc-native)
file(GLOB celt ${opus}/celt/*.c)
add_library(ssc_encoder STATIC ${celt} ${open}/ssc_format.c ${open}/ssc_open_encoder.c)
target_include_directories(ssc_encoder PRIVATE ${opus}/include ${opus}/celt PUBLIC ${open})
target_compile_definitions(ssc_encoder PRIVATE OPUS_BUILD CUSTOM_MODES VAR_ARRAYS HAVE_LRINTF SSC_FORMAT)
set_target_properties(ssc_encoder PROPERTIES POSITION_INDEPENDENT_CODE ON C_VISIBILITY_PRESET hidden)

add_library(spectrum_codecs SHARED encoder.c ${native}/src/l2hc_native.c)
target_include_directories(spectrum_codecs PRIVATE ${native}/src)
target_link_libraries(spectrum_codecs PRIVATE ssc_encoder m)
set_target_properties(spectrum_codecs PROPERTIES C_VISIBILITY_PRESET hidden)
if(ANDROID)
    # Vector module side: the ColorOS 17 A2DP codec registry and L2HC plugin of HuaweiPods-ColorOS,
    # with CodecInjector's SSC plugin. Its hooks run only inside com.android.bluetooth.
    FetchContent_Populate(colorpods
        URL https://codeload.github.com/ByteJuno/HuaweiPods-ColorOS/zip/69324ef75203f0245b66295a480353aec35099ff
        URL_HASH SHA256=a912b3960aa88226e8d1fc3c7c355f3eddb5f11a012e5aa819afba31e8099162)
    set(hp ${colorpods_SOURCE_DIR}/app/src/main/cpp)
    set(sscp ${ssc_SOURCE_DIR}/codec-ssc/src/main/cpp)
    set(patched ${CMAKE_BINARY_DIR}/patched)
    # Copies a source file with exact text replacements; fails if any replacement does not match.
    function(patch_source src dst)
        file(READ ${src} text)
        set(pairs ${ARGN})
        while(pairs)
            list(POP_FRONT pairs from to)
            string(FIND "${text}" "${from}" at)
            if(at EQUAL -1)
                message(FATAL_ERROR "${src}: '${from}' not found")
            endif()
            string(REPLACE "${from}" "${to}" text "${text}")
        endwhile()
        file(WRITE ${dst} "${text}")
    endfunction()
    patch_source(${sscp}/ssc_codec.cpp ${patched}/ssc_codec.cpp
        "        port::spatial().process(rendered, kSamplesPerChannel);\n" ""
        "        if (first(&spatial_logs, 1U)) info(\"spatial_process\", port::spatial().running(), samples);\n" ""
        "    info(\"dolby_started\", port::spatial().start(rate, kSamplesPerChannel), uhq);\n" ""
        "    port::spatial().stop();\n" "")
    # Vector runs native_init before the process is renamed, so the cmdline check always fails;
    # BtCodecs only loads this library in com.android.bluetooth.
    patch_source(${hp}/core/stack.cpp ${patched}/stack.cpp
        "if (!port::target_process() || !api) return nullptr;" "if (!api) return nullptr;")
    # bt/codecs.cpp decides the places in the stack.
    patch_source(${sscp}/ssc_codec_state.cpp ${patched}/ssc_codec_state.cpp
        "#include \"codec_object.h\"" "#include \"codec_object.h\"\n#include \"slots.h\""
        "offset, 18, rates" "offset, spectrum_ssc_slot, rates")
    patch_source(${hp}/l2hc/l2hc_codec_state.cpp ${patched}/l2hc_codec_state.cpp
        "#include \"codec_object.h\"" "#include \"codec_object.h\"\n#include \"slots.h\""
        "offset, kIndex, rates" "offset, spectrum_l2hc_slot, rates")

    add_library(spectrum_bt SHARED
        bt/codecs.cpp
        ${native}/src/l2hc_native.c
        ${patched}/stack.cpp ${hp}/core/codec_registry.cpp ${hp}/core/factory.cpp
        ${hp}/core/registration.cpp ${hp}/core/vendor_dispatch.cpp ${hp}/core/elf_symbols.cpp
        ${hp}/l2hc/l2hc_codec.cpp ${hp}/l2hc/l2hc_codec_info.cpp ${patched}/l2hc_codec_state.cpp
        ${hp}/l2hc/l2hc_codec_table.cpp ${hp}/l2hc/l2hc_interface.cpp ${hp}/l2hc/l2hc_packet.cpp
        ${hp}/l2hc/l2c_echo_protocol.cpp ${hp}/l2hc/l2c_echo_state.cpp ${hp}/l2hc/l2c_echo_rsp.cpp
        ${hp}/l2hc/l2c_echo_hook.cpp ${hp}/l2hc/l2c_sdp_forge.cpp
        ${patched}/ssc_codec.cpp ${patched}/ssc_codec_state.cpp
        ${sscp}/ssc_negotiation.cpp ${sscp}/ssc_frame.cpp ${sscp}/ssc_bitrate.cpp
        ${sscp}/ssc_packet.cpp ${sscp}/ssc_interface.cpp)
    add_library(xz_embedded STATIC
        ${hp}/xz-embedded/linux/lib/xz/xz_crc32.c ${hp}/xz-embedded/linux/lib/xz/xz_crc64.c
        ${hp}/xz-embedded/linux/lib/xz/xz_dec_stream.c ${hp}/xz-embedded/linux/lib/xz/xz_dec_lzma2.c)
    target_include_directories(xz_embedded PUBLIC ${hp}/xz-embedded/linux/include/linux ${hp}/xz-embedded/userspace)
    target_compile_definitions(xz_embedded PUBLIC XZ_USE_CRC64 XZ_DEC_ANY_CHECK)
    set_target_properties(xz_embedded PROPERTIES POSITION_INDEPENDENT_CODE ON C_VISIBILITY_PRESET hidden)
    target_include_directories(spectrum_bt PRIVATE bt ${hp}/core ${hp}/l2hc ${sscp} ${native}/src)
    target_compile_features(spectrum_bt PRIVATE cxx_std_20)
    target_compile_options(spectrum_bt PRIVATE $<$<COMPILE_LANGUAGE:CXX>:-fno-exceptions -fno-rtti>)
    set_target_properties(spectrum_bt PROPERTIES C_VISIBILITY_PRESET hidden CXX_VISIBILITY_PRESET hidden
        LIBRARY_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/jniLibs/${ANDROID_ABI})
    target_link_options(spectrum_bt PRIVATE -Wl,--gc-sections -Wl,--strip-all
        -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/bt/exports.map)
    target_link_libraries(spectrum_bt PRIVATE ssc_encoder xz_embedded log dl m)
    configure_file(${colorpods_SOURCE_DIR}/LICENSE ${CMAKE_BINARY_DIR}/assets/licenses/HuaweiPods-ColorOS-GPL-3.0.txt COPYONLY)

    set_target_properties(spectrum_codecs PROPERTIES LIBRARY_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/jniLibs/${ANDROID_ABI})
    # The app's library, not spectrum_bt: that one starts its hooks as soon as it is loaded.
    target_sources(spectrum_codecs PRIVATE bt/layout.cpp ${hp}/core/elf_symbols.cpp)
    target_include_directories(spectrum_codecs PRIVATE ${hp}/core)
    target_link_libraries(spectrum_codecs PRIVATE xz_embedded)
    target_compile_features(spectrum_codecs PRIVATE cxx_std_20)
    target_compile_options(spectrum_codecs PRIVATE $<$<COMPILE_LANGUAGE:CXX>:-fno-exceptions -fno-rtti -fno-threadsafe-statics>)
    set_target_properties(spectrum_codecs PROPERTIES CXX_VISIBILITY_PRESET hidden)
    target_link_options(spectrum_codecs PRIVATE -Wl,--gc-sections -Wl,--strip-all)
    set(notice ${CMAKE_BINARY_DIR}/assets/licenses)
    configure_file(${ssc_SOURCE_DIR}/LICENSE ${notice}/CodecInjector-GPL-3.0.txt COPYONLY)
    configure_file(${ssc_SOURCE_DIR}/THIRD_PARTY_NOTICES.md ${notice}/CodecInjector-NOTICES.md COPYONLY)
    configure_file(${opus}/COPYING ${notice}/Opus.txt COPYONLY)
    configure_file(${ssc_SOURCE_DIR}/third_party/xz-embedded/COPYING ${notice}/XZ-Embedded.txt COPYONLY)
    configure_file(${l2hc_SOURCE_DIR}/LICENSE ${notice}/L2HC-Android.txt COPYONLY)
    configure_file(${native}/LICENSE ${notice}/L2HC-native.txt COPYONLY)
else()
    find_package(JNI REQUIRED)
    target_include_directories(spectrum_codecs PRIVATE ${JNI_INCLUDE_DIRS})
    if(WIN32)
        set_target_properties(spectrum_codecs PROPERTIES PREFIX "")
    endif()
endif()
