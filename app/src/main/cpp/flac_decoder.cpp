// FLAC beyond what Android's own decoder accepts (above 24-bit or 192 kHz), via libFLAC.
//
// Samples are kept at full resolution: 17 to 24-bit audio is written as packed 24-bit and
// 25 to 32-bit audio as 32-bit, shifted up so the most significant bit stays in place.
#include <algorithm>
#include <cstring>
#include <vector>

#include <FLAC/stream_decoder.h>

#include "decoder.h"
#include "fd_reader.h"

namespace bap {
namespace {

class FlacDecoder final : public Decoder {
public:
    explicit FlacDecoder(int fd) : reader_(fd) {}

    ~FlacDecoder() override {
        if (decoder_ != nullptr) {
            FLAC__stream_decoder_finish(decoder_);
            FLAC__stream_decoder_delete(decoder_);
        }
    }

    bool open() {
        decoder_ = FLAC__stream_decoder_new();
        if (decoder_ == nullptr) return false;
        FLAC__stream_decoder_set_md5_checking(decoder_, false);
        if (FLAC__stream_decoder_init_stream(decoder_, readCallback, seekCallback, tellCallback,
                                             lengthCallback, eofCallback, writeCallback,
                                             metadataCallback, errorCallback, this) !=
            FLAC__STREAM_DECODER_INIT_STATUS_OK) {
            return false;
        }
        return FLAC__stream_decoder_process_until_end_of_metadata(decoder_) && sourceBits_ > 0 &&
               totalFrames_ > 0;
    }

    bool seek(int64_t frame) override {
        pending_.clear();
        pendingPos_ = 0;
        if (frame >= totalFrames_) {
            atEnd_ = true;
            return true;
        }
        atEnd_ = false;
        if (FLAC__stream_decoder_seek_absolute(decoder_, static_cast<FLAC__uint64>(frame))) return true;
        // A failed seek leaves the decoder in an error state; flushing makes it usable again.
        pending_.clear();
        pendingPos_ = 0;
        FLAC__stream_decoder_flush(decoder_);
        return false;
    }

    int64_t read(uint8_t *out, int64_t maxFrames) override {
        const size_t frameBytes = static_cast<size_t>(format_.frameBytes());
        const size_t wanted = static_cast<size_t>(maxFrames) * frameBytes;
        size_t written = 0;
        while (written < wanted) {
            if (pendingPos_ == pending_.size()) {
                pending_.clear();
                pendingPos_ = 0;
                if (atEnd_) break;
                if (FLAC__stream_decoder_get_state(decoder_) == FLAC__STREAM_DECODER_END_OF_STREAM) {
                    atEnd_ = true;
                    break;
                }
                if (!FLAC__stream_decoder_process_single(decoder_)) {
                    return written > 0 ? static_cast<int64_t>(written / frameBytes) : -1;
                }
                continue;
            }
            size_t n = std::min(wanted - written, pending_.size() - pendingPos_);
            std::memcpy(out + written, pending_.data() + pendingPos_, n);
            pendingPos_ += n;
            written += n;
        }
        return static_cast<int64_t>(written / frameBytes);
    }

private:
    static FlacDecoder *self(void *clientData) { return static_cast<FlacDecoder *>(clientData); }

    static FLAC__StreamDecoderReadStatus readCallback(const FLAC__StreamDecoder *, FLAC__byte buffer[],
                                                      size_t *bytes, void *clientData) {
        int64_t n = self(clientData)->reader_.read(buffer, static_cast<int64_t>(*bytes));
        if (n < 0) return FLAC__STREAM_DECODER_READ_STATUS_ABORT;
        *bytes = static_cast<size_t>(n);
        return n == 0 ? FLAC__STREAM_DECODER_READ_STATUS_END_OF_STREAM
                      : FLAC__STREAM_DECODER_READ_STATUS_CONTINUE;
    }

