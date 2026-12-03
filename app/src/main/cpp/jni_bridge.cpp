// JNI entry points for NativeDecoder.kt. A handle is a pointer to an open decoder plus a
// small buffer, so that Java can read any number of bytes, not only whole frames.
#include <jni.h>
#include <unistd.h>

#include <algorithm>
#include <vector>

#include "decoder.h"

namespace {

// Must match NativeDecoder.Kind in Kotlin.
constexpr int kKindModule = 1;
constexpr int kKindFlac = 2;
constexpr int kKindSpeex = 3;

constexpr int64_t kChunkFrames = 4096;

struct Handle {
    std::unique_ptr<bap::Decoder> decoder;
    std::vector<uint8_t> buffer;
    size_t bufferPos = 0;
    size_t bufferEnd = 0;
};

Handle *toHandle(jlong handle) { return reinterpret_cast<Handle *>(handle); }

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_ferhatozcelik_jetpackcomposetemplate_playback_NativeDecoder_nativeOpen(JNIEnv *, jclass, jint kind,
                                                                               jint fd) {
    // The decoder keeps its own copy of the descriptor, so the caller may close its one.
    int ownFd = dup(fd);
    if (ownFd < 0) return 0;
    std::unique_ptr<bap::Decoder> decoder;
    switch (kind) {
        case kKindModule: decoder = bap::openModuleDecoder(ownFd); break;
        case kKindFlac: decoder = bap::openFlacDecoder(ownFd); break;
        case kKindSpeex: decoder = bap::openSpeexDecoder(ownFd); break;
        default: close(ownFd); return 0;
    }
    if (decoder == nullptr) return 0;
    auto *handle = new Handle();
    handle->buffer.resize(static_cast<size_t>(kChunkFrames * decoder->format().frameBytes()));
    handle->decoder = std::move(decoder);
    return reinterpret_cast<jlong>(handle);
}

// Returns {sampleRate, channels, bitsPerSample, isFloat}.
JNIEXPORT jintArray JNICALL
Java_com_ferhatozcelik_jetpackcomposetemplate_playback_NativeDecoder_nativeFormat(JNIEnv *env, jclass,
                                                                                 jlong handle) {
    const bap::PcmFormat &f = toHandle(handle)->decoder->format();
    jint values[4] = {f.sampleRate, f.channels, f.bitsPerSample, f.isFloat ? 1 : 0};
    jintArray result = env->NewIntArray(4);
    if (result != nullptr) env->SetIntArrayRegion(result, 0, 4, values);
    return result;
}

JNIEXPORT jlong JNICALL
Java_com_ferhatozcelik_jetpackcomposetemplate_playback_NativeDecoder_nativeTotalFrames(JNIEnv *, jclass,
                                                                                      jlong handle) {
    return toHandle(handle)->decoder->totalFrames();
}

JNIEXPORT jboolean JNICALL
Java_com_ferhatozcelik_jetpackcomposetemplate_playback_NativeDecoder_nativeSeek(JNIEnv *, jclass,
                                                                               jlong handle, jlong frame) {
    Handle *h = toHandle(handle);
    h->bufferPos = h->bufferEnd = 0;
    return h->decoder->seek(frame) ? JNI_TRUE : JNI_FALSE;
}

// Copies up to length decoded bytes into array. Returns the count, 0 at the end, -1 on error.
JNIEXPORT jint JNICALL
Java_com_ferhatozcelik_jetpackcomposetemplate_playback_NativeDecoder_nativeRead(JNIEnv *env, jclass,
                                                                               jlong handle, jbyteArray array,
                                                                               jint offset, jint length) {
    Handle *h = toHandle(handle);
    if (h->bufferPos == h->bufferEnd) {
        int64_t frames = h->decoder->read(h->buffer.data(), kChunkFrames);
        if (frames < 0) return -1;
        h->bufferPos = 0;
        h->bufferEnd = static_cast<size_t>(frames * h->decoder->format().frameBytes());
        if (h->bufferEnd == 0) return 0;
    }
    auto n = static_cast<jint>(std::min<size_t>(static_cast<size_t>(length), h->bufferEnd - h->bufferPos));
    env->SetByteArrayRegion(array, offset, n, reinterpret_cast<const jbyte *>(h->buffer.data() + h->bufferPos));
    h->bufferPos += static_cast<size_t>(n);
    return n;
}

JNIEXPORT void JNICALL
Java_com_ferhatozcelik_jetpackcomposetemplate_playback_NativeDecoder_nativeClose(JNIEnv *, jclass,
                                                                                jlong handle) {
    delete toHandle(handle);
}

}  // extern "C"
