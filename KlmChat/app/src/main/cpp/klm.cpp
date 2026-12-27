// KLM 1.6 on the CPU, one token at a time. The reference is modeling_klm.py in the model's repo; KlmTest/export.py writes
// the model file. The app includes this file in jni.cpp; on its own it is the command line program of KlmTest. shortcut: one document per run (no <eos> inside a text), which is all a chat needs.
//   klm MODEL                                 a conversation, one message per line; Ctrl+C ends it
//   klm MODEL -p PROMPT                       one question. Both take [-s SYSTEM] [-n TOKENS] [-t THREADS] [--temp T] [--top-p P] [--seed S]
//   klm MODEL --score IDS OUT [-t THREADS]    logits of saved token lists, for check.py
//   klm MODEL --tok < TEXT                    token ids of a text, for check.py
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <random>
#include <stdexcept>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>
#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#else
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#endif
#ifdef __ARM_NEON
#include <arm_neon.h>
#endif
using std::string; using std::vector;

#ifdef KLM_LIBRARY
[[noreturn]] static void die(const string& s) { throw std::runtime_error(s); }
#else
[[noreturn]] static void die(const string& s) { fprintf(stderr, "%s\n", s.c_str()); exit(1); }
#endif

// === SECTION: Model file ===
enum { F32, Q4, Q8, RAW };
// Q4 and Q8 keep 4 rows together: for every 32 columns 4 scales, then the 4 rows' codes. Q4 has two codes in a byte.
struct Tensor { char name[48]; int32_t type, rows, cols, zero; int64_t off;
                const uint8_t* data; };
static std::unordered_map<string, Tensor> tensors;

static void parse(const uint8_t* base, size_t size) {
    int32_t n; if (size < 8 || memcmp(base, "KLM1", 4)) die("not a model file");
    memcpy(&n, base + 4, 4);
    for (int i = 0; i < n; i++) {
        Tensor t; memcpy(&t, base + 8 + i * 72, 72); t.data = base + t.off;
        int64_t groups = (int64_t)((t.rows + 3) / 4) * (t.cols / 32);
        int64_t bytes = t.type == Q4 ? groups * 80 : t.type == Q8 ? groups * 144 : (int64_t)t.rows * t.cols * (t.type == F32 ? 4 : 1);
        if (t.off + bytes > (int64_t)size) die("the model file is cut off");
        tensors[t.name] = t;
    }
}
#ifndef _WIN32
static void load(int fd, int64_t from, size_t size) {  // part of a file, such as an asset in the APK; mapped, so Android can drop it
    int64_t page = from / 4096 * 4096;
    void* m = mmap(nullptr, size + (from - page), PROT_READ, MAP_SHARED, fd, (off_t)page); if (m == MAP_FAILED) die("can't map the model file");
    madvise(m, size + (from - page), MADV_WILLNEED); parse((const uint8_t*)m + (from - page), size);
}
#endif
static void load(const char* path) {
#ifdef _WIN32
    FILE* f = fopen(path, "rb"); if (!f) die("can't open the model file");
    _fseeki64(f, 0, SEEK_END); size_t size = (size_t)_ftelli64(f); rewind(f);
    uint8_t* mem = (uint8_t*)_aligned_malloc(size, 64);
    if (!mem || fread(mem, 1, size, f) != size) die("can't read the model file");
    fclose(f); parse(mem, size);
#else
    int fd = open(path, O_RDONLY); struct stat st;
    if (fd < 0 || fstat(fd, &st)) die("can't open the model file");
    load(fd, 0, st.st_size);
#endif
}
static const Tensor* get(const string& name) {
    auto i = tensors.find(name); if (i == tensors.end()) die("missing in the model file: " + name);
    return &i->second;
}
static const float* floats(const string& name) { return (const float*)get(name)->data; }

// === SECTION: Threads ===
static int n_threads = 4;
struct Pool {
    std::atomic<int> gen{0}, next{0}, done{0}; std::atomic<bool> quit{false};
    int chunks = 0; void (*fn)(void*, int) = nullptr; void* arg = nullptr; vector<std::thread> threads;
    void work() { for (int i; (i = next.fetch_add(1)) < chunks;) fn(arg, i); }
    void start() {
        quit = false;
        for (int t = 1; t < n_threads; t++) threads.emplace_back([this, seen = gen.load()]() mutable {
            for (;;) {
                for (int spin = 0; gen.load(std::memory_order_acquire) == seen; spin++) {
                    if (quit) return;
                    if (spin > 2000) std::this_thread::yield();
                }
                seen++; work(); done.fetch_add(1, std::memory_order_release);
            }
        });
    }
    void stop() { quit = true; for (auto& t : threads) t.join(); threads.clear(); }
} pool;
template <class F> static void par(int chunks, F f) {
    if (pool.threads.empty()) { for (int i = 0; i < chunks; i++) f(i); return; }
    pool.fn = [](void* a, int i) { (*(F*)a)(i); }; pool.arg = &f; pool.chunks = chunks;
    pool.next = 0; pool.done = 0; pool.gen.fetch_add(1, std::memory_order_release);
    pool.work();
    for (int spin = 0; pool.done.load(std::memory_order_acquire) < (int)pool.threads.size(); spin++) if (spin > 2000) std::this_thread::yield();
}