    static FLAC__StreamDecoderSeekStatus seekCallback(const FLAC__StreamDecoder *, FLAC__uint64 offset,
                                                      void *clientData) {
        return self(clientData)->reader_.seek(static_cast<int64_t>(offset))
                       ? FLAC__STREAM_DECODER_SEEK_STATUS_OK
                       : FLAC__STREAM_DECODER_SEEK_STATUS_ERROR;
    }

    static FLAC__StreamDecoderTellStatus tellCallback(const FLAC__StreamDecoder *, FLAC__uint64 *offset,
                                                      void *clientData) {
        *offset = static_cast<FLAC__uint64>(self(clientData)->reader_.position());
        return FLAC__STREAM_DECODER_TELL_STATUS_OK;
    }

    static FLAC__StreamDecoderLengthStatus lengthCallback(const FLAC__StreamDecoder *,
                                                          FLAC__uint64 *length, void *clientData) {
        int64_t size = self(clientData)->reader_.size();
        if (size < 0) return FLAC__STREAM_DECODER_LENGTH_STATUS_UNSUPPORTED;
        *length = static_cast<FLAC__uint64>(size);
        return FLAC__STREAM_DECODER_LENGTH_STATUS_OK;
    }

    static FLAC__bool eofCallback(const FLAC__StreamDecoder *, void *clientData) {
        return self(clientData)->reader_.atEnd();
    }

    static void metadataCallback(const FLAC__StreamDecoder *, const FLAC__StreamMetadata *metadata,
                                 void *clientData) {
        if (metadata->type != FLAC__METADATA_TYPE_STREAMINFO) return;
        FlacDecoder *d = self(clientData);
        const auto &info = metadata->data.stream_info;
        d->sourceBits_ = static_cast<int>(info.bits_per_sample);
        int container = d->sourceBits_ <= 16 ? 16 : d->sourceBits_ <= 24 ? 24 : 32;
        d->format_ = {static_cast<int>(info.sample_rate), static_cast<int>(info.channels), container, false};
        d->totalFrames_ = static_cast<int64_t>(info.total_samples);
    }

    static FLAC__StreamDecoderWriteStatus writeCallback(const FLAC__StreamDecoder *, const FLAC__Frame *frame,
                                                        const FLAC__int32 *const buffer[], void *clientData) {
        FlacDecoder *d = self(clientData);
        const int channels = d->format_.channels;
        const int bytes = d->format_.bitsPerSample / 8;
        const int shift = d->format_.bitsPerSample - static_cast<int>(frame->header.bits_per_sample);
        const unsigned blockSize = frame->header.blocksize;
        if (static_cast<int>(frame->header.channels) != channels || shift < 0) {
            return FLAC__STREAM_DECODER_WRITE_STATUS_ABORT;
        }
        size_t start = d->pending_.size();
        d->pending_.resize(start + static_cast<size_t>(blockSize) * channels * bytes);
        uint8_t *dst = d->pending_.data() + start;
        for (unsigned i = 0; i < blockSize; i++) {
            for (int c = 0; c < channels; c++) {
                // Shift as unsigned so a negative sample's sign bit moves up without overflow.
                uint32_t v = static_cast<uint32_t>(buffer[c][i]) << shift;
                for (int b = 0; b < bytes; b++) *dst++ = static_cast<uint8_t>(v >> (8 * b));
            }
        }
        return FLAC__STREAM_DECODER_WRITE_STATUS_CONTINUE;
    }

    static void errorCallback(const FLAC__StreamDecoder *, FLAC__StreamDecoderErrorStatus, void *) {
        // A damaged frame is skipped by libFLAC; playback simply continues with the next one.
    }

    FdReader reader_;
    FLAC__StreamDecoder *decoder_ = nullptr;
    int sourceBits_ = 0;
    std::vector<uint8_t> pending_;
    size_t pendingPos_ = 0;
    bool atEnd_ = false;
};

}  // namespace

std::unique_ptr<Decoder> openFlacDecoder(int fd) {
    auto decoder = std::make_unique<FlacDecoder>(fd);
    if (!decoder->open()) return nullptr;
    return decoder;
}

}  // namespace bap
