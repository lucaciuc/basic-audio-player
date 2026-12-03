// Reads a file through a file descriptor with pread, so each decoder keeps its own
// position and never disturbs anyone else using the same file.
#pragma once

#include <cerrno>
#include <cstdint>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

namespace bap {

class FdReader {
public:
    explicit FdReader(int fd) : fd_(fd) {
        struct stat st {};
        if (fstat(fd_, &st) == 0) size_ = st.st_size;
    }
    ~FdReader() {
        if (fd_ >= 0) close(fd_);
    }
    FdReader(const FdReader &) = delete;
    FdReader &operator=(const FdReader &) = delete;

    int64_t size() const { return size_; }
    int64_t position() const { return pos_; }
    bool atEnd() const { return size_ >= 0 && pos_ >= size_; }

    bool seek(int64_t pos) {
        if (pos < 0 || (size_ >= 0 && pos > size_)) return false;
        pos_ = pos;
        return true;
    }

    // Reads up to len bytes at the current position. Returns the count, 0 at the end, -1 on error.
    int64_t read(void *buf, int64_t len) {
        int64_t n = readAt(pos_, buf, len);
        if (n > 0) pos_ += n;
        return n;
    }

    int64_t readAt(int64_t offset, void *buf, int64_t len) const {
        int64_t done = 0;
        auto *dst = static_cast<uint8_t *>(buf);
        while (done < len) {
            ssize_t n = pread(fd_, dst + done, static_cast<size_t>(len - done), offset + done);
            if (n < 0) {
                if (errno == EINTR) continue;
                return done > 0 ? done : -1;
            }
            if (n == 0) break;
            done += n;
        }
        return done;
    }

    bool readAll(std::vector<uint8_t> &out, int64_t maxBytes) const {
        if (size_ <= 0 || size_ > maxBytes) return false;
        out.resize(static_cast<size_t>(size_));
        return readAt(0, out.data(), size_) == size_;
    }

private:
    int fd_;
    int64_t size_ = -1;
    int64_t pos_ = 0;
};

}  // namespace bap
