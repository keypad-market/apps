// Flip port: connects doomgeneric to an Android surface, keypad and activity. GPL-2.0-or-later.
#include <android/keycodes.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <pthread.h>
#include <stdbool.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "d_event.h"
#include "doomgeneric.h"
#include "doomkeys.h"
#include "doomstat.h"
#include "g_game.h"
#include "i_video.h"
#include "m_controls.h"
#include "port.h"

#define AUTO_SAVE_SLOT 5

extern int vanilla_savegame_limit;

extern boolean menuactive, automapactive, messageNeedsInput;
extern int joybspeed, messageToPrint, screenblocks, detailLevel;
void R_SetViewSize(int blocks, int detail);

JavaVM *port_vm;
jclass port_music;

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t wake = PTHREAD_COND_INITIALIZER;
static ANativeWindow *window;
static bool sideways, always_run, layout_changed = true;
static bool app_paused;
static int save_frames;
static uint32_t paused_ms, frames;

static char *args[24];
static int arg_count;

#define QUEUE 64
static unsigned short queue[QUEUE];
static int queue_start, queue_end;
static unsigned char pressed_as[256];

static uint32_t now_ms(void)
{
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000u + t.tv_nsec / 1000000;
}

uint32_t DG_GetTicksMs(void) { return now_ms() - paused_ms; }

void DG_SleepMs(uint32_t ms)
{
    struct timespec t = {ms / 1000, ms % 1000 * 1000000};
    nanosleep(&t, NULL);
}

void DG_SetWindowTitle(const char *title) {}

void DG_Init(void)
{
    key_prevweapon = '[';
    key_nextweapon = ']';
}

static void push(int key, bool down)
{
    int next = (queue_end + 1) % QUEUE;
    if (next == queue_start) return;
    queue[queue_end] = (down ? 0x100 : 0) | key;
    queue_end = next;
}

// Hands over one event per poll, so a quick tap is still seen as pressed for a whole game tic.
int DG_GetKey(int *pressed, unsigned char *key)
{
    static bool gave_one;
    int found = 0;
    pthread_mutex_lock(&lock);
    if (gave_one) {
        gave_one = false;
    } else if (queue_start != queue_end) {
        *pressed = queue[queue_start] >> 8;
        *key = queue[queue_start] & 0xff;
        queue_start = (queue_start + 1) % QUEUE;
        // The engine stops polling by itself after a release.
        gave_one = *pressed;
        found = 1;
    }
    pthread_mutex_unlock(&lock);
    return found;
}

static int menu_key(int code)
{
    bool question = messageToPrint && messageNeedsInput;
    switch (code) {
        case AKEYCODE_DPAD_UP: case AKEYCODE_2: return KEY_UPARROW;
        case AKEYCODE_DPAD_DOWN: case AKEYCODE_8: return KEY_DOWNARROW;
        case AKEYCODE_DPAD_LEFT: case AKEYCODE_4: return KEY_LEFTARROW;
        case AKEYCODE_DPAD_RIGHT: case AKEYCODE_6: return KEY_RIGHTARROW;
        case AKEYCODE_DPAD_CENTER: case AKEYCODE_ENTER: case AKEYCODE_5: return question ? 'y' : KEY_ENTER;
        default: return question ? 'n' : KEY_ESCAPE;
    }
}

static int game_key(int code)
{
    switch (code) {
        case AKEYCODE_DPAD_UP: case AKEYCODE_2: return KEY_UPARROW;
        case AKEYCODE_DPAD_DOWN: case AKEYCODE_8: return KEY_DOWNARROW;
        case AKEYCODE_DPAD_LEFT: case AKEYCODE_4: return KEY_LEFTARROW;
        case AKEYCODE_DPAD_RIGHT: case AKEYCODE_6: return KEY_RIGHTARROW;
        case AKEYCODE_1: return KEY_STRAFE_L;
        case AKEYCODE_3: return KEY_STRAFE_R;
        case AKEYCODE_DPAD_CENTER: case AKEYCODE_ENTER: case AKEYCODE_5: return KEY_FIRE;
        case AKEYCODE_0: return KEY_USE;
        case AKEYCODE_STAR: return '[';
        case AKEYCODE_POUND: return ']';
        case AKEYCODE_7: return automapactive ? '-' : 0;
        case AKEYCODE_9: return automapactive ? '=' : 0;
        case AKEYCODE_SOFT_RIGHT: return KEY_TAB;
        case AKEYCODE_SOFT_LEFT: case AKEYCODE_MENU: case AKEYCODE_BACK: return KEY_ESCAPE;
        default: return 0;
    }
}

