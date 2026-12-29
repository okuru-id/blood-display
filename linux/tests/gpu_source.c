/* A PipeWire video source that offers pictures the way Mutter 50 does with a
 * GPU: tiled, linear and implicit modifiers first, then shared memory. Its
 * "GPU buffers" are memfds, so the reader's negotiation and mapping can be
 * tested on a machine without a GPU. Then it reads its own stream through
 * c/pw.c and checks every picture.
 *
 * "slow" makes every picture finish 25 ms after it was announced, longer than
 * the time between two: none may be read early, and none may be starved.
 *
 * usage: gpu_source normal|no-linear|no-map|memory|slow
 * SPDX-License-Identifier: GPL-3.0-only
 */
#define _GNU_SOURCE
#include <assert.h>
#include <stdio.h>
#include <poll.h>
#include <sys/eventfd.h>
#include <sys/stat.h>

static int slow_poll(struct pollfd *f, nfds_t n, int ms);
#define poll slow_poll
#include "../c/pw.c"
#undef poll

#define W 640u
#define H 400u
#define INVALID 0x00ffffffffffffffull
#define TILED 0x0100000000000001ull

static const char *mode;
static struct pw_stream *src;
static struct spa_hook src_hook;
static uint32_t node = SPA_ID_INVALID, seq;
static int gpu_chosen, fixated;

static const struct spa_pod *src_format(struct spa_pod_builder *b, const uint64_t *mods, int n, int fixed)
{
    struct spa_pod_frame f[2];
    spa_pod_builder_push_object(b, &f[0], SPA_TYPE_OBJECT_Format, SPA_PARAM_EnumFormat);
    spa_pod_builder_add(b, SPA_FORMAT_mediaType, SPA_POD_Id(SPA_MEDIA_TYPE_video),
        SPA_FORMAT_mediaSubtype, SPA_POD_Id(SPA_MEDIA_SUBTYPE_raw),
        SPA_FORMAT_VIDEO_format, SPA_POD_Id(SPA_VIDEO_FORMAT_BGRx), 0);
    if (n && fixed) {
        spa_pod_builder_prop(b, SPA_FORMAT_VIDEO_modifier, SPA_POD_PROP_FLAG_MANDATORY);
        spa_pod_builder_long(b, (int64_t)mods[0]);
    } else if (n) {
        spa_pod_builder_prop(b, SPA_FORMAT_VIDEO_modifier, SPA_POD_PROP_FLAG_MANDATORY | SPA_POD_PROP_FLAG_DONT_FIXATE);
        spa_pod_builder_push_choice(b, &f[1], SPA_CHOICE_Enum, 0);
        spa_pod_builder_long(b, (int64_t)mods[0]);
        for (int i = 0; i < n; i++)
            spa_pod_builder_long(b, (int64_t)mods[i]);
        spa_pod_builder_pop(b, &f[1]);
    }
    struct spa_rectangle size = SPA_RECTANGLE(W, H);
    spa_pod_builder_add(b, SPA_FORMAT_VIDEO_framerate, SPA_POD_Fraction(&SPA_FRACTION(0, 1)),
        SPA_FORMAT_VIDEO_maxFramerate, SPA_POD_CHOICE_RANGE_Fraction(&SPA_FRACTION(75, 1), &SPA_FRACTION(1, 1), &SPA_FRACTION(75, 1)),
        SPA_FORMAT_VIDEO_size, SPA_POD_CHOICE_RANGE_Rectangle(&size, &size, &size), 0);
    return spa_pod_builder_pop(b, &f[0]);
}

/* When the pretended GPU is done with each buffer, by the buffer's inode. */
static struct { ino_t ino; uint64_t at; } done[64];

static uint64_t *done_at(int fd)
{
    struct stat st;
    if (fstat(fd, &st) != 0)
        return NULL;
    for (int i = 0; i < 64; i++)
        if (done[i].ino == st.st_ino || !done[i].ino) {
            done[i].ino = st.st_ino;
            return &done[i].at;
        }
    return NULL;
}

