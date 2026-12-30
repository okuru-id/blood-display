/* PipeWire side of blood-display: a thin C shim.
 *
 * Why C: PipeWire hands out frames through callbacks, builds its parameters
 * with static inline functions from headers (spa_pod_builder), and calls its
 * loop through macros. Blood's FFI reaches exported functions only. This file
 * turns that into a poll()able descriptor and a few plain calls; every
 * decision about frames and the cursor is made in Blood.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
#include <errno.h>
#include <linux/dma-buf.h>
#include <poll.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <time.h>

#include <pipewire/pipewire.h>
#include <spa/buffer/meta.h>
#include <spa/param/video/format-utils.h>

#define CURSOR_META_SIZE(w, h) \
    (sizeof(struct spa_meta_cursor) + sizeof(struct spa_meta_bitmap) + (w) * (h) * 4)

enum { EV_FRAME = 1, EV_CURSOR = 2, EV_SPRITE = 4, EV_ENDED = 8 };

/* A GPU buffer mapped for reading; hangs on pw_buffer.user_data. */
struct od_map {
    void *addr;
    size_t len;
    int fd;
};

/* Mirrors FrameInfo in capture.blood. */
struct od_frame {
    uint64_t data;       /* address of the first pixel */
    uint64_t pts_ns;     /* Mutter's timestamp, CLOCK_MONOTONIC; 0 = none */
    uint64_t arrived_ns; /* when this process got it, CLOCK_MONOTONIC */
    uint64_t ready_ns;   /* when the GPU was seen to be done with it */
    uint32_t stride, width, height;
    uint32_t format;     /* 1 BGRx, 2 BGRA, 3 RGBx, 4 RGBA */
    uint32_t gpu;        /* 1 = a dmabuf GNOME blitted into, 0 = shared memory it read back into */
    uint32_t pad;
};

/* Pictures the GPU is still drawing. With the finished one that makes four
 * of the six buffers, so GNOME always has one to draw into. */
#define DRAWING_MAX 3

struct od_drawing {
    struct pw_buffer *buf;
    struct od_frame frame;
};

/* Mirrors CursorInfo in capture.blood. */
struct od_cursor {
    uint32_t visible;
    int32_t x, y;
    uint32_t sprite_serial;
    uint32_t w, h;
    int32_t hot_x, hot_y;
    uint64_t at_ns; /* when GNOME put it there, however late it is read */
};

struct od_pw {
    struct pw_main_loop *loop;
    struct pw_context *context;
    struct pw_core *core;
    struct pw_stream *stream;
    struct spa_hook listener;
    struct spa_video_info_raw fmt;
    int have_fmt, streaming, ended, entered;
    uint32_t events;
    struct pw_buffer *held; /* the newest finished picture */
    struct od_frame frame;
    struct od_drawing drawing[DRAWING_MAX]; /* oldest first */
    int n_drawing;
    struct od_cursor cursor;
    uint8_t *sprite;
    size_t sprite_cap;
    uint64_t buffers, pictures, dropped, lost, last_seq;
    int gpu_buffers; /* the negotiated format carries a modifier */
    int map_failed;
    int used; /* `held` has been encoded at least once */
    char why[256];
};

static uint64_t now_ns(void)
{
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ull + (uint64_t)ts.tv_nsec;
}

static void end(struct od_pw *p, const char *why)
{
    if (!p->ended) {
        p->ended = 1;
        snprintf(p->why, sizeof p->why, "%s", why);
    }
    p->events |= EV_ENDED;
}

static void on_state(void *data, enum pw_stream_state old, enum pw_stream_state state, const char *error)
{
    struct od_pw *p = data;
    (void)old;
    if (state == PW_STREAM_STATE_STREAMING)
        p->streaming = 1;
    else if (state == PW_STREAM_STATE_ERROR)
        end(p, error ? error : "PipeWire stream error");
    else if (state == PW_STREAM_STATE_UNCONNECTED && p->streaming)
        end(p, "the virtual screen's PipeWire stream went away");
}