// === SECTION: Matrix times vector ===
struct QVec { alignas(16) int8_t q[1408]; float s[44]; };  // the input in 8 bits, one scale per 32 values
static void quantize(const float* x, int n, QVec& o) {
    for (int b = 0; b < n / 32; b++, x += 32) {
        float top = 0; for (int i = 0; i < 32; i++) top = std::max(top, std::fabs(x[i]));
        float inv = top > 0 ? 127 / top : 0; o.s[b] = top / 127;
        for (int i = 0; i < 32; i++) { float v = x[i] * inv; o.q[b * 32 + i] = (int8_t)(int)(v + (v < 0 ? -0.5f : 0.5f)); }
    }
}
static inline int code4(const uint8_t* p, int i) { return i < 16 ? (int8_t)(p[i] << 4) >> 4 : (int8_t)p[i - 16] >> 4; }

static void rows4(const uint8_t* p, bool q8, int blocks, const QVec& x, float* y) {  // 4 rows at once
#ifdef __ARM_NEON
    float32x4_t acc = vdupq_n_f32(0);
    for (int b = 0; b < blocks; b++) {
        const float32x4_t scale = vmulq_n_f32(vld1q_f32((const float*)p), x.s[b]);
        const int8x16_t x0 = vld1q_s8(x.q + b * 32), x1 = vld1q_s8(x.q + b * 32 + 16);
        const int8_t* w = (const int8_t*)p + 16;
        int32x4_t sum;
        if (q8) {
            int32x4_t s[4];
            for (int r = 0; r < 4; r++, w += 32) {
                int8x16_t a = vld1q_s8(w), c = vld1q_s8(w + 16);
                s[r] = vpaddlq_s16(vmlal_s8(vmull_s8(vget_low_s8(a), vget_low_s8(x0)), vget_high_s8(a), vget_high_s8(x0)));
                s[r] = vpadalq_s16(s[r], vmlal_s8(vmull_s8(vget_low_s8(c), vget_low_s8(x1)), vget_high_s8(c), vget_high_s8(x1)));
            }
            auto half = [](int32x4_t v) { return vadd_s32(vget_low_s32(v), vget_high_s32(v)); };
            sum = vcombine_s32(vpadd_s32(half(s[0]), half(s[1])), vpadd_s32(half(s[2]), half(s[3])));
            p += 144;
        } else {
            int16x4_t s[4];  // 32 products of at most 8 * 127 add up to 32512, so 16 bits are enough
            for (int r = 0; r < 4; r++, w += 16) {
                int8x16_t a = vld1q_s8(w), lo = vshrq_n_s8(vshlq_n_s8(a, 4), 4), hi = vshrq_n_s8(a, 4);
                int16x8_t t = vmull_s8(vget_low_s8(lo), vget_low_s8(x0));
                t = vmlal_s8(t, vget_high_s8(lo), vget_high_s8(x0));
                t = vmlal_s8(t, vget_low_s8(hi), vget_low_s8(x1));
                t = vmlal_s8(t, vget_high_s8(hi), vget_high_s8(x1));
                s[r] = vpadd_s16(vget_low_s16(t), vget_high_s16(t));
            }
            sum = vmovl_s16(vpadd_s16(vpadd_s16(s[0], s[1]), vpadd_s16(s[2], s[3])));
            p += 80;
        }
        acc = vmlaq_f32(acc, vcvtq_f32_s32(sum), scale);
    }
    vst1q_f32(y, acc);
#else
    for (int r = 0; r < 4; r++) y[r] = 0;
    for (int b = 0; b < blocks; b++, p += q8 ? 144 : 80) {
        const float* s = (const float*)p; const int8_t* xb = x.q + b * 32;
        for (int r = 0; r < 4; r++) {
            int sum = 0; int8_t w[32]; const uint8_t* c = p + 16 + r * (q8 ? 32 : 16);
            if (q8) memcpy(w, c, 32); else for (int i = 0; i < 16; i++) { w[i] = (int8_t)(((c[i] & 15) ^ 8) - 8); w[i + 16] = (int8_t)(((c[i] >> 4) ^ 8) - 8); }
            for (int i = 0; i < 32; i++) sum += w[i] * xb[i];
            y[r] += sum * s[r] * x.s[b];
        }
    }
#endif
}
static float dot(const float* a, const float* b, int n) { float s = 0; for (int i = 0; i < n; i++) s += a[i] * b[i]; return s; }

