// Counts, for each frame, how often the app draws into a picture of its own before it draws into the window, and how many
// dots those pictures have. On a TV's graphics chip each of them is a stop: the screen is put aside and fetched again.
// `frames.py --passes` builds it, loads it into the Linux app and reads what it writes to the file in PASSES.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

static void *(*real_dlsym)(void *, const char *);
static void *(*get_address)(const char *);
static void (*bind_real)(unsigned, unsigned);
static void (*viewport_real)(int, int, int, int);
static void (*arrays_real)(unsigned, int, int);
static void (*elements_real)(unsigned, int, unsigned, const void *);
static unsigned (*egl_swap_real)(void *, void *);
static void (*glx_swap_real)(void *, unsigned long);

static unsigned bound;
static int fresh, width, height, pictures;
static long dots;

static void bind(unsigned target, unsigned framebuffer) {
    // GL_FRAMEBUFFER and GL_DRAW_FRAMEBUFFER.
    if (target == 0x8D40 || target == 0x8CA9) {
        fresh |= framebuffer != bound;
        bound = framebuffer;
    }
    bind_real(target, framebuffer);
}

static void viewport(int x, int y, int w, int h) {
    width = w;
    height = h;
    viewport_real(x, y, w, h);
}

static void drawn(void) {
    if (fresh && bound) {
        pictures++;
        dots += (long)width * height;
    }
    fresh = 0;
}

static void arrays(unsigned mode, int first, int count) {
    drawn();
    arrays_real(mode, first, count);
}

static void elements(unsigned mode, int count, unsigned kind, const void *indices) {
    drawn();
    elements_real(mode, count, kind, indices);
}

static void frame(void) {
    static FILE *out;
    if (!out) out = fopen(getenv("PASSES"), "w");
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    fprintf(out, "%lld %d %ld\n", now.tv_sec * 1000000LL + now.tv_nsec / 1000, pictures, dots);
    fflush(out);
    pictures = 0;
    dots = 0;
}

static unsigned egl_swap(void *display, void *surface) {
    frame();
    return egl_swap_real(display, surface);
}

static void glx_swap(void *display, unsigned long drawable) {
    frame();
    glx_swap_real(display, drawable);
}

static void *watched(const char *name, void *address) {
    static const struct { const char *name; void *real, *ours; } all[] = {
        {"glBindFramebuffer", &bind_real, bind}, {"glViewport", &viewport_real, viewport},
        {"glDrawArrays", &arrays_real, arrays},  {"glDrawElements", &elements_real, elements},
        {"eglSwapBuffers", &egl_swap_real, egl_swap}, {"glXSwapBuffers", &glx_swap_real, glx_swap},
    };
    for (size_t at = 0; address && at < sizeof all / sizeof *all; at++) {
        if (!strcmp(name, all[at].name)) {
            *(void **)all[at].real = address;
            return all[at].ours;
        }
    }
    return address;
}

static void *address_of(const char *name) { return watched(name, get_address(name)); }

void *dlsym(void *library, const char *name) {
    if (!real_dlsym) *(void **)&real_dlsym = dlvsym(RTLD_NEXT, "dlsym", "GLIBC_2.34");
    if (!real_dlsym) *(void **)&real_dlsym = dlvsym(RTLD_NEXT, "dlsym", "GLIBC_2.2.5");
    void *address = real_dlsym(library, name);
    if (address && (!strcmp(name, "eglGetProcAddress") || !strncmp(name, "glXGetProcAddress", 17))) {
        *(void **)&get_address = address;
        return address_of;
    }
    return watched(name, address);
}