static uint32_t format_code(uint32_t f)
{
    switch (f) {
    case SPA_VIDEO_FORMAT_BGRx: return 1;
    case SPA_VIDEO_FORMAT_BGRA: return 2;
    case SPA_VIDEO_FORMAT_RGBx: return 3;
    case SPA_VIDEO_FORMAT_RGBA: return 4;
    default: return 0;
    }
}

static void on_param(void *data, uint32_t id, const struct spa_pod *param)
{
    struct od_pw *p = data;
    if (!param || id != SPA_PARAM_Format)
        return;
    if (spa_format_video_raw_parse(param, &p->fmt) < 0 || !format_code(p->fmt.format)) {
        end(p, "PipeWire chose a pixel format this program does not read");
        return;
    }
    p->have_fmt = 1;
    p->gpu_buffers = spa_pod_find_prop(param, NULL, SPA_FORMAT_VIDEO_modifier) != NULL;

    uint8_t mem[1024];
    struct spa_pod_builder b = SPA_POD_BUILDER_INIT(mem, sizeof mem);
    const struct spa_pod *params[3];
    params[0] = spa_pod_builder_add_object(&b, SPA_TYPE_OBJECT_ParamBuffers, SPA_PARAM_Buffers,
        SPA_PARAM_BUFFERS_buffers, SPA_POD_CHOICE_RANGE_Int(6, 3, 8),
        SPA_PARAM_BUFFERS_dataType, SPA_POD_CHOICE_FLAGS_Int(1 << (p->gpu_buffers ? SPA_DATA_DmaBuf : SPA_DATA_MemFd)));
    params[1] = spa_pod_builder_add_object(&b, SPA_TYPE_OBJECT_ParamMeta, SPA_PARAM_Meta,
        SPA_PARAM_META_type, SPA_POD_Id(SPA_META_Header),
        SPA_PARAM_META_size, SPA_POD_Int(sizeof(struct spa_meta_header)));
    params[2] = spa_pod_builder_add_object(&b, SPA_TYPE_OBJECT_ParamMeta, SPA_PARAM_Meta,
        SPA_PARAM_META_type, SPA_POD_Id(SPA_META_Cursor),
        SPA_PARAM_META_size, SPA_POD_CHOICE_RANGE_Int(CURSOR_META_SIZE(384, 384),
            CURSOR_META_SIZE(1, 1), CURSOR_META_SIZE(1024, 1024)));
    pw_stream_update_params(p->stream, params, 3);
}

/* PipeWire maps shared memory itself; GPU buffers are mapped here. They are
 * linear, so the CPU can read them like any picture. */
static void on_add_buffer(void *data, struct pw_buffer *b)
{
    struct od_pw *p = data;
    struct spa_data *d = b->buffer->n_datas ? &b->buffer->datas[0] : NULL;
    b->user_data = NULL;
    if (!d || d->type != SPA_DATA_DmaBuf)
        return;
    struct od_map *m = calloc(1, sizeof *m);
    if (!m)
        return;
    m->fd = (int)d->fd;
    m->len = (size_t)d->mapoffset + d->maxsize;
    m->addr = mmap(NULL, m->len, PROT_READ, MAP_SHARED, m->fd, 0);
    if (m->addr == MAP_FAILED) {
        p->map_failed = 1;
        snprintf(p->why, sizeof p->why, "the CPU cannot map GNOME's GPU buffers: %s", strerror(errno));
        p->ended = 1;
        p->events |= EV_ENDED;
        free(m);
        return;
    }
    b->user_data = m;
}