struct Out { const Tensor* w; float* y; };
static void mul(const float* x, std::initializer_list<Out> outs) {  // y = w x for matrices that share an input
    static QVec q; const int ROWS = 64;
    int cols = outs.begin()->w->cols, total = 0; bool quant = false;
    for (auto& o : outs) { total += (o.w->rows + ROWS - 1) / ROWS; quant |= o.w->type != F32; }
    if (quant) quantize(x, cols, q);
    par(total, [&](int c) {
        auto o = outs.begin(); for (int n; c >= (n = (o->w->rows + ROWS - 1) / ROWS); ++o) c -= n;
        const Tensor& w = *o->w; int from = c * ROWS, to = std::min(from + ROWS, w.rows);
        if (w.type == F32) for (int r = from; r < to; r++) o->y[r] = dot((const float*)w.data + (size_t)r * cols, x, cols);
        else { size_t stride = (size_t)(cols / 32) * (w.type == Q8 ? 144 : 80);
               for (int r = from; r < to; r += 4) rows4(w.data + r / 4 * stride, w.type == Q8, cols / 32, q, o->y + r); }
    });
}
static void row(const Tensor& w, int r, float* y) {  // one row as floats
    if (w.type == F32) { memcpy(y, w.data + (size_t)r * w.cols * 4, w.cols * 4); return; }
    int size = w.type == Q8 ? 144 : 80; const uint8_t* p = w.data + (size_t)(r / 4) * (w.cols / 32) * size;
    for (int b = 0; b < w.cols / 32; b++, p += size) {
        float s = ((const float*)p)[r % 4];
        for (int i = 0; i < 32; i++) *y++ = s * (w.type == Q8 ? (int8_t)p[16 + r % 4 * 32 + i] : code4(p + 16 + r % 4 * 16, i));
    }
}

// === SECTION: Small math ===
static inline float fexp(float x) {  // within 2e-7 of exp, and the compiler can do 4 at once
    x = std::min(std::max(x, -87.0f), 88.0f);
    float t = x * 1.44269504f; int n = (int)(t + (t < 0 ? -0.5f : 0.5f));
    float r = x - n * 0.693359375f + n * 2.12194440e-4f;
    float p = 1 + r * (1 + r * (0.5f + r * (1.6666667e-1f + r * (4.1666667e-2f + r * (8.3333333e-3f + r * 1.3888889e-3f)))));
    int32_t bits = (n + 127) << 23; float s; memcpy(&s, &bits, 4); return p * s;
}
static inline float sigmoid(float x) { return 1 / (1 + fexp(-x)); }
static inline float silu(float x) { return x * sigmoid(x); }
static void rmsnorm(float* x, const float* w, int n, float eps) {
    float s = 1 / std::sqrt(dot(x, x, n) / n + eps); for (int i = 0; i < n; i++) x[i] *= s * w[i];
}

// === SECTION: The model ===
const int DIM = 512, FFN = 1408, LAYERS = 24, VOCAB = 4160, WORDS = 4100, HEADS = 4, K = 128, QH = 8, KVH = 4, HD = 64;
struct Memory {
    vector<float> state;                        // delta net: HEADS * K * K
    float win[3][3][DIM], last_k[DIM], last_u[DIM];  // the last 3 inputs of the short convolutions; the update not yet in the state
};
struct Layer : Memory {
    bool attn; const float *mixer_norm, *ffn_norm, *q_norm, *k_norm, *value_mix, *conv[3], *dt_bias, *a_log, *g_bias, *o_norm;
    const Tensor *q, *k, *v, *o, *gate, *b, *w, *f0, *f1, *g0, *g1, *ffn_gate, *ffn_up, *ffn_down;
    vector<float> keys, values;                 // attention: (KVH, HD) per token
};
static Layer layers[LAYERS];
static const Tensor *embed, *bigram, *trigram, *bigram_proj, *trigram_proj;
static const int32_t* bigram_keys; static vector<int64_t> trigram_keys;
static const float *queries, *final_norm, *freqs;
static int pos_, prev1, prev2;