static void show_frame(void)
{
    if (sideways) ANativeWindow_setBuffersGeometry(window, SCREENHEIGHT, SCREENWIDTH, WINDOW_FORMAT_RGBX_8888);
    else ANativeWindow_setBuffersGeometry(window, SCREENWIDTH, SCREENHEIGHT, WINDOW_FORMAT_RGBX_8888);
    ANativeWindow_Buffer out;
    if (ANativeWindow_lock(window, &out, NULL) != 0) return;
    const uint32_t *in = DG_ScreenBuffer;
    uint32_t *bits = out.bits;
    for (int y = 0; y < SCREENHEIGHT; y++) {
        // Sideways: the picture's top is at the phone's right edge.
        uint32_t *to = sideways ? bits + (SCREENHEIGHT - 1 - y) : bits + y * out.stride;
        int step = sideways ? out.stride : 1;
        for (int x = 0; x < SCREENWIDTH; x++, to += step) {
            uint32_t c = *in++;
            *to = (c & 0xff00) | (c >> 16 & 0xff) | (c & 0xff) << 16;
        }
    }
    ANativeWindow_unlockAndPost(window);
}

#ifndef NDEBUG
#include "m_argv.h"
#include "p_local.h"
#include "r_local.h"

// Debug check, run with -tour: looks four ways from every object in every level, so any level that
// goes past the engine's fixed limits stops here with its error instead of in someone's game.
extern gameaction_t gameaction;
static void tour(void)
{
    static int level;
    // Only once the level asked for has really started.
    if (level && level <= 36 && (gamestate != GS_LEVEL || gameaction != ga_nothing || leveltime < 2 ||
        (gamemode == commercial ? gamemap != level : (gameepisode - 1) * 9 + gamemap != level))) return;
    if (level) {
        mobj_t *me = players[0].mo;
        fixed_t x = me->x, y = me->y, z = players[0].viewz;
        angle_t angle = me->angle;
        int views = 0, planes = 0, segs = 0, sprites = 0;
        for (thinker_t *t = thinkercap.next; t != &thinkercap; t = t->next) {
            if (t->function.acp1 != (actionf_p1) P_MobjThinker) continue;
            mobj_t *spot = (mobj_t *) t;
            me->x = spot->x;
            me->y = spot->y;
            players[0].viewz = spot->z + 41 * FRACUNIT;
            for (int turn = 0; turn < 4; turn++, views++) {
                me->angle = turn * ANG90 + ANG45;
                R_RenderPlayerView(&players[0]);
                extern visplane_t visplanes[], *lastvisplane;
                planes = lastvisplane - visplanes > planes ? lastvisplane - visplanes : planes;
                segs = ds_p - drawsegs > segs ? ds_p - drawsegs : segs;
                sprites = vissprite_p - vissprites > sprites ? vissprite_p - vissprites : sprites;
            }
        }
        me->x = x;
        me->y = y;
        me->angle = angle;
        players[0].viewz = z;
        __android_log_print(4, "freedoom", "TOUR E%dM%02d views %d planes %d segs %d sprites %d",
                            gameepisode, gamemap, views, planes, segs, sprites);
    }
    int count = gamemode == commercial ? 32 : 36;
    if (level >= count) {
        if (level > count) return;
        __android_log_print(4, "freedoom", "TOUR DONE %d levels", count);
        level = 1000;
        return;
    }
    if (gamemode == commercial) G_DeferedInitNew(sk_hard, 1, level + 1);
    else G_DeferedInitNew(sk_hard, level / 9 + 1, level % 9 + 1);
    level++;
}
#endif

void DG_DrawFrame(void)
{
#ifndef NDEBUG
    if (M_CheckParm("-tour")) tour();
#endif
    pthread_mutex_lock(&lock);
    if (layout_changed) {
        layout_changed = false;
        // Upright, the activity draws its own larger status bar, so the engine's goes.
        screenblocks = sideways ? 10 : 11;
        R_SetViewSize(screenblocks, detailLevel);
        // The original's own trick for always running: a joystick run button that can't exist.
        joybspeed = always_run ? 29 : 2;
        // Big levels make bigger saves than the original could load.
        vanilla_savegame_limit = 0;
    }
    if (window) show_frame();
    frames++;
    if (app_paused && save_frames > 0) {
        save_frames--;
    } else if (app_paused) {
        uint32_t since = now_ms();
        while (app_paused) pthread_cond_wait(&wake, &lock);
        paused_ms += now_ms() - since;
    }
    pthread_mutex_unlock(&lock);
}

