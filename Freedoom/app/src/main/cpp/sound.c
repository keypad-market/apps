// Flip port: sound effects through AAudio; music goes to Android's own MIDI player. GPL-2.0-or-later.
#include <aaudio/AAudio.h>
#include <pthread.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

#include "deh_str.h"
#include "i_sound.h"
#include "m_misc.h"
#include "memio.h"
#include "mus2mid.h"
#include "port.h"
#include "w_wad.h"
#include "z_zone.h"

#define CHANNELS 16

// The engine's settings file refers to these.
int use_libsamplerate = 0;
float libsamplerate_scale = 0.65f;

typedef struct {
    const unsigned char *data;
    uint32_t length;
    uint64_t at;    // 32.32 fixed point
    uint64_t step;
    int left, right;
} voice_t;

static voice_t voices[CHANNELS];
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static AAudioStream *stream;
static int rate = 48000;

static aaudio_data_callback_result_t mix(AAudioStream *s, void *user, void *out, int32_t count)
{
    int16_t *to = out;
    pthread_mutex_lock(&lock);
    for (int i = 0; i < count; i++) {
        int left = 0, right = 0;
        for (int c = 0; c < CHANNELS; c++) {
            voice_t *v = &voices[c];
            if (!v->data) continue;
            uint32_t at = v->at >> 32;
            if (at >= v->length) {
                v->data = NULL;
                continue;
            }
            int sample = v->data[at] - 128;
            left += sample * v->left;
            right += sample * v->right;
            v->at += v->step;
        }
        // Volumes reach 127, so one full-scale voice is about half of 16 bits.
        *to++ = left > 32767 ? 32767 : left < -32768 ? -32768 : left;
        *to++ = right > 32767 ? 32767 : right < -32768 ? -32768 : right;
    }
    pthread_mutex_unlock(&lock);
    return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

// Its own lock: the mixer takes `lock`, and stopping a stream may wait for the mixer.
static pthread_mutex_t stream_lock = PTHREAD_MUTEX_INITIALIZER;
static int app_away;

// A running stream keeps the phone awake even when it only plays silence.
void port_sound_pause(int paused)
{
    pthread_mutex_lock(&stream_lock);
    app_away = paused;
    if (stream && paused) AAudioStream_requestPause(stream);
    else if (stream) AAudioStream_requestStart(stream);
    pthread_mutex_unlock(&stream_lock);
}

static boolean stream_open(void);

static void *reopen(void *unused)
{
    pthread_mutex_lock(&stream_lock);
    if (stream) AAudioStream_close(stream);
    stream = NULL;
    pthread_mutex_unlock(&stream_lock);
    stream_open();
    return NULL;
}

// Plugging in or removing headphones ends the stream. It can't be closed from inside this call.
static void lost(AAudioStream *s, void *user, aaudio_result_t error)
{
    pthread_t thread;
    if (error == AAUDIO_ERROR_DISCONNECTED && pthread_create(&thread, NULL, reopen, NULL) == 0) pthread_detach(thread);
}

static boolean stream_open(void)
{
    AAudioStreamBuilder *builder;
    AAudioStream *opened;
    if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK) return false;
    AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_I16);
    AAudioStreamBuilder_setChannelCount(builder, 2);
    AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setUsage(builder, AAUDIO_USAGE_GAME);
    AAudioStreamBuilder_setDataCallback(builder, mix, NULL);
    AAudioStreamBuilder_setErrorCallback(builder, lost, NULL);
    aaudio_result_t result = AAudioStreamBuilder_openStream(builder, &opened);
    AAudioStreamBuilder_delete(builder);
    if (result != AAUDIO_OK) return false;
    rate = AAudioStream_getSampleRate(opened);
    pthread_mutex_lock(&stream_lock);
    stream = opened;
    if (!app_away) AAudioStream_requestStart(stream);  // the app can be left while it loads
    pthread_mutex_unlock(&stream_lock);
    return true;
}

static boolean sfx_init(boolean prefix)
{
    return stream_open();
}

static void sfx_shutdown(void)
{
    if (stream) AAudioStream_close(stream);
    stream = NULL;
}

static int sfx_lump(sfxinfo_t *sfx)
{
    char name[16];
    if (sfx->link) sfx = sfx->link;
    snprintf(name, sizeof name, "ds%s", DEH_String(sfx->name));
    return W_GetNumForName(name);
}