static void init() {
    embed = get("embed.weight"); bigram = get("memory.bigram.weight"); trigram = get("memory.trigram.weight");
    bigram_proj = get("memory.bigram_proj.weight"); trigram_proj = get("memory.trigram_proj.weight");
    bigram_keys = (const int32_t*)get("memory.bigram_keys")->data; auto* tk = get("memory.trigram_keys");
    trigram_keys.resize(tk->rows / 8); memcpy(trigram_keys.data(), tk->data, tk->rows);  // in an APK it is only aligned to 4 bytes
    queries = floats("queries"); final_norm = floats("norm.weight"); freqs = floats("freqs");  // 32 frequencies, then the scale
    if (embed->rows != VOCAB || embed->cols != DIM) die("unexpected model size");
    for (int i = 0; i < LAYERS; i++) {
        Layer& L = layers[i]; string p = "blocks." + std::to_string(i) + ".", m = p + "mixer.";
        L.attn = i % 4 == 3; L.mixer_norm = floats(p + "mixer_norm.weight"); L.ffn_norm = floats(p + "ffn_norm.weight");
        L.ffn_gate = get(p + "ffn.gate.weight"); L.ffn_up = get(p + "ffn.up.weight"); L.ffn_down = get(p + "ffn.down.weight");
        L.q = get(m + "q_proj.weight"); L.k = get(m + "k_proj.weight"); L.v = get(m + "v_proj.weight"); L.o = get(m + "o_proj.weight");
        if (L.attn) {
            L.gate = get(m + "gate_proj.weight"); L.q_norm = floats(m + "q_norm.weight"); L.k_norm = floats(m + "k_norm.weight");
            L.value_mix = floats(m + "value_mix");
        } else {
            L.b = get(m + "b_proj.weight"); L.w = get(m + "w_proj.weight");
            L.f0 = get(m + "f_proj.0.weight"); L.f1 = get(m + "f_proj.1.weight"); L.g0 = get(m + "g_proj.0.weight"); L.g1 = get(m + "g_proj.1.weight");
            L.g_bias = floats(m + "g_proj.1.bias"); L.dt_bias = floats(m + "dt_bias"); L.a_log = floats(m + "A_log"); L.o_norm = floats(m + "o_norm.weight");
            const char* c[3] = {"q_conv1d.weight", "k_conv1d.weight", "v_conv1d.weight"};
            for (int j = 0; j < 3; j++) L.conv[j] = floats(m + c[j]);
        }
    }
}
static void reset() {
    pos_ = prev1 = prev2 = 0;
    for (auto& L : layers) {
        L.keys.clear(); L.values.clear(); if (!L.attn) L.state.assign(HEADS * K * K, 0);
        memset(L.win, 0, sizeof L.win); memset(L.last_k, 0, sizeof L.last_k); memset(L.last_u, 0, sizeof L.last_u);
    }
}

static float source[LAYERS + 2][DIM], source_inv[LAYERS + 2]; static int n_sources;  // Block Attention Residuals
static float inv_rms(const float* x) { return 1 / std::sqrt(dot(x, x, DIM) / DIM + 1e-6f); }
static void add_source() { source_inv[n_sources] = inv_rms(source[n_sources]); n_sources++; }
static void mix(int consumer, const float* partial, const float* norm, float* out) {
    float w[LAYERS + 3], top = -1e30f, sum = 0; const float* q = queries + consumer * DIM; int n = n_sources;
    for (int i = 0; i < n; i++) w[i] = dot(source[i], q, DIM) * source_inv[i];
    if (partial) { w[n] = dot(partial, q, DIM) * inv_rms(partial); n++; }
    for (int i = 0; i < n; i++) top = std::max(top, w[i]);
    for (int i = 0; i < n; i++) sum += w[i] = fexp(w[i] - top);
    memset(out, 0, DIM * 4);
    for (int i = 0; i < n; i++) { const float* s = i < n_sources ? source[i] : partial; float a = w[i] / sum;
                                  for (int d = 0; d < DIM; d++) out[d] += a * s[d]; }
    rmsnorm(out, norm, DIM, 1e-6f);
}

