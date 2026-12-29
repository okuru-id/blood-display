/* Ctrl+C and `kill` as a question instead of an end, while the iPad may hold
 * fingers or keys down: those must be let go first. A second signal ends the
 * program at once.
 *
 * Why C: struct sigaction differs between systems and exists in headers only.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
#include <signal.h>
#include <stdint.h>

static volatile sig_atomic_t asked;

static void on_stop(int sig)
{
    (void)sig;
    asked = 1;
}

void od_stop_catch(int32_t on)
{
    static const int all[] = { SIGINT, SIGTERM, SIGHUP };
    struct sigaction a = { .sa_flags = SA_RESETHAND }; /* no SA_RESTART: poll() has to return */
    a.sa_handler = on ? on_stop : SIG_DFL;
    sigemptyset(&a.sa_mask);
    for (int i = 0; i < 3; i++)
        sigaction(all[i], &a, 0);
}

int32_t od_stop_asked(void) { return asked; }
