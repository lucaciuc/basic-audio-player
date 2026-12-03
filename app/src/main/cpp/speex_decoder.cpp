// Speex in an Ogg container (.spx, and .ogg files that carry Speex), via libogg and libspeex.
//
// Speex was made for speech: 8, 16 or 32 kHz, mono or "intensity" stereo. The output is
// 16-bit PCM at the stream's own rate; the phone's mixer resamples it like any other track.
//
// Seeking uses the Ogg page headers. When the file opens, the 27-byte header of every page is
// read (not the audio) to note where it starts and how many packets end on it. Every Speex
// packet holds the same number of samples, so a seek restarts the decoder at the page holding
// the packet just before the target and discards the few samples in between. Positions are
// counted in decoded packets rather than taken from the pages' granule positions, because
// encoders disagree on how granule positions account for the codec delay.
#include <algorithm>
#include <cstring>
#include <vector>

#include <ogg/ogg.h>
#include <speex/speex.h>
#include <speex/speex_callbacks.h>
#include <speex/speex_header.h>
#include <speex/speex_stereo.h>

#include "decoder.h"
#include "fd_reader.h"

namespace bap {
namespace {

constexpr int kReadChunk = 8192;

struct PageInfo {
    int64_t offset;
    int64_t granule;       // Sample position at the end of the page; -1 if no packet ends on it.
    int64_t packetsEnded;  // Packets (headers included) that end on this page or earlier.
    bool continued;        // The page starts with the rest of a packet from the previous one.
};

uint32_t le32(const uint8_t *p) {
    return p[0] | (p[1] << 8) | (p[2] << 16) | (static_cast<uint32_t>(p[3]) << 24);
}

class SpeexDecoder final : public Decoder {
public:
    explicit SpeexDecoder(int fd) : reader_(fd) {
        ogg_sync_init(&sync_);
        speex_bits_init(&bits_);
    }

    ~SpeexDecoder() override {
        if (state_ != nullptr) speex_decoder_destroy(state_);
        if (stereo_ != nullptr) speex_stereo_state_destroy(stereo_);
        speex_bits_destroy(&bits_);
        if (streamInitialized_) ogg_stream_clear(&stream_);
        ogg_sync_clear(&sync_);
    }

    bool open() {
        if (!readHeader()) return false;
        buildPageIndex();
        // The last page's granule position marks where the encoder's padding starts.
        int64_t lastGranule = 0;
        for (const PageInfo &page : pages_) lastGranule = std::max(lastGranule, page.granule);
        const int64_t decodable = pages_.empty() ? 0 : audioPackets(pages_.back()) * samplesPerPacket() - lookahead_;
        totalFrames_ = lastGranule > 0 ? std::min(lastGranule, decodable) : decodable;
        return totalFrames_ > 0 && seek(0);
    }

    bool seek(int64_t frame) override {
        target_ = std::max<int64_t>(0, frame);
        // Decoded sample n (counting from the first audio packet) plays at n - lookahead.
        const int64_t targetSample = target_ + lookahead_;
        // Resume after the last page whose completed packets all come before the target.
        size_t resume = 0;
        for (size_t i = 0; i + 1 < pages_.size(); i++) {
            const int64_t done = audioPackets(pages_[i]);
            if (done <= 0) continue;
            if (done * samplesPerPacket() > targetSample) break;
            resume = i + 1;
        }
        if (resume == 0) {
            restartAt(0, 2 + extraHeaders_, -lookahead_);
            return true;
        }
        // A packet that straddles the two pages loses its first half, so decoding picks up
        // at the packet after it.
        int64_t firstPacket = audioPackets(pages_[resume - 1]) + (pages_[resume].continued ? 1 : 0);
        restartAt(pages_[resume].offset, 0, firstPacket * samplesPerPacket() - lookahead_);
        return true;
    }

    int64_t read(uint8_t *out, int64_t maxFrames) override {
        auto *dst = reinterpret_cast<int16_t *>(out);
        const size_t wanted = static_cast<size_t>(maxFrames) * format_.channels;
        size_t written = 0;
        while (written < wanted) {
            if (pendingPos_ == pending_.size()) {
                pending_.clear();
                pendingPos_ = 0;
                if (!decodeNextPacket()) break;
                continue;
            }
            size_t n = std::min(wanted - written, pending_.size() - pendingPos_);
            std::memcpy(dst + written, pending_.data() + pendingPos_, n * sizeof(int16_t));
            pendingPos_ += n;
            written += n;
        }
        return static_cast<int64_t>(written / format_.channels);
    }

private:
    // Reads the first packet, which describes the stream.
    bool readHeader() {
        ogg_packet packet;
        if (!nextPacket(packet, /*anySerial=*/true)) return false;
        SpeexHeader *header = speex_packet_to_header(reinterpret_cast<char *>(packet.packet),
                                                     static_cast<int>(packet.bytes));
        if (header == nullptr) return false;
        const int modeId = header->mode;
        const int channels = header->nb_channels;
        const int rate = header->rate;
        framesPerPacket_ = std::max(1, header->frames_per_packet);
        extraHeaders_ = std::max(0, header->extra_headers);
        speex_header_free(header);
        if (modeId < 0 || modeId >= SPEEX_NB_MODES || (channels != 1 && channels != 2) || rate <= 0) {
            return false;
        }
        mode_ = speex_lib_get_mode(modeId);
        format_ = {rate, channels, 16, false};
        resetDecoder();
        return true;
    }

