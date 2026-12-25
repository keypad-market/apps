// Joins Simon Tatham's puzzle engine to Engine.kt and Board.kt.
#include <android/log.h>
#include <jni.h>
#include <stdarg.h>
#include <stdlib.h>
#include <string.h>
#include <sys/time.h>
#include "puzzles.h"

struct frontend {
    midend *me;
    JNIEnv *env;
    jobject board;
    int *colours;
    bool timer;
    int blitters;
};

struct blitter {
    int id, w, h;
};

static jmethodID m_rect, m_line, m_poly, m_circle, m_text, m_clip, m_unclip, m_save, m_load, m_free, m_status;

#define FE ((frontend *) dr->handle)
#define CALL(method, ...) (*FE->env)->CallVoidMethod(FE->env, FE->board, method, __VA_ARGS__)
#define COLOUR(c) ((c) < 0 ? 0 : FE->colours[c])

void fatal(const char *format, ...)
{
    va_list args;
    va_start(args, format);
    __android_log_vprint(ANDROID_LOG_ERROR, "puzzlebox", format, args);
    va_end(args);
    abort();
}

void get_random_seed(void **seed, int *size)
{
    struct timeval *now = snew(struct timeval);
    gettimeofday(now, NULL);
    *seed = now;
    *size = sizeof *now;
}

void frontend_default_colour(frontend *fe, float *output) { output[0] = output[1] = output[2] = 0.85f; }
void activate_timer(frontend *fe) { fe->timer = true; }
void deactivate_timer(frontend *fe) { fe->timer = false; }
int allow_flash(frontend *fe) { return true; }
void android_completed(frontend *fe) {}

static void draw_text_(drawing *dr, int x, int y, int font, int size, int align, int colour, const char *text)
{
    jstring s = (*FE->env)->NewStringUTF(FE->env, text);
    CALL(m_text, x, y, size, align, COLOUR(colour), s);
    (*FE->env)->DeleteLocalRef(FE->env, s);
}

static void draw_rect_(drawing *dr, int x, int y, int w, int h, int colour)
{
    CALL(m_rect, x, y, w, h, COLOUR(colour));
}

static void thick_line(drawing *dr, float thickness, float x1, float y1, float x2, float y2, int colour)
{
    CALL(m_line, thickness, x1, y1, x2, y2, COLOUR(colour));
}

static void line(drawing *dr, int x1, int y1, int x2, int y2, int colour)
{
    thick_line(dr, 1, x1, y1, x2, y2, colour);
}

static void thick_polygon(drawing *dr, float thickness, const int *coords, int points, int fill, int outline)
{
    jintArray array = (*FE->env)->NewIntArray(FE->env, points * 2);
    (*FE->env)->SetIntArrayRegion(FE->env, array, 0, points * 2, coords);
    CALL(m_poly, thickness, array, COLOUR(fill), COLOUR(outline));
    (*FE->env)->DeleteLocalRef(FE->env, array);
}

static void polygon(drawing *dr, const int *coords, int points, int fill, int outline)
{
    thick_polygon(dr, 1, coords, points, fill, outline);
}

static void thick_circle(drawing *dr, float thickness, float x, float y, float radius, int fill, int outline)
{
    CALL(m_circle, thickness, x, y, radius, COLOUR(fill), COLOUR(outline));
}

static void circle(drawing *dr, int x, int y, int radius, int fill, int outline)
{
    thick_circle(dr, 1, x, y, radius, fill, outline);
}

static void clip_(drawing *dr, int x, int y, int w, int h) { CALL(m_clip, x, y, w, h); }
static void unclip_(drawing *dr) { (*FE->env)->CallVoidMethod(FE->env, FE->board, m_unclip); }
static void nothing(drawing *dr) {}
static void changed_state_(drawing *dr, int can_undo, int can_redo) {}
static void inertia_follow_(drawing *dr, bool is_solved) {}

static void status_bar_(drawing *dr, const char *text)
{
    jstring s = (*FE->env)->NewStringUTF(FE->env, text);
    CALL(m_status, s);
    (*FE->env)->DeleteLocalRef(FE->env, s);
}

static blitter *blitter_new_(drawing *dr, int w, int h)
{
    blitter *b = snew(blitter);
    b->id = FE->blitters++;
    b->w = w;
    b->h = h;
    return b;
}

static void blitter_free_(drawing *dr, blitter *b)
{
    CALL(m_free, b->id);
    sfree(b);
}

