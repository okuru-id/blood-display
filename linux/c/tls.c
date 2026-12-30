/* Wi-Fi's encryption, all of it OpenSSL's: TLS 1.3 on a socket that never
 * blocks, this laptop's certificate, SHA-256, random bytes and the cipher for
 * cursor datagrams. Whom to trust is decided in secure.blood, by fingerprint.
 *
 * Why C: OpenSSL offers half of this as macros, and its objects have no
 * layout that Blood could use.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include <openssl/err.h>
#include <openssl/evp.h>
#include <openssl/pem.h>
#include <openssl/rand.h>
#include <openssl/ssl.h>
#include <openssl/x509.h>

/* Writes `data` to dir/name so that nobody else can read it at any moment,
 * and so that a crash leaves the old file or the new one. */
int32_t od_private_write(const char *dir, const char *name, const uint8_t *data, size_t len)
{
    char path[4096], tmp[4200];
    if (snprintf(path, sizeof path, "%s/%s", dir, name) >= (int)sizeof path)
        return 0;
    snprintf(tmp, sizeof tmp, "%s.%ld", path, (long)getpid());
    if (mkdir(dir, 0700) < 0 && errno != EEXIST)
        return 0;
    if (chmod(dir, 0700) < 0)
        return 0;
    unlink(tmp);
    int fd = open(tmp, O_WRONLY | O_CREAT | O_EXCL | O_NOFOLLOW | O_CLOEXEC, 0600);
    if (fd < 0)
        return 0;
    size_t at = 0;
    while (at < len) {
        ssize_t n = write(fd, data + at, len - at);
        if (n < 0 && errno == EINTR)
            continue;
        if (n <= 0)
            break;
        at += (size_t)n;
    }
    int ok = at == len && fsync(fd) == 0;
    if (close(fd) < 0 || !ok || rename(tmp, path) < 0) {
        unlink(tmp);
        return 0;
    }
    return 1;
}

/* A new P-256 key and a certificate signed with it, as dir/name. The other
 * side looks at the fingerprint only, so name and dates mean nothing. */
int32_t od_tls_make(const char *dir, const char *name)
{
    int32_t ok = 0;
    EVP_PKEY *key = EVP_EC_gen("P-256");
    X509 *x = X509_new();
    BIO *b = BIO_new(BIO_s_mem());
    uint8_t serial[16];
    if (!key || !x || !b || RAND_bytes(serial, sizeof serial) != 1)
        goto out;
    serial[0] = (serial[0] & 0x7f) | 0x40; /* positive, and always as long */
    BIGNUM *n = BN_bin2bn(serial, sizeof serial, NULL);
    X509_NAME *who = X509_get_subject_name(x);
    int made = n && BN_to_ASN1_INTEGER(n, X509_get_serialNumber(x)) && X509_set_version(x, X509_VERSION_3) &&
               X509_NAME_add_entry_by_txt(who, "CN", MBSTRING_ASC, (const uint8_t *)"Blood Display", -1, -1, 0) &&
               X509_set_issuer_name(x, who) && X509_gmtime_adj(X509_getm_notBefore(x), -86400) &&
               X509_gmtime_adj(X509_getm_notAfter(x), 9000L * 86400) && X509_set_pubkey(x, key) &&
               X509_sign(x, key, EVP_sha256()) && PEM_write_bio_PrivateKey(b, key, NULL, NULL, 0, NULL, NULL) &&
               PEM_write_bio_X509(b, x);
    BN_free(n);
    if (made) {
        char *text;
        long len = BIO_get_mem_data(b, &text);
        ok = od_private_write(dir, name, (const uint8_t *)text, (size_t)len);
        OPENSSL_cleanse(text, (size_t)len);
    }
out:
    BIO_free(b);
    X509_free(x);
    EVP_PKEY_free(key);
    ERR_clear_error();
    return ok;
}

/* Every certificate passes here: the caller compares the fingerprint before
 * it sends a byte. */
static int any(int ok, X509_STORE_CTX *c)
{
    (void)ok; (void)c;
    return 1;
}

static int32_t digest(X509 *x, uint8_t *out)
{
    unsigned n = 0;
    return x && X509_digest(x, EVP_sha256(), out, &n) == 1 && n == 32;
}

/* The client's end of TLS on `fd`, with the key and certificate in `file`.
 * 0 = that file cannot be used. */
uint64_t od_tls_new(int32_t fd, const char *file)
{
    signal(SIGPIPE, SIG_IGN); /* OpenSSL writes with write() */
    SSL *s = NULL;
    SSL_CTX *c = SSL_CTX_new(TLS_client_method());
    if (c && SSL_CTX_set_min_proto_version(c, TLS1_3_VERSION) && SSL_CTX_set_max_proto_version(c, TLS1_3_VERSION) &&
        SSL_CTX_set1_groups_list(c, "X25519:P-256") && SSL_CTX_use_certificate_file(c, file, SSL_FILETYPE_PEM) == 1 &&
        SSL_CTX_use_PrivateKey_file(c, file, SSL_FILETYPE_PEM) == 1 && SSL_CTX_check_private_key(c) == 1) {
        SSL_CTX_set_verify(c, SSL_VERIFY_PEER, any);
        SSL_CTX_set_options(c, SSL_OP_NO_TICKET);
        SSL_CTX_set_session_cache_mode(c, SSL_SESS_CACHE_OFF);
        SSL_CTX_set_mode(c, SSL_MODE_ENABLE_PARTIAL_WRITE | SSL_MODE_ACCEPT_MOVING_WRITE_BUFFER);
        s = SSL_new(c);
        if (s && !SSL_set_fd(s, fd)) {
            SSL_free(s);
            s = NULL;
        }
    }
    SSL_CTX_free(c);
    ERR_clear_error();
    return (uint64_t)(uintptr_t)s;
}