static void take_cursor(struct od_pw *p, struct spa_buffer *buf)
{
    struct spa_meta *meta = spa_buffer_find_meta(buf, SPA_META_Cursor);
    if (!meta || meta->size < sizeof(struct spa_meta_cursor))
        return;
    struct spa_meta_cursor *c = meta->data;
    uint32_t visible = spa_meta_cursor_is_valid(c) ? 1 : 0;
    if (visible != p->cursor.visible ||
        (visible && (c->position.x != p->cursor.x || c->position.y != p->cursor.y))) {
        struct spa_meta_header *hd = spa_buffer_find_meta_data(buf, SPA_META_Header, sizeof *hd);
        uint64_t now = now_ns(), pts = hd && hd->pts > 0 ? (uint64_t)hd->pts : 0;
        p->cursor.at_ns = pts && pts <= now && now - pts < 200000000ull ? pts : now;
        p->events |= EV_CURSOR;
    }
    p->cursor.visible = visible;
    if (!visible)
        return;
    p->cursor.x = c->position.x;
    p->cursor.y = c->position.y;
    if (!c->bitmap_offset || (uint64_t)c->bitmap_offset + sizeof(struct spa_meta_bitmap) > meta->size)
        return;

    struct spa_meta_bitmap *bm = SPA_PTROFF(c, c->bitmap_offset, struct spa_meta_bitmap);
    uint32_t w = bm->size.width, h = bm->size.height;
    uint64_t start = (uint64_t)c->bitmap_offset + bm->offset;
    if (w == 0 || h == 0) {
        p->cursor.w = p->cursor.h = 0;
    } else {
        if (w > 1024 || h > 1024 || bm->stride < (int32_t)(w * 4) ||
            start + (uint64_t)bm->stride * (h - 1) + w * 4 > meta->size)
            return;
        size_t need = (size_t)w * h * 4;
        if (need > p->sprite_cap) {
            uint8_t *bigger = realloc(p->sprite, need);
            if (!bigger)
                return;
            p->sprite = bigger;
            p->sprite_cap = need;
        }
        for (uint32_t y = 0; y < h; y++)
            memcpy(p->sprite + (size_t)y * w * 4, SPA_PTROFF(c, start + (uint64_t)y * bm->stride, uint8_t), w * 4);
        p->cursor.w = w;
        p->cursor.h = h;
    }
    p->cursor.hot_x = c->hotspot.x;
    p->cursor.hot_y = c->hotspot.y;
    p->cursor.sprite_serial++;
    p->events |= EV_SPRITE;
}

static void forget_drawing(struct od_pw *p, int i)
{
    p->n_drawing--;
    memmove(&p->drawing[i], &p->drawing[i + 1], (size_t)(p->n_drawing - i) * sizeof p->drawing[0]);
}

/* Readable once the GPU has finished drawing; -1 = nothing to wait for. */
static int fence_of(const struct od_drawing *d)
{
    const struct od_map *m = d->buf->user_data;
    return m ? m->fd : -1;
}

/* Moves finished pictures, oldest first, into `held`. */
static void collect(struct od_pw *p)
{
    while (p->n_drawing > 0) {
        struct pollfd f = { .fd = fence_of(&p->drawing[0]), .events = POLLIN };
        if (f.fd >= 0 && poll(&f, 1, 0) == 0)
            return;
        if (p->held) {
            if (!p->used)
                p->dropped++;
            pw_stream_queue_buffer(p->stream, p->held);
        }
        p->held = p->drawing[0].buf;
        p->frame = p->drawing[0].frame;
        p->frame.ready_ns = now_ns();
        p->used = 0;
        forget_drawing(p, 0);
        p->events |= EV_FRAME;
    }
}

