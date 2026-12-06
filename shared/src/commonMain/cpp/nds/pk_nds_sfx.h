// 1x SFX & Battle Cry mixer for NDS STEADY fast-forward music.
//
// While the secondary ARM7-only DS instance plays BGM at 1x, the live game runs at 2x-4x and triggers SFX and
// Pokemon cries on SPU channels that the halted secondary ARM9 never sees. This mixer inspects the 16 hardware
// SPU channels on both instances, captures newly triggered non-BGM channels (copying their wave data out of live
// Main RAM immediately so later RAM writes cannot corrupt them), and synthesizes PCM8, PCM16, IMA-ADPCM, PSG
// square, and PSG noise voices at exact 1x hardware pitch and duration mixed directly into the 1x BGM output.
#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

struct PkNdsSfxChannel {
    uint32_t cnt = 0;
    uint32_t src = 0;
    uint32_t loop = 0;   // bytes
    uint32_t len = 0;    // bytes
    uint16_t timerReload = 0;
    int32_t pos = 0;
    uint8_t volume = 0;
    uint8_t volShift = 0;
    uint8_t pan = 64;
    bool keyOn = false;
};

class PkNdsSfxMixer {
public:
    static constexpr int MAX_VOICES = 16;
    static constexpr uint32_t MAX_SAMPLE_BYTES = 262144u;   // 256 KB cap per captured cry/SFX
    static constexpr double SPU_TIMER_CLOCK_HZ = 16756991.0;

    void reset()
    {
        bgmSadCount_ = 0;
        bgmSadNext_ = 0;
        for (int i = 0; i < 16; i++) {
            bgmChAge_[i] = 255;
            bgmChFmt_[i] = 0;
            prevKeyOn_[i] = false;
            prevSrc_[i] = 0;
            prevPos_[i] = 0;
        }
        for (auto& v : voices_) v.active = false;
    }

    // Called on each 1x music.nds frame to learn which wave source addresses and active PSG channels belong to BGM.
    void observeMusic(const PkNdsSfxChannel ch[16])
    {
        for (int i = 0; i < 16; i++) {
            if (bgmChAge_[i] < 255) bgmChAge_[i]++;
            if (!ch[i].keyOn) continue;
            const uint32_t fmt = (ch[i].cnt >> 29) & 3u;
            bgmChAge_[i] = 0;
            bgmChFmt_[i] = (uint8_t) fmt;
            if (fmt <= 2u && ch[i].src != 0) recordBgmSad(ch[i].src);
        }
    }

    // Called on each live game frame while STEADY music is active to capture newly triggered SFX / battle cries
    // and track dynamic pitch/volume/pan envelopes (e.g. battle cries and move effects).
    void observeLive(const PkNdsSfxChannel ch[16], const uint8_t* mainRam, uint32_t mainRamMask)
    {
        if (!mainRam || mainRamMask == 0) return;
        for (int i = 0; i < 16; i++) {
            const auto& c = ch[i];
            const uint32_t fmt = (c.cnt >> 29) & 3u;
            const uint32_t repeat = (c.cnt >> 27) & 3u;

            // If live released a channel, fade out any looping/PSG voice bound to it; let one-shot cries/SFX finish at 1x.
            if (prevKeyOn_[i] && !c.keyOn) {
                for (auto& v : voices_) {
                    if (v.active && v.liveCh == i && v.repeat != 2u) {
                        v.releasing = true;
                    }
                }
            }

            const bool retriggered = c.keyOn && (
                !prevKeyOn_[i] ||
                (fmt <= 2u && c.src != prevSrc_[i]) ||
                (repeat == 2u && c.pos < prevPos_[i])
            );

            prevKeyOn_[i] = c.keyOn;
            prevSrc_[i] = c.src;
            prevPos_[i] = c.pos;

            if (!retriggered) {
                // Continuously update pitch, volume, pan, duty (and streaming ring buffers) on active SFX/cry voices.
                if (c.keyOn) {
                    for (auto& v : voices_) {
                        if (!v.active || v.releasing || v.liveCh != i) continue;
                        if (v.format != fmt) continue;
                        v.volume = (uint8_t) ((c.volume == 127) ? 128 : c.volume);
                        v.volShift = c.volShift & 3u;
                        v.pan = (uint8_t) ((c.pan == 127) ? 128 : c.pan);
                        v.duty = (c.cnt >> 24) & 7u;
                        const uint32_t period = std::max<uint32_t>(1u, 0x10000u - c.timerReload);
                        v.sampleRateHz = SPU_TIMER_CLOCK_HZ / (double) period;
                        // Keep double-buffered looping cry/SFX RAM fresh while live ARM7 streams new chunks.
                        if (v.format <= 2u && v.repeat == 1u && c.src == v.srcAddr && !v.data.empty()) {
                            const uint32_t n = (uint32_t) v.data.size();
                            for (uint32_t k = 0; k < n; k++) {
                                v.data[k] = mainRam[(c.src + k) & mainRamMask];
                            }
                        }
                    }
                }
                continue;
            }

            // Filter out BGM:
            // - For PCM/ADPCM (fmt <= 2): wave source address (c.src) uniquely separates BGM instruments from SFX/cries.
            //   Capture both one-shot (repeat==2) and looping (repeat==1, cries/beams/effects) on any channel 0..15!
            // - For PSG/Noise (fmt == 3, ch 8..15): capture unless music.nds is actively using PSG/Noise on this channel.
            if (fmt <= 2u) {
                if (isBgmSad(c.src)) continue;
                if ((c.src & 0xFF000000u) != 0x02000000u) continue;
                if (c.len == 0 && c.loop == 0) continue;
            } else {
                if (i < 8) continue;   // PSG/Noise only valid on channels 8-15
                if (bgmChAge_[i] <= 4 && bgmChFmt_[i] == 3u) continue;
            }

            spawnVoice(i, c, mainRam, mainRamMask);
        }
    }