static void attention(Layer& L, const float* x, float* v_first, float* out) {
    static float q[DIM], k[KVH * HD], v[KVH * HD], gate[DIM], o[DIM];
    mul(x, {{L.q, q}, {L.k, k}, {L.v, v}, {L.gate, gate}});
    if (&L == &layers[3]) memcpy(v_first, v, sizeof v);
    for (int i = 0; i < KVH * HD; i++) v[i] = L.value_mix[0] * v[i] + L.value_mix[1] * v_first[i];
    float c[HD / 2], s[HD / 2]; for (int i = 0; i < HD / 2; i++) { float a = pos_ * freqs[i]; c[i] = std::cos(a) * freqs[HD / 2]; s[i] = std::sin(a) * freqs[HD / 2]; }
    auto turn = [&](float* h, const float* norm) {
        rmsnorm(h, norm, HD, 1e-6f);
        for (int i = 0; i < HD / 2; i++) { float a = h[i], b = h[i + HD / 2]; h[i] = a * c[i] - b * s[i]; h[i + HD / 2] = b * c[i] + a * s[i]; }
    };
    for (int h = 0; h < QH; h++) turn(q + h * HD, L.q_norm);
    for (int h = 0; h < KVH; h++) turn(k + h * HD, L.k_norm);
    L.keys.insert(L.keys.end(), k, k + KVH * HD); L.values.insert(L.values.end(), v, v + KVH * HD);
    int n = pos_ + 1; static vector<float> w; w.resize((size_t)n * QH);
    par(QH, [&](int h) {
        float *p = &w[(size_t)h * n], top = -1e30f, sum = 0, *y = o + h * HD; int kv = h / (QH / KVH);
        for (int t = 0; t < n; t++) { p[t] = dot(q + h * HD, &L.keys[(size_t)(t * KVH + kv) * HD], HD) * 0.125f; top = std::max(top, p[t]); }
        for (int t = 0; t < n; t++) sum += p[t] = fexp(p[t] - top);
        memset(y, 0, HD * 4);
        for (int t = 0; t < n; t++) { float a = p[t] / sum; const float* vt = &L.values[(size_t)(t * KVH + kv) * HD]; for (int i = 0; i < HD; i++) y[i] += a * vt[i]; }
    });
    for (int i = 0; i < DIM; i++) o[i] *= sigmoid(gate[i]);
    mul(o, {{L.o, out}});
}

// S <- (I - k (b*k)^T) diag(e^g) S + k (w*v)^T, o = q^T S / sqrt(K). The rank-1 update waits in last_k and last_u until the
// next token, so every token goes over the state once instead of twice.
static void delta_net(Layer& L, const float* x, float* out) {
    static float in[3][DIM], b[DIM], w[DIM], f0[K], g0[K], f[DIM], g[DIM], o[DIM];
    mul(x, {{L.q, in[0]}, {L.k, in[1]}, {L.v, in[2]}, {L.b, b}, {L.w, w}, {L.f0, f0}, {L.g0, g0}});
    mul(f0, {{L.f1, f}}); mul(g0, {{L.g1, g}});
    par(HEADS, [&](int h) {
        const int at = h * K; float c[3][K];
        for (int j = 0; j < 3; j++) {
            float *w0 = L.win[j][0] + at, *w1 = L.win[j][1] + at, *w2 = L.win[j][2] + at, *n = in[j] + at; const float* cv = L.conv[j] + at * 4;
            for (int i = 0; i < K; i++) c[j][i] = silu(w0[i] * cv[i * 4] + w1[i] * cv[i * 4 + 1] + w2[i] * cv[i * 4 + 2] + n[i] * cv[i * 4 + 3]);
            memcpy(w0, w1, K * 4); memcpy(w1, w2, K * 4); memcpy(w2, n, K * 4);
        }
        float *q = c[0], *k = c[1], *v = c[2], *lk = L.last_k + at, *lu = L.last_u + at, *y = o + at, erase[K] = {}, *S = &L.state[(size_t)h * K * K];
        float qs = 1 / std::sqrt(dot(q, q, K) + 1e-6f) / std::sqrt((float)K), ks = 1 / std::sqrt(dot(k, k, K) + 1e-6f), a = std::exp(L.a_log[h]);
        for (int i = 0; i < K; i++) { q[i] *= qs; k[i] *= ks; y[i] = 0; }
        for (int i = 0; i < K; i++, S += K) {
            float s = f[at + i] + L.dt_bias[at + i], soft = s > 20 ? s : std::log1p(std::exp(s));
            float decay = std::exp(-std::min(a * soft, 20.0f)), bk = sigmoid(b[at + i]) * k[i], qi = q[i], lki = lk[i];
            for (int d = 0; d < K; d++) { float t = decay * (S[d] + lki * lu[d]); S[d] = t; erase[d] += bk * t; y[d] += qi * t; }
        }
        float qk = dot(q, k, K);
        for (int d = 0; d < K; d++) { lu[d] = sigmoid(w[at + d]) * v[d] - erase[d]; lk[d] = k[d]; y[d] += qk * lu[d]; }
        rmsnorm(y, L.o_norm, K, 1e-5f);
        for (int d = 0; d < K; d++) y[d] *= sigmoid(g[at + d] + L.g_bias[at + d]);
    });
    mul(o, {{L.o, out}});
}