static void on_process(void *data)
{
    struct od_pw *p = data;
    struct pw_buffer *b;
    while ((b = pw_stream_dequeue_buffer(p->stream))) {
        struct spa_buffer *buf = b->buffer;
        p->buffers++;
        take_cursor(p, buf); /* every buffer: a sprite may be in only one of them */
        struct spa_data *d = buf->n_datas ? &buf->datas[0] : NULL;
        struct od_map *map = b->user_data;
        uint8_t *pixels = d && d->data ? d->data : map ? (uint8_t *)map->addr + d->mapoffset : NULL;
        struct spa_meta_header *hd = spa_buffer_find_meta_data(buf, SPA_META_Header, sizeof *hd);
        if (hd && hd->seq) {
            if (p->last_seq && hd->seq > p->last_seq + 1)
                p->lost += hd->seq - p->last_seq - 1;
            p->last_seq = hd->seq;
        }
        int picture = d && pixels && d->chunk && d->chunk->size > 0 &&
                      !(d->chunk->flags & SPA_CHUNK_FLAG_CORRUPTED) && p->have_fmt;
        if (picture) {
            uint32_t w = p->fmt.size.width, h = p->fmt.size.height;
            uint32_t stride = d->chunk->stride > 0 ? (uint32_t)d->chunk->stride : w * 4;
            uint32_t off = d->chunk->offset;
            if ((uint64_t)off + (uint64_t)stride * h > d->maxsize || stride < w * 4) {
                picture = 0;
            } else {
                if (p->n_drawing == DRAWING_MAX) { /* the newest goes: the oldest is nearly done */
                    pw_stream_queue_buffer(p->stream, p->drawing[DRAWING_MAX - 1].buf);
                    forget_drawing(p, DRAWING_MAX - 1);
                    p->dropped++;
                }
                p->pictures++;
                p->drawing[p->n_drawing++] = (struct od_drawing){ b, {
                    .data = (uint64_t)(uintptr_t)pixels + off,
                    .pts_ns = hd && hd->pts > 0 ? (uint64_t)hd->pts : 0,
                    .arrived_ns = now_ns(),
                    .stride = stride, .width = w, .height = h,
                    .format = format_code(p->fmt.format),
                    .gpu = map ? 1 : 0,
                } };
            }
        }
        if (!picture)
            pw_stream_queue_buffer(p->stream, b);
    }
}

static void on_remove_buffer(void *data, struct pw_buffer *b)
{
    struct od_pw *p = data;
    if (p->held == b) {
        p->held = NULL;
        p->frame.data = 0;
        p->events &= ~EV_FRAME;
    }
    for (int i = 0; i < p->n_drawing; i++)
        if (p->drawing[i].buf == b)
            forget_drawing(p, i--);
    struct od_map *m = b->user_data;
    if (m) {
        munmap(m->addr, m->len);
        free(m);
        b->user_data = NULL;
    }
}

static const struct pw_stream_events events = {
    PW_VERSION_STREAM_EVENTS,
    .state_changed = on_state,
    .param_changed = on_param,
    .process = on_process,
    .add_buffer = on_add_buffer,
    .remove_buffer = on_remove_buffer,
};

void od_pw_close(uint64_t h)
{
    struct od_pw *p = (struct od_pw *)(uintptr_t)h;
    if (!p)
        return;
    if (p->stream)
        pw_stream_destroy(p->stream);
    if (p->core)
        pw_core_disconnect(p->core);
    if (p->context)
        pw_context_destroy(p->context);
    if (p->entered)
        pw_loop_leave(pw_main_loop_get_loop(p->loop));
    if (p->loop)
        pw_main_loop_destroy(p->loop);
    free(p->sprite);
    free(p);
}

/* One format we accept. With `gpu`, only buffers laid out row by row (LINEAR),
 * which the CPU can read; GNOME offers those next to its tiled ones. */
