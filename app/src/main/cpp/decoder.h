// Common interface of the native decoders. Each one turns a file that Android cannot play
// (or cannot play at full resolution) into plain interleaved PCM, which the Kotlin side
// presents to ExoPlayer as a WAV stream.
#pragma once

#include <cstdint>
#include <memory>

namespace bap {

struct PcmFormat {
    int sampleRate = 0;
    int channels = 0;
    int bitsPerSample = 0;  // Container size: 16, 24 or 32.
    bool isFloat = false;   // 32-bit float when true, signed little-endian integers otherwise.

    int frameBytes() const { return channels * (bitsPerSample / 8); }
};

class Decoder {
public:
    virtual ~Decoder() = default;

    const PcmFormat &format() const { return format_; }

    // Length of the decoded audio in frames (one sample per channel).
    int64_t totalFrames() const { return totalFrames_; }

    // Positions the decoder so the next read starts at this frame.
    virtual bool seek(int64_t frame) = 0;

    // Decodes up to maxFrames frames into out. Returns the number of frames written,
    // 0 at the end of the stream, or a negative value on error.
    virtual int64_t read(uint8_t *out, int64_t maxFrames) = 0;

protected:
    PcmFormat format_;
    int64_t totalFrames_ = 0;
};

// Each factory takes ownership of fd and returns null if the file can't be decoded.
std::unique_ptr<Decoder> openModuleDecoder(int fd);
std::unique_ptr<Decoder> openFlacDecoder(int fd);
std::unique_ptr<Decoder> openSpeexDecoder(int fd);

}  // namespace bap