static void sfx_params(int channel, int volume, int separation)
{
    if (channel < 0 || channel >= CHANNELS) return;
    pthread_mutex_lock(&lock);
    voices[channel].left = volume * (254 - separation) / 254;
    voices[channel].right = volume * separation / 254;
    pthread_mutex_unlock(&lock);
}

static int sfx_start(sfxinfo_t *sfx, int channel, int volume, int separation)
{
    if (channel < 0 || channel >= CHANNELS) return -1;
    int size = W_LumpLength(sfx->lumpnum);
    const unsigned char *lump = W_CacheLumpNum(sfx->lumpnum, PU_STATIC);
    // Header: format 3, sample rate, sample count; 16 samples of padding at each end.
    if (size < 48 || lump[0] != 3 || lump[1] != 0) return -1;
    uint32_t hz = lump[2] | lump[3] << 8;
    uint32_t length = lump[4] | lump[5] << 8 | lump[6] << 16 | (uint32_t) lump[7] << 24;
    if (length > (uint32_t) size - 8) length = size - 8;
    if (length <= 32) return -1;
    pthread_mutex_lock(&lock);
    voices[channel].data = lump + 24;
    voices[channel].length = length - 32;
    voices[channel].at = 0;
    voices[channel].step = ((uint64_t) hz << 32) / rate;
    pthread_mutex_unlock(&lock);
    sfx_params(channel, volume, separation);
    return channel;
}

static void sfx_stop(int channel)
{
    if (channel < 0 || channel >= CHANNELS) return;
    pthread_mutex_lock(&lock);
    voices[channel].data = NULL;
    pthread_mutex_unlock(&lock);
}

void port_silence(void)
{
    for (int i = 0; i < CHANNELS; i++) sfx_stop(i);
}

static boolean sfx_playing(int channel)
{
    if (channel < 0 || channel >= CHANNELS) return false;
    pthread_mutex_lock(&lock);
    boolean playing = voices[channel].data != NULL;
    pthread_mutex_unlock(&lock);
    return playing;
}

static void nothing(void) {}

static snddevice_t devices[] = {SNDDEVICE_SB};

sound_module_t DG_sound_module = {
    devices, 1, sfx_init, sfx_shutdown, sfx_lump, nothing, sfx_params, sfx_start, sfx_stop, sfx_playing, NULL,
};

// Music. Everything is called from the engine's thread, which is attached to Java.

static char song_path[512];
static boolean song_on;

static void music(const char *method, const char *path, int value)
{
    JNIEnv *env;
    if ((*port_vm)->GetEnv(port_vm, (void **) &env, JNI_VERSION_1_6) != JNI_OK) return;
    jmethodID id = (*env)->GetStaticMethodID(env, port_music, method, path ? "(Ljava/lang/String;I)V" : "(I)V");
    if (path) {
        jstring s = (*env)->NewStringUTF(env, path);
        (*env)->CallStaticVoidMethod(env, port_music, id, s, value);
        (*env)->DeleteLocalRef(env, s);
    } else {
        (*env)->CallStaticVoidMethod(env, port_music, id, value);
    }
}

static boolean music_init(void) { return true; }
static void music_volume(int volume) { music("volume", NULL, volume); }
static void music_pause(void) { music("hold", NULL, 1); }
static void music_resume(void) { music("hold", NULL, 0); }

static void *music_register(void *data, int length)
{
    if (!getcwd(song_path, sizeof song_path - 10)) return NULL;
    strcat(song_path, "/song.mid");
    if (length > 4 && !memcmp(data, "MThd", 4)) return M_WriteFile(song_path, data, length) ? song_path : NULL;
    MEMFILE *in = mem_fopen_read(data, length);
    MEMFILE *out = mem_fopen_write();
    void *midi;
    size_t size;
    boolean ok = mus2mid(in, out) == 0;
    mem_get_buf(out, &midi, &size);
    ok = ok && M_WriteFile(song_path, midi, size);
    mem_fclose(in);
    mem_fclose(out);
    return ok ? song_path : NULL;
}

static void music_unregister(void *handle) {}

static void music_play(void *handle, boolean looping)
{
    if (!handle) return;
    song_on = true;
    music("play", handle, looping);
}

static void music_stop(void)
{
    song_on = false;
    music("stop", NULL, 0);
}

static boolean music_playing(void) { return song_on; }

music_module_t DG_music_module = {
    devices, 1, music_init, music_stop, music_volume, music_pause, music_resume, music_register, music_unregister,
    music_play, music_stop, music_playing, NULL,
};