static const struct spa_pod *offer(struct spa_pod_builder *b, uint32_t w, uint32_t h, uint32_t hz, int gpu)
{
    struct spa_pod_frame f[2];
    spa_pod_builder_push_object(b, &f[0], SPA_TYPE_OBJECT_Format, SPA_PARAM_EnumFormat);
    spa_pod_builder_add(b,
        SPA_FORMAT_mediaType, SPA_POD_Id(SPA_MEDIA_TYPE_video),
        SPA_FORMAT_mediaSubtype, SPA_POD_Id(SPA_MEDIA_SUBTYPE_raw),
        SPA_FORMAT_VIDEO_format, SPA_POD_CHOICE_ENUM_Id(5, SPA_VIDEO_FORMAT_BGRx, SPA_VIDEO_FORMAT_BGRx,
            SPA_VIDEO_FORMAT_BGRA, SPA_VIDEO_FORMAT_RGBx, SPA_VIDEO_FORMAT_RGBA),
        0);
    if (gpu) {
        spa_pod_builder_prop(b, SPA_FORMAT_VIDEO_modifier, SPA_POD_PROP_FLAG_MANDATORY | SPA_POD_PROP_FLAG_DONT_FIXATE);
        spa_pod_builder_push_choice(b, &f[1], SPA_CHOICE_Enum, 0);
        spa_pod_builder_long(b, 0); /* DRM_FORMAT_MOD_LINEAR: the default, then the one choice */
        spa_pod_builder_long(b, 0);
        spa_pod_builder_pop(b, &f[1]);
    }
    spa_pod_builder_add(b,
        SPA_FORMAT_VIDEO_size, SPA_POD_Rectangle(&SPA_RECTANGLE(w, h)),
        SPA_FORMAT_VIDEO_framerate, SPA_POD_CHOICE_RANGE_Fraction(&SPA_FRACTION(0, 1), &SPA_FRACTION(0, 1), &SPA_FRACTION(hz, 1)),
        SPA_FORMAT_VIDEO_maxFramerate, SPA_POD_CHOICE_RANGE_Fraction(&SPA_FRACTION(hz, 1), &SPA_FRACTION(1, 1), &SPA_FRACTION(1000, 1)),
        0);
    return spa_pod_builder_pop(b, &f[0]);
}

/* 0 on failure, with errno set. */
uint64_t od_pw_open(uint32_t node, uint32_t w, uint32_t h, uint32_t hz, uint32_t gpu)
{
    pw_init(NULL, NULL);
    struct od_pw *p = calloc(1, sizeof *p);
    if (!p)
        return 0;
    p->loop = pw_main_loop_new(NULL);
    if (p->loop) {
        pw_loop_enter(pw_main_loop_get_loop(p->loop));
        p->entered = 1;
        p->context = pw_context_new(pw_main_loop_get_loop(p->loop), NULL, 0);
    }
    if (p->context)
        p->core = pw_context_connect(p->context, NULL, 0);
    if (p->core)
        p->stream = pw_stream_new(p->core, "blood-display",
            pw_properties_new(PW_KEY_MEDIA_TYPE, "Video", PW_KEY_MEDIA_CATEGORY, "Capture",
                              PW_KEY_MEDIA_ROLE, "Screen", NULL));
    if (!p->stream) {
        int e = errno;
        od_pw_close((uint64_t)(uintptr_t)p);
        errno = e;
        return 0;
    }
    pw_stream_add_listener(p->stream, &p->listener, &events, p);

    uint8_t mem[2048];
    struct spa_pod_builder b = SPA_POD_BUILDER_INIT(mem, sizeof mem);
    const struct spa_pod *params[2];
    uint32_t n = 0;
    if (gpu)
        params[n++] = offer(&b, w, h, hz, 1);
    params[n++] = offer(&b, w, h, hz, 0);
    if (pw_stream_connect(p->stream, PW_DIRECTION_INPUT, node,
                          PW_STREAM_FLAG_AUTOCONNECT | PW_STREAM_FLAG_MAP_BUFFERS, params, n) < 0) {
        int e = errno;
        od_pw_close((uint64_t)(uintptr_t)p);
        errno = e;
        return 0;
    }
    return (uint64_t)(uintptr_t)p;
}