    // Mixes all active 1x SFX/cry voices into stereo interleaved [out] ([frames] stereo frames at [outputRate] Hz).
    void mixInto(int16_t* out, int frames, double outputRate)
    {
        if (!out || frames <= 0 || outputRate <= 0.0) return;
        const float releaseStep = 1.f / (float) std::max(1.0, outputRate * 0.004);   // 4 ms anti-click release
        const int maxLoopFrames = (int) (outputRate * 1.5);                          // safety cap for stuck loops

        for (auto& v : voices_) {
            if (!v.active) continue;
            const double step = v.sampleRateHz / outputRate;
            for (int f = 0; f < frames && v.active; f++) {
                int32_t s = sampleVoice(v);
                v.phase += step;
                while (v.phase >= 1.0 && v.active) {
                    v.phase -= 1.0;
                    advanceVoice(v);
                }

                // Exact NDS channel volume / shift / pan scaling.
                static constexpr int kShift[4] = {0, 1, 2, 4};
                int32_t scaled = (s * v.volume) >> (7 + kShift[v.volShift & 3]);
                int32_t l = (scaled * (128 - v.pan)) >> 7;
                int32_t r = (scaled * v.pan) >> 7;

                if (v.releasing) {
                    l = (int32_t) (l * v.env);
                    r = (int32_t) (r * v.env);
                    v.env -= releaseStep;
                    if (v.env <= 0.f) { v.active = false; break; }
                } else if (v.repeat != 2u && ++v.ageFrames >= maxLoopFrames) {
                    v.releasing = true;
                }

                int32_t ol = (int32_t) out[f * 2] + l;
                int32_t or_ = (int32_t) out[f * 2 + 1] + r;
                out[f * 2] = (int16_t) std::clamp(ol, -32768, 32767);
                out[f * 2 + 1] = (int16_t) std::clamp(or_, -32768, 32767);
            }
        }
    }

private:
    struct Voice {
        bool active = false;
        bool releasing = false;
        float env = 1.f;
        int liveCh = -1;
        int ageFrames = 0;
        uint32_t format = 0;   // 0 PCM8, 1 PCM16, 2 IMA-ADPCM, 3 PSG/Noise
        uint32_t repeat = 2;   // 1 loop, 2 one-shot
        uint32_t duty = 0;
        uint32_t srcAddr = 0;
        uint32_t loopBytes = 0;
        uint32_t totalBytes = 0;
        uint8_t volume = 0;
        uint8_t volShift = 0;
        uint8_t pan = 64;
        double sampleRateHz = 32768.0;
        double phase = 0.0;
        std::vector<uint8_t> data;
        uint32_t bytePos = 0;
        int adpcmNibble = 0;
        int32_t adpcmVal = 0;
        int32_t adpcmIdx = 0;
        int32_t adpcmLoopVal = 0;
        int32_t adpcmLoopIdx = 0;
        bool adpcmLoopSaved = false;
        int psgPhase = 0;
        uint16_t lfsr = 0x7FFF;
        int16_t cur = 0;
    };