static void *run(void *unused)
{
    JNIEnv *env;
    (*port_vm)->AttachCurrentThread(port_vm, &env, NULL);
    doomgeneric_Create(arg_count, args);
    for (;;) doomgeneric_Tick();
}

#define EXPORT(type, name) JNIEXPORT type JNICALL Java_io_github_djmcc34_freedoom_Engine_##name

EXPORT(void, start)(JNIEnv *env, jobject self, jstring folder, jobjectArray given)
{
    // The engine keeps its settings and saves in the current folder.
    const char *path = (*env)->GetStringUTFChars(env, folder, NULL);
    chdir(path);
    (*env)->ReleaseStringUTFChars(env, folder, path);
    (*env)->GetJavaVM(env, &port_vm);
    port_music = (*env)->NewGlobalRef(env, (*env)->FindClass(env, "io/github/djmcc34/freedoom/Music"));
    args[arg_count++] = "freedoom";
    int count = (*env)->GetArrayLength(env, given);
    for (int i = 0; i < count && arg_count < 23; i++) {
        jstring s = (*env)->GetObjectArrayElement(env, given, i);
        const char *text = (*env)->GetStringUTFChars(env, s, NULL);
        args[arg_count++] = strdup(text);
        (*env)->ReleaseStringUTFChars(env, s, text);
    }
    pthread_attr_t big;
    pthread_attr_init(&big);
    pthread_attr_setstacksize(&big, 4 << 20);
    pthread_t thread;
    pthread_create(&thread, &big, run, NULL);
}

EXPORT(void, surface)(JNIEnv *env, jobject self, jobject surface)
{
    pthread_mutex_lock(&lock);
    if (window) ANativeWindow_release(window);
    window = surface ? ANativeWindow_fromSurface(env, surface) : NULL;
    if (window && DG_ScreenBuffer && app_paused) show_frame();
    pthread_mutex_unlock(&lock);
}

EXPORT(void, layout)(JNIEnv *env, jobject self, jboolean value, jboolean run_always)
{
    pthread_mutex_lock(&lock);
    sideways = value;
    always_run = run_always;
    layout_changed = true;
    pthread_mutex_unlock(&lock);
}

EXPORT(void, key)(JNIEnv *env, jobject self, jint code, jboolean down)
{
    if (code < 0 || code > 255) return;
    pthread_mutex_lock(&lock);
    // Released as whatever it was pressed as, even if a menu opened in between.
    if (down) {
        bool in_menu = menuactive || messageToPrint;
        pressed_as[code] = in_menu ? menu_key(code) : game_key(code);
        if (pressed_as[code]) push(pressed_as[code], true);
    } else if (pressed_as[code]) {
        push(pressed_as[code], false);
        pressed_as[code] = 0;
    }
    pthread_mutex_unlock(&lock);
}

// Pausing in a level first saves it, as Android may end the app while it is away.
EXPORT(void, pause)(JNIEnv *env, jobject self, jboolean value)
{
    pthread_mutex_lock(&lock);
    if (value && !app_paused) {
        for (int i = 0; i < 256; i++) if (pressed_as[i]) {
            push(pressed_as[i], false);
            pressed_as[i] = 0;
        }
        save_frames = 0;
        if (usergame && !demoplayback && gamestate == GS_LEVEL && players[consoleplayer].playerstate == PST_LIVE) {
            G_SaveGame(AUTO_SAVE_SLOT, "AUTO SAVE");
            save_frames = 8;
        }
    }
    app_paused = value;
    pthread_cond_signal(&wake);
    pthread_mutex_unlock(&lock);
    if (value) port_silence();
    port_sound_pause(value);
}

// health, armor, ammo or -1, keys as bits, weapon, playing, episode, map, frames, leveltime, menu, automap
EXPORT(void, stats)(JNIEnv *env, jobject self, jintArray into)
{
    player_t *p = &players[consoleplayer];
    ammotype_t type = weaponinfo[p->readyweapon].ammo;
    int keys = 0;
    for (int i = 0; i < NUMCARDS; i++) if (p->cards[i]) keys |= 1 << i % 3;
    jint out[12] = {
        p->health, p->armorpoints, type == am_noammo ? -1 : p->ammo[type], keys, p->readyweapon,
        gamestate == GS_LEVEL, gamemode == commercial ? 0 : gameepisode, gamemap, frames, leveltime, menuactive, automapactive,
    };
    (*env)->SetIntArrayRegion(env, into, 0, 12, out);
}