static int slow_poll(struct pollfd *f, nfds_t n, int ms)
{
    (void)ms;
    uint64_t *at = strcmp(mode, "slow") ? NULL : done_at(f->fd);
    return at && now_ns() < *at ? 0 : (int)n;
}

static int src_formats(struct spa_pod_builder *b, const struct spa_pod **out)
{
    static const uint64_t all[] = { TILED, 0, INVALID }, tiled[] = { TILED, INVALID };
    int n = 0;
    if (!strcmp(mode, "no-linear"))
        out[n++] = src_format(b, tiled, 2, 0);
    else if (strcmp(mode, "memory"))
        out[n++] = src_format(b, all, 3, 0);
    out[n++] = src_format(b, NULL, 0, 0);
    return n;
}

static void src_param(void *data, uint32_t id, const struct spa_pod *param)
{
    (void)data;
    if (!param || id != SPA_PARAM_Format)
        return;
    uint8_t mem[4096];
    struct spa_pod_builder b = SPA_POD_BUILDER_INIT(mem, sizeof mem);
    const struct spa_pod *params[4];
    const struct spa_pod_prop *mod = spa_pod_find_prop(param, NULL, SPA_FORMAT_VIDEO_modifier);
    if (mod && (mod->flags & SPA_POD_PROP_FLAG_DONT_FIXATE)) {
        uint64_t pick = *(uint64_t *)SPA_POD_CHOICE_VALUES(&mod->value);
        params[0] = src_format(&b, &pick, 1, 1);
        fixated = 1;
        pw_stream_update_params(src, params, 1 + (uint32_t)src_formats(&b, params + 1));
        return;
    }
    gpu_chosen = mod != NULL;
    params[0] = spa_pod_builder_add_object(&b, SPA_TYPE_OBJECT_ParamBuffers, SPA_PARAM_Buffers,
        SPA_PARAM_BUFFERS_buffers, SPA_POD_CHOICE_RANGE_Int(8, 2, 8), SPA_PARAM_BUFFERS_blocks, SPA_POD_Int(1),
        SPA_PARAM_BUFFERS_align, SPA_POD_Int(16),
        SPA_PARAM_BUFFERS_dataType, SPA_POD_CHOICE_FLAGS_Int(1 << (mod ? SPA_DATA_DmaBuf : SPA_DATA_MemFd)));
    params[1] = spa_pod_builder_add_object(&b, SPA_TYPE_OBJECT_ParamMeta, SPA_PARAM_Meta,
        SPA_PARAM_META_type, SPA_POD_Id(SPA_META_Cursor), SPA_PARAM_META_size, SPA_POD_Int(CURSOR_META_SIZE(384, 384)));
    params[2] = spa_pod_builder_add_object(&b, SPA_TYPE_OBJECT_ParamMeta, SPA_PARAM_Meta,
        SPA_PARAM_META_type, SPA_POD_Id(SPA_META_Header), SPA_PARAM_META_size, SPA_POD_Int(sizeof(struct spa_meta_header)));
    pw_stream_update_params(src, params, 3);
}