    static constexpr uint16_t ADPCM_TABLE[89] = {
        0x0007, 0x0008, 0x0009, 0x000A, 0x000B, 0x000C, 0x000D, 0x000E, 0x0010, 0x0011, 0x0013, 0x0015,
        0x0017, 0x0019, 0x001C, 0x001F, 0x0022, 0x0025, 0x0029, 0x002D, 0x0032, 0x0037, 0x003C, 0x0042,
        0x0049, 0x0050, 0x0058, 0x0061, 0x006B, 0x0076, 0x0082, 0x008F, 0x009D, 0x00AD, 0x00BE, 0x00D1,
        0x00E6, 0x00FD, 0x0117, 0x0133, 0x0151, 0x0173, 0x0198, 0x01C1, 0x01EE, 0x0220, 0x0256, 0x0292,
        0x02D4, 0x031C, 0x036C, 0x03C3, 0x0424, 0x048E, 0x0502, 0x0583, 0x0610, 0x06AB, 0x0756, 0x0812,
        0x08E0, 0x09C3, 0x0ABD, 0x0BD0, 0x0CFF, 0x0E4C, 0x0FBA, 0x114C, 0x1307, 0x14EE, 0x1706, 0x1954,
        0x1BDC, 0x1EA5, 0x21B6, 0x2515, 0x28CA, 0x2CDF, 0x315B, 0x364B, 0x3BB9, 0x41B2, 0x4844, 0x4F7E,
        0x5771, 0x602F, 0x69CE, 0x7462, 0x7FFF,
    };
    static constexpr int8_t ADPCM_INDEX[8] = {-1, -1, -1, -1, 2, 4, 6, 8};

    void recordBgmSad(uint32_t sad)
    {
        for (int i = 0; i < bgmSadCount_; i++) {
            if (bgmSads_[i] == sad) return;
        }
        bgmSads_[bgmSadNext_] = sad;
        bgmSadNext_ = (bgmSadNext_ + 1) & 127;
        if (bgmSadCount_ < 128) bgmSadCount_++;
    }

    bool isBgmSad(uint32_t sad) const
    {
        for (int i = 0; i < bgmSadCount_; i++) {
            if (bgmSads_[i] == sad) return true;
        }
        return false;
    }

    void spawnVoice(int liveCh, const PkNdsSfxChannel& c, const uint8_t* mainRam, uint32_t mainRamMask)
    {
        // Reuse any voice already playing on this live channel if it's a looping/PSG voice, else pick a free/oldest slot.
        Voice* slot = nullptr;
        for (auto& v : voices_) {
            if (!v.active) { slot = &v; break; }
        }
        if (!slot) {
            slot = &voices_[0];
            for (auto& v : voices_) {
                if (v.releasing || v.ageFrames > slot->ageFrames) slot = &v;
            }
        }

        Voice& v = *slot;
        v.active = false;
        v.releasing = false;
        v.env = 1.f;
        v.liveCh = liveCh;
        v.ageFrames = 0;
        v.format = (c.cnt >> 29) & 3u;
        v.repeat = (c.cnt >> 27) & 3u;
        v.duty = (c.cnt >> 24) & 7u;
        v.srcAddr = c.src;
        v.volume = (uint8_t) ((c.volume == 127) ? 128 : c.volume);
        v.volShift = c.volShift & 3u;
        v.pan = (uint8_t) ((c.pan == 127) ? 128 : c.pan);
        const uint32_t period = std::max<uint32_t>(1u, 0x10000u - c.timerReload);
        v.sampleRateHz = SPU_TIMER_CLOCK_HZ / (double) period;
        v.phase = 0.0;
        v.bytePos = 0;
        v.adpcmNibble = 0;
        v.adpcmLoopSaved = false;
        v.psgPhase = 0;
        v.lfsr = 0x7FFF;
        v.cur = 0;

        if (v.format <= 2u) {
            const uint32_t total = std::min<uint32_t>(c.loop + c.len, MAX_SAMPLE_BYTES);
            if (total < (v.format == 2u ? 5u : (v.format == 1u ? 2u : 1u))) return;
            v.loopBytes = std::min(c.loop, total);
            v.totalBytes = total;
            v.data.resize(total);
            for (uint32_t k = 0; k < total; k++) {
                v.data[k] = mainRam[(c.src + k) & mainRamMask];
            }
            if (v.format == 2u) {
                int16_t initVal = (int16_t) ((uint16_t) v.data[0] | ((uint16_t) v.data[1] << 8));
                v.adpcmVal = initVal;
                v.adpcmIdx = std::clamp<int32_t>(v.data[2] & 0x7F, 0, 88);
                v.adpcmLoopVal = v.adpcmVal;
                v.adpcmLoopIdx = v.adpcmIdx;
                v.bytePos = 4;
                v.cur = (int16_t) v.adpcmVal;
            } else {
                advanceVoice(v);
            }
        } else {
            v.data.clear();
            v.loopBytes = 0;
            v.totalBytes = 0;
            advanceVoice(v);
        }

        v.active = true;
    }