template <class T> static int lookup(const T* keys, int n, int64_t q) {  // row p + 1 of a known n-gram, else 0
    auto p = std::lower_bound(keys, keys + n, (T)q); return p < keys + n && *p == (T)q ? (int)(p - keys) + 1 : 0;
}
static void forward(int tok, float* logits) {  // logits (VOCAB) may be null
    static float v_first[KVH * HD], h[DIM], m[DIM], gate[FFN], up[FFN];
    n_sources = 0; row(*embed, tok, source[0]); add_source();
    int64_t two = (int64_t)prev1 * VOCAB + tok, three = ((int64_t)prev2 * VOCAB + prev1) * VOCAB + tok; float r[32];
    row(*bigram, lookup(bigram_keys, bigram->rows - 1, two), r); mul(r, {{bigram_proj, source[1]}});
    row(*trigram, lookup(trigram_keys.data(), (int)trigram_keys.size(), three), r); mul(r, {{trigram_proj, m}});
    for (int d = 0; d < DIM; d++) source[1][d] += m[d];
    add_source();
    for (int i = 0; i < LAYERS; i++) {
        Layer& L = layers[i];
        mix(2 * i, nullptr, L.mixer_norm, h);
        if (L.attn) attention(L, h, v_first, m); else delta_net(L, h, m);
        mix(2 * i + 1, m, L.ffn_norm, h);
        mul(h, {{L.ffn_gate, gate}, {L.ffn_up, up}});
        for (int d = 0; d < FFN; d++) gate[d] = silu(gate[d]) * up[d];
        mul(gate, {{L.ffn_down, source[n_sources]}});
        for (int d = 0; d < DIM; d++) source[n_sources][d] += m[d];
        add_source();
    }
    if (logits) { mix(2 * LAYERS, nullptr, final_norm, h); mul(h, {{embed, logits}}); }
    prev2 = prev1; prev1 = tok; pos_++;
}

