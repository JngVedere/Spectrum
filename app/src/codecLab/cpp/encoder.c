#include <jni.h>
#include <stdint.h>
#include "ssc_open.h"
#include "l2hc_native.h"

#define SSC_ID  0x01030075ffLL
#define L2HC_ID 0x4c37027dffLL

// The upstream encoders do not take a destination capacity. Only allow known profiles.
static int frame_size(jlong id, int hz, int kbps) {
    if (id == SSC_ID && hz == 48000) {
        switch (kbps) { case 88: return 224; case 128: return 324; case 192: return 484; }
    } else if (id == SSC_ID && hz == 96000) {
        switch (kbps) { case 152: return 174; case 291: return 330; case 584: return 660; }
    } else if (id == L2HC_ID && hz == 48000 && (kbps == 320 || kbps == 640 || kbps == 960)) {
        return kbps * 10 / 8;
    }
    return 0;
}

JNIEXPORT jbyteArray JNICALL Java_dev_opd_spectrum_NativeCodecs_encode(
        JNIEnv *env, jclass cls, jlong id, jint hz, jint kbps, jbyteArray pcm) {
    (void)cls;
    const int bytes = frame_size(id, hz, kbps);
    if (!bytes || !pcm) return NULL;
    const int stride = (id == SSC_ID ? SSC_OPEN_FRAME : 480) * 2 * 3;
    const int length = (*env)->GetArrayLength(env, pcm);
    const int count = length / stride;
    if (count < 1 || count > 256 || length % stride) return NULL;
    jbyteArray result = (*env)->NewByteArray(env, count * bytes);
    if (!result) return NULL;

    void *encoder;
    int32_t error = 0;
    if (id == SSC_ID) {
        // Ordinary SSC uses 44100 as its mode selector even for 48 kHz PCM.
        encoder = ssc_open_create(hz == 96000 ? 96000 : 44100, 2, 24, &error);
    } else {
        const L2hcEncParam param = {48000, 24, 2, 480, (int16_t)kbps};
        encoder = l2hc_native_create();
        if (encoder) error = l2hc_native_set_param(encoder, &param);
    }
    if (!encoder) return NULL;
    uint8_t input[SSC_OPEN_FRAME * 6], frame[4096];
    int32_t samples[SSC_OPEN_FRAME * 2];
    for (int i = 0; !error && i < count; ++i) {
        (*env)->GetByteArrayRegion(env, pcm, i * stride, stride, (jbyte *)input);
        if ((*env)->ExceptionCheck(env)) { error = -1; break; }
        if (id == SSC_ID) {
            for (int j = 0; j < SSC_OPEN_FRAME * 2; ++j) {
                const uint8_t *p = input + j * 3;
                samples[j] = p[0] + 256 * p[1] + 65536 * (int8_t)p[2];
            }
            error = ssc_open_encode(encoder, samples, SSC_OPEN_FRAME, frame, kbps * 1000) != bytes;
        } else {
            uint32_t size = 0;
            error = l2hc_native_encode(encoder, input, stride, frame, &size) || size != (uint32_t)bytes;
        }
        if (!error) {
            (*env)->SetByteArrayRegion(env, result, i * bytes, bytes, (const jbyte *)frame);
            if ((*env)->ExceptionCheck(env)) error = -1;
        }
    }
    if (id == SSC_ID) ssc_open_destroy(encoder);
    else l2hc_native_destroy(encoder);
    return error ? NULL : result;
}
