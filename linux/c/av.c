/* FFmpeg side of blood-display: a thin C shim.
 *
 * Why C: AVCodecContext, AVFrame and AVPacket are plain structs whose field
 * offsets change between FFmpeg versions, so only code compiled against the
 * installed headers may touch them. Blood calls FFmpeg's functions itself;
 * these helpers read and write fields and nothing else.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
#include <stdint.h>
#include <string.h>

#include <libavcodec/avcodec.h>
#include <libavutil/opt.h>
#include <libswscale/swscale.h>

#define PTR(t, h) ((t *)(uintptr_t)(h))

static enum AVPixelFormat pix(uint32_t code)
{
    switch (code) { /* the codes of c/pw.c, then the encoder's own */
    case 1: return AV_PIX_FMT_BGR0;
    case 2: return AV_PIX_FMT_BGRA;
    case 3: return AV_PIX_FMT_RGB0;
    case 4: return AV_PIX_FMT_RGBA;
    case 10: return AV_PIX_FMT_NV12;
    default: return AV_PIX_FMT_YUV420P;
    }
}

/* BT.709 limited range, no B-frames, keyframes only on demand. */
void od_av_setup(uint64_t ctx, uint32_t w, uint32_t h, uint32_t format, uint32_t fps, int64_t bitrate, int32_t vbv_bits)
{
    AVCodecContext *c = PTR(AVCodecContext, ctx);
    c->width = (int)w;
    c->height = (int)h;
    c->pix_fmt = pix(format);
    c->time_base = (AVRational){1, 1000000};
    c->framerate = (AVRational){(int)fps, 1};
    c->max_b_frames = 0;
    c->gop_size = INT32_MAX;
    c->bit_rate = bitrate;
    c->rc_max_rate = bitrate;
    c->rc_buffer_size = vbv_bits;
    c->colorspace = AVCOL_SPC_BT709;
    c->color_primaries = AVCOL_PRI_BT709;
    c->color_trc = AVCOL_TRC_BT709;
    c->color_range = AVCOL_RANGE_MPEG;
}

/* A new ceiling for the running encoder. FFmpeg passes it on with the next
 * picture; NVENC makes that one a keyframe. */
void od_av_rate(uint64_t ctx, int64_t bitrate, int32_t vbv_bits)
{
    AVCodecContext *c = PTR(AVCodecContext, ctx);
    c->bit_rate = bitrate;
    c->rc_max_rate = bitrate;
    c->rc_buffer_size = vbv_bits;
}

uint64_t od_av_priv(uint64_t ctx) { return (uint64_t)(uintptr_t)PTR(AVCodecContext, ctx)->priv_data; }

/* Memory of its own for the encoder's input. */
int32_t od_av_frame_alloc(uint64_t frame, uint32_t w, uint32_t h, uint32_t format)
{
    AVFrame *f = PTR(AVFrame, frame);
    f->width = (int)w;
    f->height = (int)h;
    f->format = pix(format);
    f->colorspace = AVCOL_SPC_BT709;
    f->color_range = AVCOL_RANGE_MPEG;
    f->color_primaries = AVCOL_PRI_BT709;
    f->color_trc = AVCOL_TRC_BT709;
    return av_frame_get_buffer(f, 0);
}

static void borrowed(void *opaque, uint8_t *data) { (void)opaque; (void)data; }

/* Points a frame at pixels somebody else owns, for the length of one call. */
int32_t od_av_frame_wrap(uint64_t frame, uint64_t data, uint32_t stride, uint32_t w, uint32_t h, uint32_t format)
{
    AVFrame *f = PTR(AVFrame, frame);
    av_frame_unref(f);
    f->width = (int)w;
    f->height = (int)h;
    f->format = pix(format);
    f->colorspace = AVCOL_SPC_RGB;
    f->color_range = AVCOL_RANGE_JPEG;
    f->data[0] = PTR(uint8_t, data);
    f->linesize[0] = (int)stride;
    f->buf[0] = av_buffer_create(f->data[0], (size_t)stride * h, borrowed, NULL, AV_BUFFER_FLAG_READONLY);
    return f->buf[0] ? 0 : AVERROR(ENOMEM);
}

int32_t od_av_frame_writable(uint64_t frame) { return av_frame_make_writable(PTR(AVFrame, frame)); }

void od_av_frame_stamp(uint64_t frame, int64_t pts, int32_t key)
{
    AVFrame *f = PTR(AVFrame, frame);
    f->pts = pts;
    f->pict_type = key ? AV_PICTURE_TYPE_I : AV_PICTURE_TYPE_NONE;
}

int64_t od_av_packet_size(uint64_t pkt) { return PTR(AVPacket, pkt)->size; }
int32_t od_av_packet_key(uint64_t pkt) { return (PTR(AVPacket, pkt)->flags & AV_PKT_FLAG_KEY) != 0; }

int64_t od_av_packet_copy(uint64_t pkt, uint8_t *out, size_t cap)
{
    AVPacket *p = PTR(AVPacket, pkt);
    if (p->size < 0 || (size_t)p->size > cap)
        return -1;
    memcpy(out, p->data, (size_t)p->size);
    return p->size;
}

/* RGB to the encoder's 4:2:0, BT.709 limited range, on `threads` threads. */
void od_av_sws_setup(uint64_t sws, uint32_t w, uint32_t h, uint32_t from, uint32_t to, int32_t threads)
{
    void *s = PTR(void, sws);
    av_opt_set_int(s, "srcw", w, 0);
    av_opt_set_int(s, "srch", h, 0);
    av_opt_set_int(s, "src_format", pix(from), 0);
    av_opt_set_int(s, "dstw", w, 0);
    av_opt_set_int(s, "dsth", h, 0);
    av_opt_set_int(s, "dst_format", pix(to), 0);
    av_opt_set_int(s, "sws_flags", SWS_POINT, 0);
    av_opt_set_int(s, "threads", threads, 0);
}

/* After sws_init_context, which resets the colour matrix to BT.601. */
int32_t od_av_sws_bt709(uint64_t sws)
{
    const int *bt709 = sws_getCoefficients(SWS_CS_ITU709);
    return sws_setColorspaceDetails(PTR(struct SwsContext, sws), bt709, 1, bt709, 0, 0, 1 << 16, 1 << 16);
}

void od_av_close(uint64_t ctx, uint64_t pkt, uint64_t yuv, uint64_t rgb, uint64_t sws)
{
    AVCodecContext *c = PTR(AVCodecContext, ctx);
    AVPacket *p = PTR(AVPacket, pkt);
    AVFrame *y = PTR(AVFrame, yuv), *r = PTR(AVFrame, rgb);
    avcodec_free_context(&c);
    av_packet_free(&p);
    av_frame_free(&y);
    av_frame_free(&r);
    sws_freeContext(PTR(struct SwsContext, sws));
}

/* The self test's picture: gray with a gradient that moves. */
uint64_t od_av_test_picture(uint32_t w, uint32_t h)
{
    return (uint64_t)(uintptr_t)av_mallocz((size_t)w * h * 4);
}

void od_av_test_shift(uint64_t data, uint32_t w, uint32_t h, uint32_t by)
{
    uint32_t *px = PTR(uint32_t, data);
    if (!px)
        return;
    for (uint32_t y = 0; y < h; y++)
        for (uint32_t x = 0; x < w; x++)
            px[(size_t)y * w + x] = 0x010101u * (((x + by * 16) / 8 + y / 8) & 255);
}

void od_av_test_release(uint64_t data) { av_free(PTR(void, data)); }