// === SECTION: Text to tokens and back ===
static std::unordered_map<uint64_t, std::pair<int, int>> merges;  // a pair of tokens -> rank, merged token
static int byte_id[256]; static vector<string> words;
static void init_tokens() {
    auto *b = get("tok.bytes"), *o = get("tok.offsets"), *m = get("tok.merges");
    const int32_t *off = (const int32_t*)o->data, *t = (const int32_t*)m->data;
    for (int i = 0; i + 1 < o->rows; i++) words.emplace_back((const char*)b->data + off[i], off[i + 1] - off[i]);
    for (int i = 3; i < 4096; i++) if (words[i].size() == 1) byte_id[(uint8_t)words[i][0]] = i;
    for (int i = 0; i < m->rows; i++) merges[(uint64_t)t[i * 3] << 32 | t[i * 3 + 1]] = {i, t[i * 3 + 2]};
}
static int kind(uint32_t c) {  // letter, number, line end, space, other
    if (c < 128) return isalpha(c) ? 'L' : isdigit(c) ? 'N' : c == '\n' || c == '\r' ? 'E' : isspace(c) ? 'S' : 'O';
    if (c == 0x85 || c == 0xA0 || (c >= 0x2000 && c <= 0x200A) || c == 0x2028 || c == 0x2029 || c == 0x202F || c == 0x205F || c == 0x3000) return 'S';
    // shortcut: whole Unicode blocks instead of the exact letter table; a rare sign may split differently than in Python
    bool letter = c == 0xAA || c == 0xB5 || c == 0xBA || (c >= 0xC0 && c < 0x2C2 && c != 0xD7 && c != 0xF7) || (c >= 0x370 && c < 0x590)
               || (c >= 0x5D0 && c < 0x5EB) || (c >= 0x620 && c < 0x64B) || (c >= 0x1E00 && c < 0x2000) || (c >= 0x3041 && c < 0xA000) || (c >= 0xAC00 && c < 0xD7A4);
    return letter ? 'L' : 'O';
}
static void encode(const string& s, vector<int>& out) {
    struct Ch { int kind; size_t at; }; vector<Ch> c;
    for (size_t i = 0; i < s.size();) {
        uint8_t b = s[i]; int n = b < 0xC0 ? 1 : b < 0xE0 ? 2 : b < 0xF0 ? 3 : 4; uint32_t u = n == 1 ? b : b & (0xFF >> (n + 1));
        for (int j = 1; j < n && i + j < s.size(); j++) u = u << 6 | (s[i + j] & 63);
        c.push_back({kind(u), i}); i += n;
    }
    size_t n = c.size(); c.push_back({0, s.size()});
    auto k = [&](size_t i) { return c[std::min(i, n)].kind; }; auto blank = [&](size_t i) { return k(i) == 'S' || k(i) == 'E'; };
    for (size_t i = 0, e; i < n; i = e) {  // the tokenizer's split pattern, in its order
        e = i;
        if (s[c[i].at] == '\'') {
            string t; for (size_t j = i + 1; j < n && j < i + 3; j++) t += (char)tolower((uint8_t)s[c[j].at]);
            for (const char* x : {"s", "t", "re", "ve", "m", "ll", "d"}) if (t.compare(0, strlen(x), x) == 0) { e = i + 1 + strlen(x); break; }
        }
        if (e == i) { size_t j = i + (k(i) == 'S' || k(i) == 'O'); if (k(j) == 'L') { while (k(j) == 'L') j++; e = j; } }
        if (e == i && k(i) == 'N') e = i + 1;
        if (e == i) { size_t j = i + (s[c[i].at] == ' '); if (k(j) == 'O') { while (k(j) == 'O') j++; while (k(j) == 'E') j++; e = j; } }
        if (e == i) {  // only blanks are left: up to the last line end, else all but the last one before a word
            size_t j = i, line = i; while (blank(j)) if (k(j++) == 'E') line = j;
            e = line > i ? line : j < n && j - i > 1 ? j - 1 : j;
        }
        vector<int> t; for (size_t j = c[i].at; j < c[e].at; j++) t.push_back(byte_id[(uint8_t)s[j]]);
        for (;;) {
            int best = 1 << 30, at = -1, id = 0;
            for (size_t j = 0; j + 1 < t.size(); j++) { auto m = merges.find((uint64_t)t[j] << 32 | t[j + 1]); if (m != merges.end() && m->second.first < best) { best = m->second.first; id = m->second.second; at = (int)j; } }
            if (at < 0) break;
            t[at] = id; t.erase(t.begin() + at + 1);
        }
        out.insert(out.end(), t.begin(), t.end());
    }
}
const int EOS = 2, IM_START = 4096, IM_END = 4097, THINK = 4098, END_THINK = 4099;
// The model's chat template with thinking off. shortcut: the empty think block of earlier answers stays in the memory, the
// template leaves it out; taking it out would mean reading every answer a second time.
static void user_turn(const string& user, vector<int>& t) {
    t.push_back(IM_START); encode("user\n" + user, t); t.push_back(IM_END); encode("\n", t);
    t.push_back(IM_START); encode("assistant\n", t); t.push_back(THINK); encode("\n\n", t); t.push_back(END_THINK); encode("\n\n", t);
}
static vector<int> chat(string system, const string& user) {
    while (!system.empty() && isspace((uint8_t)system.back())) system.pop_back();
    vector<int> t{IM_START}; encode("system\n" + (system.empty() ? "" : system + "\n\n") + "/no_think", t); t.push_back(IM_END); encode("\n", t);
    user_turn(user, t); return t;
}
static int sample(const float* logits, float temp, float top_p, std::mt19937& rng) {
    if (temp <= 0) return (int)(std::max_element(logits, logits + WORDS) - logits);
    vector<std::pair<float, int>> p(WORDS); float top = *std::max_element(logits, logits + WORDS), sum = 0, kept = 0;
    for (int i = 0; i < WORDS; i++) sum += (p[i] = {std::exp((logits[i] - top) / temp), i}).first;
    std::sort(p.rbegin(), p.rend());
    size_t n = 0; while (n < p.size() && kept < top_p * sum) kept += p[n++].first;
    float r = std::uniform_real_distribution<float>(0, kept)(rng);
    for (size_t i = 0; i < n; i++) if ((r -= p[i].first) <= 0) return p[i].second;
    return p[0].second;
}

// === SECTION: Conversation ===
const int LIMIT = 4096;  // tokens in one conversation, 12 KB of memory each; only looked at before a message
static float logits[VOCAB]; static vector<int> to_read; static size_t have_read;
static struct { int pos, prev1, prev2; Memory layers[LAYERS]; } before;  // the last message, for undo

// Takes a message; read() then reads it token by token and next() gives the answer. room: tokens kept free for the answer.
// True if the conversation had become too long and starts over. Call pool.start() before and pool.stop() after the work:
// waiting threads keep the cores busy.
static bool say(const string& system, const string& user, int room) {
    to_read.clear(); have_read = 0; bool over = false;
    if (pos_) { to_read.push_back(IM_END); encode("\n", to_read); user_turn(user, to_read); }
    if (pos_ && pos_ + (int)to_read.size() + room > LIMIT) { reset(); over = true; }
    if (!pos_) to_read = chat(system, user);
    before.pos = pos_; before.prev1 = prev1; before.prev2 = prev2;
    for (int i = 0; i < LAYERS; i++) before.layers[i] = layers[i];
    return over;
}
static bool read() {  // false once everything is read
    if (have_read == to_read.size()) return false;
    int t = to_read[have_read++]; forward(t, have_read == to_read.size() ? logits : nullptr); return true;
}
static const string* next(float temp, float top_p, std::mt19937& rng) {  // the next piece of the answer, null at its end
    int id = sample(logits, temp, top_p, rng); if (id == IM_END || id == EOS) return nullptr;
    forward(id, logits); return &words[id];
}
static void undo() {  // as if the last message was never sent
    pos_ = before.pos; prev1 = before.prev1; prev2 = before.prev2;
    for (int i = 0; i < LAYERS; i++) {
        (Memory&)layers[i] = before.layers[i];
        if (layers[i].attn) { layers[i].keys.resize((size_t)pos_ * KVH * HD); layers[i].values.resize((size_t)pos_ * KVH * HD); }
    }
}

