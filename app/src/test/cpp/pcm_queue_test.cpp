// Standalone C++17 test. Build with c++ -std=c++17 pcm_queue_test.cpp -o pcm_queue_test
#include "../../main/cpp/pcm_queue.h"

static int test(int rate, int channels) {
    melox::PcmQueue queue(rate, channels, 1001);
    std::vector<int16_t> src(1409 * channels), dst(1409 * channels);
    for (int n = 0; n < int(src.size()); n++) src[n] = int16_t((n * 1123) % 65536 - 32768);
    // Warm up gain, force a wrap, compare exact samples, including stereo order.
    if (queue.write(src.data(), 1001) != 1001) return 1;
    queue.render(dst.data(), 991);
    if (queue.write(src.data(), 1409) != 991) return 2;
    if (queue.write(src.data(), 50) != 0) return 3;
    queue.render(dst.data(), 10);
    queue.render(dst.data(), 1409);
    for (int n = 0; n < 991 * channels; n++) if (dst[n] != src[n]) return 4;
    for (int n = 991 * channels; n < int(dst.size()); n++) if (dst[n] != 0) return 5;
    queue.render(dst.data(), 200);
    if (queue.played.load() != 1992) return 6;
    queue.render(dst.data(), 200);
    if (queue.played.load() != 1992) return 7;
    queue.reset();
    queue.volume.store(0);
    queue.write(src.data(), 700);
    queue.render(dst.data(), 700);
    for (int n = 0; n < 700 * channels; n++) if (dst[n] != 0) return 8;
    queue.reset();
    if (queue.written.load() != 0 || queue.played.load() != 0) return 9;
    // A change in gain must be monotonic and must not swap the stereo channels.
    std::fill(src.begin(), src.end(), int16_t(24000));
    if (channels == 2) {
        for (size_t i = 1; i < src.size(); i += 2) src[i] = -24000;
    }
    queue.volume.store(1.f);
    queue.write(src.data(), 1001);
    queue.render(dst.data(), 1001);
    int previous = 0;
    for (int i = 0; i < 1001; ++i) {
        const int value = dst[i * channels];
        if (value < previous || value - previous > 4800000 / rate + 1) return 10;
        if (channels == 2 && dst[2 * i + 1] != -value) return 11;
        previous = value;
    }
    if (previous != 24000) return 12;
    return 0;
}

int main() {
    for (int rate : {44100, 48000, 96000, 192000}) {
        for (int channels : {1, 2}) {
            const int rc = test(rate, channels);
            if (rc != 0) return rc;
        }
    }
    return 0;
}