static void blitter_save_(drawing *dr, blitter *b, int x, int y) { CALL(m_save, b->id, x, y, b->w, b->h); }
static void blitter_load_(drawing *dr, blitter *b, int x, int y) { CALL(m_load, b->id, x, y); }
static char *text_fallback_(drawing *dr, const char *const *strings, int count) { return dupstr(strings[0]); }

static const drawing_api api = {
    .version = 1,
    .draw_text = draw_text_,
    .draw_rect = draw_rect_,
    .draw_line = line,
    .draw_polygon = polygon,
    .draw_thick_polygon = thick_polygon,
    .draw_circle = circle,
    .draw_thick_circle = thick_circle,
    .clip = clip_,
    .unclip = unclip_,
    .start_draw = nothing,
    .end_draw = nothing,
    .status_bar = status_bar_,
    .blitter_new = blitter_new_,
    .blitter_free = blitter_free_,
    .blitter_save = blitter_save_,
    .blitter_load = blitter_load_,
    .text_fallback = text_fallback_,
    .changed_state = changed_state_,
    .purging_states = nothing,
    .draw_thick_line = thick_line,
    .inertia_follow = inertia_follow_,
};

#define EXPORT(type, name) JNIEXPORT type JNICALL Java_io_github_djmcc34_puzzlebox_Engine_##name
#define OPEN frontend *fe = (frontend *) (intptr_t) handle; fe->env = env

EXPORT(jlong, open)(JNIEnv *env, jobject self, jobject board, jint game)
{
    if (!m_rect) {
        // Every puzzle shows its cursor from the start, not only after the first arrow key.
        setenv("PUZZLES_SHOW_CURSOR", "y", 1);
        jclass c = (*env)->GetObjectClass(env, board);
        m_line = (*env)->GetMethodID(env, c, "line", "(FFFFFI)V");
        m_poly = (*env)->GetMethodID(env, c, "polygon", "(F[III)V");
        m_circle = (*env)->GetMethodID(env, c, "circle", "(FFFFII)V");
        m_text = (*env)->GetMethodID(env, c, "text", "(IIIIILjava/lang/String;)V");
        m_clip = (*env)->GetMethodID(env, c, "clip", "(IIII)V");
        m_unclip = (*env)->GetMethodID(env, c, "unclip", "()V");
        m_save = (*env)->GetMethodID(env, c, "savePart", "(IIIII)V");
        m_load = (*env)->GetMethodID(env, c, "loadPart", "(III)V");
        m_free = (*env)->GetMethodID(env, c, "freePart", "(I)V");
        m_status = (*env)->GetMethodID(env, c, "status", "(Ljava/lang/String;)V");
        m_rect = (*env)->GetMethodID(env, c, "rect", "(IIIII)V");
    }
    frontend *fe = snew(frontend);
    memset(fe, 0, sizeof *fe);
    fe->env = env;
    fe->board = (*env)->NewGlobalRef(env, board);
    fe->me = midend_new(fe, gamelist[game], &api, fe);
    int count;
    float *rgb = midend_colours(fe->me, &count);
    fe->colours = snewn(count, int);
    for (int i = 0; i < count; i++) {
        fe->colours[i] = 0xFF << 24 | (int) (rgb[i * 3] * 255) << 16 | (int) (rgb[i * 3 + 1] * 255) << 8 |
                         (int) (rgb[i * 3 + 2] * 255);
    }
    sfree(rgb);
    return (jlong) (intptr_t) fe;
}

EXPORT(void, close)(JNIEnv *env, jobject self, jlong handle)
{
    OPEN;
    midend_free(fe->me);
    (*env)->DeleteGlobalRef(env, fe->board);
    sfree(fe->colours);
    sfree(fe);
}

static int list_presets(JNIEnv *env, const game *g, struct preset_menu *menu, int tile, int w, int h,
                        jobjectArray into, int n)
{
    for (int i = 0; i < menu->n_entries; i++) {
        struct preset_menu_entry *entry = &menu->entries[i];
        if (entry->submenu) {
            n = list_presets(env, g, entry->submenu, tile, w, h, into, n);
            continue;
        }
        int x, y;
        g->compute_size(entry->params, tile, NULL, &x, &y);
        if (x > w || y > h) continue;
        if (into) {
            char *code = g->encode_params(entry->params, true);
            (*env)->SetObjectArrayElement(env, into, n, (*env)->NewStringUTF(env, entry->title));
            (*env)->SetObjectArrayElement(env, into, n + 1, (*env)->NewStringUTF(env, code));
            sfree(code);
        }
        n += 2;
    }
    return n;
}

