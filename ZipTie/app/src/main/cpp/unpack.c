// Reads a RAR or 7z archive and writes what is in it to a pipe. It runs in a process without any rights (UnpackService).
// The other end of the pipe is Wire.kt; numbers are big-endian there.
#include <errno.h>
#include <jni.h>
#include <locale.h>
#include <poll.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/stat.h>
#include <unistd.h>
#include "archive.h"
#include "archive_entry.h"

enum { ENTRY = 1, DATA = 2, ENTRY_END = 3, ENTRY_FAILED = 4, FAILED = 5, END = 6 };
enum { IS_FILE = 0, IS_FOLDER = 1, IS_OTHER = 2 };

// What unpacking may take on top of what the process has: enough for a 64 MB dictionary, and it leaves the phone some.
#define MEMORY (150L << 20)

struct job {
    int in, out;
    int closed; // the app stopped listening
    size_t used;
    uint8_t to[1 << 16];
    uint8_t from[1 << 16];
    uint8_t data[1 << 16];
};

static struct job job; // the service does one at a time
static volatile int stop;

static void flush(struct job *j) {
    size_t done = 0;
    while (done < j->used && !j->closed) {
        ssize_t n = write(j->out, j->to + done, j->used - done);
        if (n > 0) done += n;
        else if (n < 0 && errno != EINTR) j->closed = 1;
    }
    j->used = 0;
}

static void put(struct job *j, const void *what, size_t size) {
    const uint8_t *p = what;
    while (size > 0 && !j->closed) {
        if (j->used == sizeof j->to) flush(j);
        size_t n = sizeof j->to - j->used;
        if (n > size) n = size;
        memcpy(j->to + j->used, p, n);
        j->used += n;
        p += n;
        size -= n;
    }
}

static void number(struct job *j, uint64_t n, int bytes) {
    uint8_t b[8];
    for (int i = 0; i < bytes; i++) b[i] = n >> 8 * (bytes - 1 - i);
    put(j, b, bytes);
}

static void text(struct job *j, const char *s) {
    size_t n = s ? strlen(s) : 0;
    if (n > 65535) n = 0; // no file can have such a name
    number(j, n, 2);
    put(j, s, n);
}

static la_ssize_t on_read(struct archive *a, void *p, const void **buffer) {
    struct job *j = p;
    struct pollfd listening = {.fd = j->out};
    if (stop || j->closed || (poll(&listening, 1, 0) > 0 && listening.revents & POLLERR)) {
        archive_set_error(a, ECANCELED, "Stopped");
        return -1;
    }
    ssize_t n;
    do n = read(j->in, j->from, sizeof j->from); while (n < 0 && errno == EINTR);
    if (n < 0) archive_set_error(a, errno, "Read error");
    *buffer = j->from;
    return n;
}

static la_int64_t on_seek(struct archive *a, void *p, la_int64_t offset, int whence) {
    off64_t at = lseek64(((struct job *) p)->in, offset, whence);
    return at < 0 ? ARCHIVE_FATAL : at;
}

static la_int64_t on_skip(struct archive *a, void *p, la_int64_t request) {
    int in = ((struct job *) p)->in;
    struct stat64 s;
    off64_t at = lseek64(in, 0, SEEK_CUR);
    if (at < 0 || fstat64(in, &s) < 0 || request <= 0 || at >= s.st_size) return 0;
    if (request > s.st_size - at) request = s.st_size - at; // so that a cut-off file is noticed
    return lseek64(in, request, SEEK_CUR) < 0 ? 0 : request;
}

/** A small archive can ask for gigabytes. This makes that fail here, instead of Android ending other apps. */
static void limit_memory(void) {
    long used = 0;
    char line[128];
    FILE *f = fopen("/proc/self/status", "re");
    while (f && fgets(line, sizeof line, f)) if (sscanf(line, "VmData: %ld", &used) == 1) break;
    if (f) fclose(f);
    struct rlimit limit;
    if (used == 0 || getrlimit(RLIMIT_DATA, &limit) < 0) return;
    limit.rlim_cur = used * 1024 + MEMORY;
    setrlimit(RLIMIT_DATA, &limit);
}

static void read_all(struct job *j, struct archive *a, const uint8_t *wanted, int wanted_size) {
    struct archive_entry *e;
    for (int64_t index = 0; !j->closed; index++) {
        int r = archive_read_next_header(a, &e);
        if (r == ARCHIVE_EOF) {
            number(j, END, 1);
            return;
        }
        if (r < ARCHIVE_WARN) break;
        int type = archive_entry_filetype(e);
        int kind = archive_entry_hardlink_utf8(e) || archive_entry_symlink_utf8(e) ? IS_OTHER
                : type == AE_IFDIR ? IS_FOLDER : type == AE_IFREG || type == 0 ? IS_FILE : IS_OTHER; // 0: not told
        int locked = archive_entry_is_encrypted(e) > 0;
        number(j, ENTRY, 1);
        number(j, kind, 1);
        number(j, locked, 1);
        number(j, archive_entry_size_is_set(e) ? archive_entry_size(e) : -1, 8);
        text(j, archive_entry_pathname_utf8(e));
        if (kind == IS_FILE && !locked && index / 8 < wanted_size && wanted[index / 8] >> index % 8 & 1) {
            la_ssize_t n;
            while (!j->closed && (n = archive_read_data(a, j->data, sizeof j->data)) > 0) {
                number(j, DATA, 1);
                number(j, n, 4);
                put(j, j->data, n);
            }
            if (j->closed) return;
            if (n == ARCHIVE_FATAL) break;
            if (n < 0) {
                number(j, ENTRY_FAILED, 1);
                number(j, archive_errno(a) == ENOMEM, 1);
                text(j, archive_error_string(a));
                continue;
            }
        }
        number(j, ENTRY_END, 1);
    }
    number(j, FAILED, 1);
    number(j, archive_errno(a) == ENOMEM, 1);
    number(j, archive_read_has_encrypted_entries(a) > 0, 1);
    text(j, archive_error_string(a));
}

/** Going through a solid archive to a file at its end can take a minute without anything to send. */
JNIEXPORT void JNICALL Java_io_github_djmcc34_ziptie_UnpackService_stop(JNIEnv *env, jobject self) {
    stop = 1;
}

JNIEXPORT void JNICALL Java_io_github_djmcc34_ziptie_UnpackService_unpack(JNIEnv *env, jobject self, jint in, jint out, jbyteArray wanted) {
    setlocale(LC_ALL, "C.UTF-8"); // names with other letters
    limit_memory();
    stop = 0;
    memset(&job, 0, sizeof job);
    job.in = in;
    job.out = out;
    struct archive *a = archive_read_new();
    jbyte *bits = (*env)->GetByteArrayElements(env, wanted, NULL);
    if (a && bits) {
        archive_read_support_format_7zip(a);
        archive_read_support_format_rar(a);
        archive_read_support_format_rar5(a);
        archive_read_set_seek_callback(a, on_seek);
        // When opening fails, the first header fails too, with the same message.
        archive_read_open2(a, &job, NULL, on_read, on_skip, NULL);
        read_all(&job, a, (const uint8_t *) bits, (*env)->GetArrayLength(env, wanted));
    }
    if (bits) (*env)->ReleaseByteArrayElements(env, wanted, bits, JNI_ABORT);
    if (a) archive_read_free(a);
    flush(&job);
}