#ifndef KLM_LIBRARY
// === SECTION: Main ===
static double now() { return std::chrono::duration<double>(std::chrono::steady_clock::now().time_since_epoch()).count(); }
int main(int argc, char** argv) {
    if (argc < 2) die("use: klm MODEL [-p PROMPT] [-s SYSTEM] [-n TOKENS] [-t THREADS] [--temp T] [--top-p P] [--seed S]");
#ifdef _WIN32
    _setmode(0, _O_BINARY); _setmode(1, _O_BINARY);
#endif
    string prompt, system, ids, out; float temp = 0.3f, top_p = 0.9f; int n = 400, seed = 1; bool tok = false, once = false;
    for (int i = 2; i < argc; i++) {
        string a = argv[i]; auto next = [&] { if (++i >= argc) die("missing value after " + a); return argv[i]; };
        if (a == "-p") { prompt = next(); once = true; } else if (a == "-s") system = next(); else if (a == "-n") n = atoi(next()); else if (a == "-t") n_threads = atoi(next());
        else if (a == "--temp") temp = (float)atof(next()); else if (a == "--top-p") top_p = (float)atof(next()); else if (a == "--seed") seed = atoi(next());
        else if (a == "--score") { ids = next(); out = next(); } else if (a == "--tok") tok = true; else die("unknown option " + a);
    }
    double t0 = now(); load(argv[1]); init_tokens();
    if (tok) {
        string s; for (int c; (c = getchar()) != EOF;) s += (char)c;
        vector<int> t; encode(s, t); for (int i : t) printf("%d ", i); return 0;
    }
    init(); reset();
    if (!ids.empty()) { pool.start();  // IDS: count, then per text its length, the prompt's length and the tokens, all int32
        FILE *f = fopen(ids.c_str(), "rb"), *o = fopen(out.c_str(), "wb"); if (!f || !o) die("can't open the score files");
        int32_t count = 0; if (fread(&count, 4, 1, f) != 1) die("bad ids file");
        for (int i = 0; i < count; i++) {
            int32_t len[2]; if (fread(len, 4, 2, f) != 2) die("bad ids file");
            vector<int32_t> t(len[0]); if (fread(t.data(), 4, t.size(), f) != t.size()) die("bad ids file");
            reset();
            for (int j = 0; j + 1 < len[0]; j++) { bool want = j >= len[1] - 1; forward(t[j], want ? logits : nullptr); if (want) fwrite(logits, 4, WORDS, o); }
        }
        fclose(f); if (fclose(o)) die("can't write the scores");
        fprintf(stderr, "scored in %.1f s\n", now() - t0); pool.stop(); return 0;
    }
    std::mt19937 rng(seed);
    auto answer = [&](const string& user) {
        pool.start(); if (say(system, user, n)) puts("(The conversation got too long, so I start over and forget what came before.)");
        double t1 = now(); while (read()) {}
        double t2 = now(); int made = 0; size_t bytes = 0;
        for (const string* w; made < n && (w = next(temp, top_p, rng)); made++) { fwrite(w->data(), 1, w->size(), stdout); fflush(stdout); bytes += w->size(); }
        double t3 = now(); pool.stop(); puts("");
        if (once) fprintf(stderr, "load %.2f s | read %d tokens in %.2f s, %.1f/s | wrote %d tokens in %.2f s, %.1f/s, %.0f characters/s\n",
                          t1 - t0, (int)to_read.size(), t2 - t1, to_read.size() / (t2 - t1), made, t3 - t2, made / (t3 - t2), bytes / (t3 - t2));
    };
    if (once) { answer(prompt); return 0; }
    for (;;) {
        printf("\n> "); fflush(stdout);
        string line; int c; while ((c = getchar()) != EOF && c != '\n') if (c != '\r') line += (char)c;
        if (line.find_first_not_of(" \t") != string::npos) answer(line);
        if (c == EOF) break;
    }
}
#endif