// Title and code of every built-in size whose squares are at least `tile` pixels here.
EXPORT(jobjectArray, presets)(JNIEnv *env, jobject self, jlong handle, jint tile, jint w, jint h)
{
    OPEN;
    const game *g = midend_which_game(fe->me);
    struct preset_menu *menu = midend_get_presets(fe->me, NULL);
    int n = list_presets(env, g, menu, tile, w, h, NULL, 0);
    jobjectArray all = (*env)->NewObjectArray(env, n, (*env)->FindClass(env, "java/lang/String"), NULL);
    list_presets(env, g, menu, tile, w, h, all, 0);
    return all;
}

EXPORT(void, create)(JNIEnv *env, jobject self, jlong handle, jstring code)
{
    OPEN;
    const game *g = midend_which_game(fe->me);
    const char *s = (*env)->GetStringUTFChars(env, code, NULL);
    game_params *params = g->default_params();
    g->decode_params(params, s);
    (*env)->ReleaseStringUTFChars(env, code, s);
    if (!g->validate_params(params, true)) midend_set_params(fe->me, params);
    g->free_params(params);
    midend_new_game(fe->me);
}

struct buffer {
    char *data;
    int size, used;
};

static void write_buffer(void *context, const void *data, int size)
{
    struct buffer *b = context;
    if (b->used + size > b->size) {
        b->size = (b->used + size) * 2;
        b->data = sresize(b->data, b->size, char);
    }
    memcpy(b->data + b->used, data, size);
    b->used += size;
}

static bool read_buffer(void *context, void *into, int size)
{
    struct buffer *b = context;
    if (size > b->size - b->used) return false;
    memcpy(into, b->data + b->used, size);
    b->used += size;
    return true;
}

EXPORT(jbyteArray, save)(JNIEnv *env, jobject self, jlong handle)
{
    OPEN;
    struct buffer b = {0};
    midend_serialise(fe->me, write_buffer, &b);
    jbyteArray saved = (*env)->NewByteArray(env, b.used);
    (*env)->SetByteArrayRegion(env, saved, 0, b.used, (jbyte *) b.data);
    sfree(b.data);
    return saved;
}

EXPORT(jboolean, load)(JNIEnv *env, jobject self, jlong handle, jbyteArray saved)
{
    OPEN;
    struct buffer b = {0};
    b.size = (*env)->GetArrayLength(env, saved);
    b.data = snewn(b.size + 1, char);
    (*env)->GetByteArrayRegion(env, saved, 0, b.size, (jbyte *) b.data);
    const char *error = midend_deserialise(fe->me, read_buffer, &b);
    if (error) __android_log_print(ANDROID_LOG_ERROR, "puzzlebox", "load: %s", error);
    sfree(b.data);
    return !error;
}

// Fits the puzzle into w x h and returns the size it really takes.
EXPORT(jintArray, resize)(JNIEnv *env, jobject self, jlong handle, jint w, jint h)
{
    OPEN;
    int size[] = {w, h};
    midend_size(fe->me, &size[0], &size[1], true, 1.0);
    jintArray result = (*env)->NewIntArray(env, 2);
    (*env)->SetIntArrayRegion(env, result, 0, 2, size);
    return result;
}

EXPORT(void, redraw)(JNIEnv *env, jobject self, jlong handle) { OPEN; midend_force_redraw(fe->me); }
EXPORT(void, key)(JNIEnv *env, jobject self, jlong handle, jint key) { OPEN; midend_process_key(fe->me, 0, 0, key); }
EXPORT(void, tick)(JNIEnv *env, jobject self, jlong handle, jfloat seconds) { OPEN; midend_timer(fe->me, seconds); }
EXPORT(void, restart)(JNIEnv *env, jobject self, jlong handle) { OPEN; midend_restart_game(fe->me); }

EXPORT(jstring, solve)(JNIEnv *env, jobject self, jlong handle)
{
    OPEN;
    const char *error = midend_solve(fe->me);
    return error ? (*env)->NewStringUTF(env, error) : NULL;
}

// Bits: 1 can undo, 2 can redo, 4 solved, 8 lost, 16 something is moving.
EXPORT(jint, state)(JNIEnv *env, jobject self, jlong handle)
{
    OPEN;
    int status = midend_status(fe->me);
    return midend_can_undo(fe->me) | midend_can_redo(fe->me) << 1 | (status > 0) << 2 | (status < 0) << 3 | fe->timer << 4;
}

EXPORT(jstring, label)(JNIEnv *env, jobject self, jlong handle, jint key)
{
    OPEN;
    return (*env)->NewStringUTF(env, midend_current_key_label(fe->me, key));
}