static void src_add(void *data, struct pw_buffer *b)
{
    (void)data;
    struct spa_data *d = &b->buffer->datas[0];
    int gpu = (d->type & (1u << SPA_DATA_DmaBuf)) != 0;
    d->type = gpu ? SPA_DATA_DmaBuf : SPA_DATA_MemFd;
    d->flags = gpu ? SPA_DATA_FLAG_READABLE : SPA_DATA_FLAG_READABLE | SPA_DATA_FLAG_MAPPABLE;
    d->mapoffset = 0;
    d->maxsize = W * 4 * H;
    int fd = memfd_create("gpu", MFD_CLOEXEC);
    assert(fd >= 0 && ftruncate(fd, d->maxsize) == 0);
    b->user_data = mmap(NULL, d->maxsize, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    d->fd = gpu && !strcmp(mode, "no-map") ? eventfd(0, EFD_CLOEXEC) : fd;
    d->data = gpu ? NULL : b->user_data;
    d->chunk->stride = W * 4;
}

static void src_state(void *data, enum pw_stream_state old, enum pw_stream_state s, const char *e)
{
    (void)data; (void)old;
    if (e)
        printf("source: %s\n", e);
    if (s == PW_STREAM_STATE_PAUSED && node == SPA_ID_INVALID)
        node = pw_stream_get_node_id(src);
}

static const struct pw_stream_events src_events = {
    PW_VERSION_STREAM_EVENTS, .state_changed = src_state, .param_changed = src_param, .add_buffer = src_add,
};

static void tick(void)
{
    if (pw_stream_get_state(src, NULL) != PW_STREAM_STATE_STREAMING)
        return;
    struct pw_buffer *b = pw_stream_dequeue_buffer(src);
    if (!b)
        return;
    struct spa_buffer *buf = b->buffer;
    struct spa_meta_header *h = spa_buffer_find_meta_data(buf, SPA_META_Header, sizeof *h);
    uint32_t *px = b->user_data;
    seq++;
    for (uint32_t i = 0; i < W * H; i++)
        px[i] = seq;
    buf->datas[0].chunk->size = buf->datas[0].maxsize;
    buf->datas[0].chunk->flags = 0;
    if (h) {
        h->seq = seq;
        h->pts = (int64_t)now_ns();
    }
    uint64_t *at = done_at((int)buf->datas[0].fd);
    if (at)
        *at = now_ns() + 25000000;
    pw_stream_queue_buffer(src, b);
}

int main(int argc, char **argv)
{
    assert(argc == 2);
    mode = argv[1];
    pw_init(NULL, NULL);
    struct pw_main_loop *ml = pw_main_loop_new(NULL);
    struct pw_loop *l = pw_main_loop_get_loop(ml);
    pw_loop_enter(l);
    struct pw_context *cx = pw_context_new(l, NULL, 0);
    struct pw_core *core = pw_context_connect(cx, NULL, 0);
    assert(core);
    src = pw_stream_new(core, "fake-mutter", pw_properties_new(PW_KEY_MEDIA_CLASS, "Video/Source", NULL));
    pw_stream_add_listener(src, &src_hook, &src_events, NULL);
    uint8_t mem[2048];
    struct spa_pod_builder b = SPA_POD_BUILDER_INIT(mem, sizeof mem);
    const struct spa_pod *params[3];
    int n = src_formats(&b, params);
    assert(pw_stream_connect(src, PW_DIRECTION_OUTPUT, SPA_ID_INVALID, PW_STREAM_FLAG_DRIVER | PW_STREAM_FLAG_ALLOC_BUFFERS, params, (uint32_t)n) == 0);
    for (int i = 0; i < 300 && node == SPA_ID_INVALID; i++)
        pw_loop_iterate(l, 10);
    assert(node != SPA_ID_INVALID);

    uint64_t h = od_pw_open(node, W, H, 75, 1);
    assert(h);
    uint32_t good = 0, bad = 0, gpu = 0, early = 0, last = 0;
    int ended = 0;
    for (int i = 0; i < 200 && !ended; i++) {
        pw_loop_iterate(l, 5);
        tick();
        uint32_t ev = od_pw_iterate(h, 5);
        ended = (ev & EV_ENDED) != 0;
        struct od_frame f;
        if ((ev & EV_FRAME) && od_pw_frame(h, &f)) {
            od_pw_access(h, 1);
            const uint32_t *px = (const uint32_t *)(uintptr_t)f.data;
            (px[0] != 0 && px[0] == px[W * H - 1] && f.width == W && f.stride == W * 4) ? good++ : bad++;
            od_pw_access(h, 0);
            gpu += f.gpu;
            early += !strcmp(mode, "slow") && f.ready_ns - f.arrived_ns < 20000000;
            bad += px[0] <= last;
            last = px[0];
        }
    }
    uint8_t why[256] = { 0 };
    od_pw_why(h, why, sizeof why - 1);
    printf("%s: fixated %d, gpu chosen %d, pictures good %u bad %u, from gpu %u, read early %u, replaced %lu, lost %lu, ended %d map_failed %d %s\n",
        mode, fixated, gpu_chosen, good, bad, gpu, early, (unsigned long)od_pw_dropped(h), (unsigned long)od_pw_lost(h), ended, od_pw_map_failed(h), why);
    od_pw_close(h);
    return 0;
}