int32_t od_pw_fd(uint64_t h)
{
    return pw_loop_get_fd(pw_main_loop_get_loop(((struct od_pw *)(uintptr_t)h)->loop));
}

/* Runs what is ready and returns the EV_* bits gathered since the last call. */
uint32_t od_pw_iterate(uint64_t h, int32_t timeout_ms)
{
    struct od_pw *p = (struct od_pw *)(uintptr_t)h;
    int r;
    do {
        r = pw_loop_iterate(pw_main_loop_get_loop(p->loop), timeout_ms);
        timeout_ms = 0;
    } while (r > 0);
    collect(p);
    uint32_t ev = p->events;
    p->events = 0;
    return ev;
}

/* Readable when the next picture is finished; -1 = none is being drawn. */
int32_t od_pw_fence(uint64_t h)
{
    struct od_pw *p = (struct od_pw *)(uintptr_t)h;
    return p->n_drawing > 0 ? fence_of(&p->drawing[0]) : -1;
}

/* The newest finished picture. It stays valid until the next od_pw_iterate. */
int32_t od_pw_frame(uint64_t h, struct od_frame *out)
{
    struct od_pw *p = (struct od_pw *)(uintptr_t)h;
    if (!p->held)
        return 0;
    *out = p->frame;
    return 1;
}

/* Brackets the CPU's reading of a GPU buffer, so it sees what the GPU wrote.
 * `start` waits for the GPU if it is still drawing. */
void od_pw_access(uint64_t h, int32_t start)
{
    struct od_pw *p = (struct od_pw *)(uintptr_t)h;
    struct od_map *m = p->held ? p->held->user_data : NULL;
    p->used = 1;
    if (!m)
        return;
    struct dma_buf_sync s = { .flags = DMA_BUF_SYNC_READ | (start ? DMA_BUF_SYNC_START : DMA_BUF_SYNC_END) };
    int r;
    do
        r = ioctl(m->fd, DMA_BUF_IOCTL_SYNC, &s);
    while (r < 0 && (errno == EINTR || errno == EAGAIN));
}

/* 1 when the stream ended only because GPU buffers do not work here. */
int32_t od_pw_map_failed(uint64_t h) { return ((struct od_pw *)(uintptr_t)h)->map_failed; }

void od_pw_cursor(uint64_t h, struct od_cursor *out)
{
    *out = ((struct od_pw *)(uintptr_t)h)->cursor;
}

/* Copies the sprite (RGBA, premultiplied, w*4 per row). */
int64_t od_pw_sprite(uint64_t h, uint8_t *out, size_t cap)
{
    struct od_pw *p = (struct od_pw *)(uintptr_t)h;
    size_t n = (size_t)p->cursor.w * p->cursor.h * 4;
    if (n > cap)
        return -1;
    if (n)
        memcpy(out, p->sprite, n);
    return (int64_t)n;
}

int64_t od_pw_why(uint64_t h, uint8_t *out, size_t cap)
{
    struct od_pw *p = (struct od_pw *)(uintptr_t)h;
    size_t n = strlen(p->why);
    if (n > cap)
        n = cap;
    memcpy(out, p->why, n);
    return (int64_t)n;
}

/* Buffers GNOME numbered that never arrived (always followed by a newer one,
 * or the gap would not show); finished or half-drawn pictures a newer one
 * replaced; pictures seen in all; buffers seen in all. */
uint64_t od_pw_lost(uint64_t h) { return ((struct od_pw *)(uintptr_t)h)->lost; }
uint64_t od_pw_dropped(uint64_t h) { return ((struct od_pw *)(uintptr_t)h)->dropped; }
uint64_t od_pw_buffers(uint64_t h) { return ((struct od_pw *)(uintptr_t)h)->buffers; }
uint64_t od_pw_pictures(uint64_t h) { return ((struct od_pw *)(uintptr_t)h)->pictures; }