    static int32_t sampleVoice(const Voice& v) { return (int32_t) v.cur; }

    static void advanceVoice(Voice& v)
    {
        if (v.format == 0u) {
            if (v.bytePos >= v.totalBytes) {
                if (v.repeat == 1u && v.loopBytes < v.totalBytes) v.bytePos = v.loopBytes;
                else { v.active = false; v.cur = 0; return; }
            }
            v.cur = (int16_t) ((int8_t) v.data[v.bytePos++] << 8);
        } else if (v.format == 1u) {
            if (v.bytePos + 1u >= v.totalBytes) {
                if (v.repeat == 1u && v.loopBytes + 1u < v.totalBytes) v.bytePos = v.loopBytes;
                else { v.active = false; v.cur = 0; return; }
            }
            v.cur = (int16_t) ((uint16_t) v.data[v.bytePos] | ((uint16_t) v.data[v.bytePos + 1u] << 8));
            v.bytePos += 2u;
        } else if (v.format == 2u) {
            if (v.bytePos >= v.totalBytes) {
                if (v.repeat == 1u && v.loopBytes < v.totalBytes) {
                    v.bytePos = std::max<uint32_t>(4u, v.loopBytes);
                    v.adpcmNibble = 0;
                    if (v.adpcmLoopSaved) {
                        v.adpcmVal = v.adpcmLoopVal;
                        v.adpcmIdx = v.adpcmLoopIdx;
                    }
                } else {
                    v.active = false;
                    v.cur = 0;
                    return;
                }
            }
            if (!v.adpcmLoopSaved && v.bytePos == v.loopBytes && v.adpcmNibble == 0) {
                v.adpcmLoopVal = v.adpcmVal;
                v.adpcmLoopIdx = v.adpcmIdx;
                v.adpcmLoopSaved = true;
            }
            uint8_t nib = (v.adpcmNibble == 0) ? (v.data[v.bytePos] & 0x0Fu) : ((v.data[v.bytePos] >> 4) & 0x0Fu);
            if (++v.adpcmNibble >= 2) {
                v.adpcmNibble = 0;
                v.bytePos++;
            }
            int32_t step = ADPCM_TABLE[v.adpcmIdx];
            int32_t diff = step >> 3;
            if (nib & 1u) diff += step >> 2;
            if (nib & 2u) diff += step >> 1;
            if (nib & 4u) diff += step;
            v.adpcmVal = std::clamp<int32_t>(v.adpcmVal + ((nib & 8u) ? -diff : diff), -32767, 32767);
            v.adpcmIdx = std::clamp<int32_t>(v.adpcmIdx + ADPCM_INDEX[nib & 7u], 0, 88);
            v.cur = (int16_t) v.adpcmVal;
        } else {
            if (v.liveCh >= 8 && v.liveCh <= 13) {
                // PSG square wave: duty 0..6 -> high for (7 - duty) of 8 steps, duty 7 -> silence.
                v.cur = (v.duty < 7u && v.psgPhase < (int) (7u - v.duty)) ? 0x7FFF : -0x7FFF;
                v.psgPhase = (v.psgPhase + 1) & 7;
            } else {
                // PSG noise LFSR (channels 14-15).
                bool carry = (v.lfsr & 1u) != 0;
                v.lfsr >>= 1;
                if (carry) {
                    v.lfsr ^= 0x6000u;
                    v.cur = -0x7FFF;
                } else {
                    v.cur = 0x7FFF;
                }
            }
        }
    }

    uint8_t bgmChAge_[16] = {};
    uint8_t bgmChFmt_[16] = {};
    uint32_t bgmSads_[128] = {};
    int bgmSadCount_ = 0;
    int bgmSadNext_ = 0;
    bool prevKeyOn_[16] = {};
    uint32_t prevSrc_[16] = {};
    int32_t prevPos_[16] = {};
    Voice voices_[MAX_VOICES];
};