    void buildPageIndex() {
        uint8_t header[27];
        uint8_t segments[255];
        int64_t offset = 0;
        int64_t packets = 0;
        while (reader_.readAt(offset, header, 27) == 27 && std::memcmp(header, "OggS", 4) == 0) {
            const int count = header[26];
            if (reader_.readAt(offset + 27, segments, count) != count) break;
            int64_t body = 0;
            for (int i = 0; i < count; i++) body += segments[i];
            const auto granule = static_cast<int64_t>(le32(header + 6) | (static_cast<uint64_t>(le32(header + 10)) << 32));
            if (static_cast<int>(le32(header + 14)) == serial_) {
                // A lacing value below 255 ends a packet.
                for (int i = 0; i < count; i++) packets += segments[i] < 255 ? 1 : 0;
                pages_.push_back({offset, granule, packets, (header[5] & 1) != 0});
            }
            offset += 27 + count + body;
        }
    }

    int64_t samplesPerPacket() const { return static_cast<int64_t>(framesPerPacket_) * frameSize_; }

    int64_t audioPackets(const PageInfo &page) const { return page.packetsEnded - (2 + extraHeaders_); }

    void resetDecoder() {
        if (state_ != nullptr) speex_decoder_destroy(state_);
        state_ = speex_decoder_init(mode_);
        int enhance = 1;
        int rate = format_.sampleRate;
        speex_decoder_ctl(state_, SPEEX_SET_ENH, &enhance);
        speex_decoder_ctl(state_, SPEEX_SET_SAMPLING_RATE, &rate);
        speex_decoder_ctl(state_, SPEEX_GET_FRAME_SIZE, &frameSize_);
        speex_decoder_ctl(state_, SPEEX_GET_LOOKAHEAD, &lookahead_);
        if (format_.channels == 2) {
            if (stereo_ == nullptr) stereo_ = speex_stereo_state_init();
            else speex_stereo_state_reset(stereo_);
            SpeexCallback callback{};
            callback.callback_id = SPEEX_INBAND_STEREO;
            callback.func = speex_std_stereo_request_handler;
            callback.data = stereo_;
            speex_decoder_ctl(state_, SPEEX_SET_HANDLER, &callback);
        }
        frame_.resize(static_cast<size_t>(frameSize_) * format_.channels);
    }

    void restartAt(int64_t offset, int headerPackets, int64_t position) {
        ogg_sync_reset(&sync_);
        if (streamInitialized_) ogg_stream_reset(&stream_);
        reader_.seek(offset);
        resetDecoder();
        headerPacketsLeft_ = headerPackets;
        position_ = position;
        pending_.clear();
        pendingPos_ = 0;
    }

    bool nextPacket(ogg_packet &packet, bool anySerial = false) {
        while (true) {
            if (streamInitialized_) {
                int result = ogg_stream_packetout(&stream_, &packet);
                if (result == 1) return true;
                if (result == -1) continue;  // Gap after a seek or damage: skip the partial packet.
            }
            ogg_page page;
            while (ogg_sync_pageout(&sync_, &page) != 1) {
                char *buffer = ogg_sync_buffer(&sync_, kReadChunk);
                int64_t n = reader_.read(buffer, kReadChunk);
                if (n <= 0) return false;
                ogg_sync_wrote(&sync_, static_cast<long>(n));
            }
            if (!streamInitialized_) {
                if (!anySerial) return false;
                serial_ = ogg_page_serialno(&page);
                ogg_stream_init(&stream_, serial_);
                streamInitialized_ = true;
            }
            if (ogg_page_serialno(&page) != serial_) continue;
            ogg_stream_pagein(&stream_, &page);
        }
    }

    // Decodes one packet into pending_. Returns false at the end of the stream.
    bool decodeNextPacket() {
        if (position_ >= totalFrames_) return false;
        ogg_packet packet;
        if (!nextPacket(packet)) return false;
        if (headerPacketsLeft_ > 0) {
            headerPacketsLeft_--;
            return true;
        }
        speex_bits_read_from(&bits_, reinterpret_cast<char *>(packet.packet), static_cast<int>(packet.bytes));
        for (int i = 0; i < framesPerPacket_; i++) {
            if (speex_decode_int(state_, &bits_, frame_.data()) != 0) break;
            if (speex_bits_remaining(&bits_) < 0) break;
            if (format_.channels == 2) speex_decode_stereo_int(frame_.data(), frameSize_, stereo_);
            for (int s = 0; s < frameSize_; s++, position_++) {
                if (position_ < target_ || position_ >= totalFrames_) continue;
                const int16_t *sample = frame_.data() + static_cast<size_t>(s) * format_.channels;
                pending_.insert(pending_.end(), sample, sample + format_.channels);
            }
        }
        return true;
    }

    FdReader reader_;
    ogg_sync_state sync_{};
    ogg_stream_state stream_{};
    bool streamInitialized_ = false;
    int serial_ = 0;
    std::vector<PageInfo> pages_;

    const SpeexMode *mode_ = nullptr;
    void *state_ = nullptr;
    SpeexStereoState *stereo_ = nullptr;
    SpeexBits bits_{};
    int frameSize_ = 0;
    int framesPerPacket_ = 1;
    int extraHeaders_ = 0;
    int lookahead_ = 0;

    int headerPacketsLeft_ = 0;
    int64_t position_ = 0;  // Position of the next decoded sample.
    int64_t target_ = 0;    // Samples before this are decoded but not returned.
    std::vector<int16_t> frame_;
    std::vector<int16_t> pending_;
    size_t pendingPos_ = 0;
};

}  // namespace

std::unique_ptr<Decoder> openSpeexDecoder(int fd) {
    auto decoder = std::make_unique<SpeexDecoder>(fd);
    if (!decoder->open()) return nullptr;
    return decoder;
}

}  // namespace bap