/* What a call came to: its own positive result, 0 = the other end is gone,
 * -1 = nothing can be done right now. */
static int64_t outcome(SSL *s, int r)
{
    if (r > 0)
        return r;
    int e = SSL_get_error(s, r);
    ERR_clear_error();
    return e == SSL_ERROR_WANT_READ || e == SSL_ERROR_WANT_WRITE ? -1 : 0;
}

/* One step of the handshake: 1 = done. */
int64_t od_tls_shake(uint64_t h)
{
    SSL *s = (SSL *)(uintptr_t)h;
    ERR_clear_error();
    return outcome(s, SSL_connect(s));
}

int64_t od_tls_read(uint64_t h, uint8_t *buf, size_t cap)
{
    SSL *s = (SSL *)(uintptr_t)h;
    ERR_clear_error();
    return outcome(s, SSL_read(s, buf, cap > 1 << 20 ? 1 << 20 : (int)cap));
}

int64_t od_tls_write(uint64_t h, const uint8_t *buf, size_t len)
{
    SSL *s = (SSL *)(uintptr_t)h;
    ERR_clear_error();
    return outcome(s, SSL_write(s, buf, len > 1 << 20 ? 1 << 20 : (int)len));
}

/* SHA-256 of the other end's certificate, and of our own. */
int32_t od_tls_print(uint64_t h, uint8_t *out, size_t cap)
{
    X509 *x = cap >= 32 ? SSL_get1_peer_certificate((SSL *)(uintptr_t)h) : NULL;
    int32_t ok = digest(x, out);
    X509_free(x);
    return ok;
}

int32_t od_tls_own_print(uint64_t h, uint8_t *out, size_t cap)
{
    return cap >= 32 && digest(SSL_get_certificate((SSL *)(uintptr_t)h), out);
}

void od_tls_free(uint64_t h)
{
    SSL *s = (SSL *)(uintptr_t)h;
    if (!s)
        return;
    if (SSL_is_init_finished(s))
        SSL_shutdown(s);
    SSL_free(s);
    ERR_clear_error();
}

int32_t od_sha256(const uint8_t *data, size_t len, uint8_t *out, size_t cap)
{
    return cap >= 32 && EVP_Digest(data, len, out, NULL, EVP_sha256(), NULL) == 1;
}

int32_t od_random(uint8_t *out, size_t len) { return RAND_bytes(out, (int)len) == 1; }

/* ChaCha20-Poly1305: `out` gets the sealed bytes and a tag of 16. Returns
 * their number, 0 = failed. */
int64_t od_seal(const uint8_t *key, size_t key_len, const uint8_t *nonce, size_t nonce_len,
                const uint8_t *in, size_t len, uint8_t *out, size_t cap)
{
    if (key_len != 32 || nonce_len != 12 || cap < len + 16 || len > 65536)
        return 0;
    EVP_CIPHER_CTX *c = EVP_CIPHER_CTX_new();
    int n = 0, end = 0;
    int ok = c && EVP_EncryptInit_ex2(c, EVP_chacha20_poly1305(), key, nonce, NULL) &&
             EVP_EncryptUpdate(c, out, &n, in, (int)len) && EVP_EncryptFinal_ex(c, out + n, &end) &&
             EVP_CIPHER_CTX_ctrl(c, EVP_CTRL_AEAD_GET_TAG, 16, out + n + end);
    EVP_CIPHER_CTX_free(c);
    ERR_clear_error();
    return ok ? n + end + 16 : 0;
}

/* AES-256-GCM with the same shape: sealed bytes, then a 16-byte tag. The Android app
 * seals cursor datagrams this way, because ChaCha20-Poly1305 is not reachable from
 * javax.crypto on every Android version; the outer form (number, nonce, sealed, tag)
 * is kept identical so one reader serves both. */
int64_t od_seal_aes(const uint8_t *key, size_t key_len, const uint8_t *nonce, size_t nonce_len,
                    const uint8_t *in, size_t len, uint8_t *out, size_t cap)
{
    if (key_len != 32 || nonce_len != 12 || cap < len + 16 || len > 65536)
        return 0;
    EVP_CIPHER_CTX *c = EVP_CIPHER_CTX_new();
    int n = 0, end = 0;
    int ok = c && EVP_EncryptInit_ex2(c, EVP_aes_256_gcm(), key, nonce, NULL) &&
             EVP_EncryptUpdate(c, out, &n, in, (int)len) && EVP_EncryptFinal_ex(c, out + n, &end) &&
             EVP_CIPHER_CTX_ctrl(c, EVP_CTRL_GCM_GET_TAG, 16, out + n + end);
    EVP_CIPHER_CTX_free(c);
    ERR_clear_error();
    return ok ? n + end + 16 : 0;
}
