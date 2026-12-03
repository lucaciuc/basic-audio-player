// Tracker modules (XM, MOD, S3M, IT, MPTM) rendered by libopenmpt.
//
// A module is a score plus instrument samples, not a recording, so it is rendered on the
// fly. The output is 48 kHz float stereo: 48 kHz is the rate the phone's mixer runs at, so
// nothing is resampled a second time, and float keeps loud passages from clipping.
#include <algorithm>
#include <cmath>
#include <vector>

#include <libopenmpt/libopenmpt.h>

#include "decoder.h"
#include "fd_reader.h"

namespace bap {
namespace {

constexpr int kSampleRate = 48000;
constexpr int64_t kMaxModuleBytes = 128 * 1024 * 1024;

class ModuleDecoder final : public Decoder {
public:
    explicit ModuleDecoder(openmpt_module *module) : module_(module) {
        // After a seek, resume notes that started earlier, mid-sample, as if played through.
        openmpt_module_ctl_set_boolean(module_, "seek.sync_samples", 1);
        format_ = {kSampleRate, 2, 32, true};
        totalFrames_ = std::llround(openmpt_module_get_duration_seconds(module_) * kSampleRate);
    }

    ~ModuleDecoder() override { openmpt_module_destroy(module_); }

    bool seek(int64_t frame) override {
        // libopenmpt can only jump to the start of a pattern row, and picks the row at or
        // after the requested time. Ask for slightly earlier times until the row starts at or
        // before the target, then render and drop the part of the row before it.
        const double target = static_cast<double>(frame) / kSampleRate;
        double reached = openmpt_module_set_position_seconds(module_, target);
        for (int step = 1; reached > target && step <= 200; step++) {
            reached = openmpt_module_set_position_seconds(module_, std::max(0.0, target - 0.01 * step));
        }
        position_ = std::min<int64_t>(frame, std::llround(reached * kSampleRate));
        std::vector<float> scratch(4096 * 2);
        while (position_ < frame) {
            const auto n = static_cast<size_t>(std::min<int64_t>(4096, frame - position_));
            size_t got = openmpt_module_read_interleaved_float_stereo(module_, kSampleRate, n, scratch.data());
            if (got == 0) break;
            position_ += static_cast<int64_t>(got);
        }
        position_ = frame;
        return true;
    }

    int64_t read(uint8_t *out, int64_t maxFrames) override {
        // The song can ring on briefly past its nominal length; stop exactly at the end.
        maxFrames = std::min(maxFrames, totalFrames_ - position_);
        if (maxFrames <= 0) return 0;
        auto got = static_cast<int64_t>(openmpt_module_read_interleaved_float_stereo(
                module_, kSampleRate, static_cast<size_t>(maxFrames), reinterpret_cast<float *>(out)));
        position_ += got;
        return got;
    }

private:
    openmpt_module *module_;
    int64_t position_ = 0;
};

}  // namespace

std::unique_ptr<Decoder> openModuleDecoder(int fd) {
    std::vector<uint8_t> data;
    {
        FdReader reader(fd);
        if (!reader.readAll(data, kMaxModuleBytes)) return nullptr;
    }
    openmpt_module *module = openmpt_module_create_from_memory2(
            data.data(), data.size(), openmpt_log_func_silent, nullptr, openmpt_error_func_ignore,
            nullptr, nullptr, nullptr, nullptr);
    if (module == nullptr) return nullptr;
    auto decoder = std::make_unique<ModuleDecoder>(module);
    if (decoder->totalFrames() <= 0) return nullptr;
    return decoder;
}

}  // namespace bap
