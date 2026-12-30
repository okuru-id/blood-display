/* GTK side of the blood-display window: a thin C shim.
 *
 * Why C: GTK reports everything through callbacks, and Blood calls exported
 * functions only. This file turns signals and the lines of child programs into
 * a queue of events; what the window holds and does is decided in Blood.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
#include <adwaita.h>
#include <signal.h>
#include <string.h>

#include "gui.h"

enum { EV_SIGNAL = 1, EV_LINE = 2, EV_EXIT = 3, EV_CLOSE = 4, EV_SHOW = 5 };

/* Mirrors Event in main.blood. */
struct od_event {
    uint32_t kind, id;
};

struct item {
    struct od_event ev;
    char *text;
};

struct child {
    uint32_t id;
    GSubprocess *proc;
    GDataInputStream *out;
    GOutputStream *in; /* ends with this program, which tells the child */
};

static GQueue events = G_QUEUE_INIT;
static GApplication *app;

static void push(uint32_t kind, uint32_t id, char *text)
{
    struct item *it = g_new0(struct item, 1);
    it->ev = (struct od_event){ kind, id };
    it->text = text;
    g_queue_push_tail(&events, it);
}

static void on_signal(gpointer id) { push(EV_SIGNAL, GPOINTER_TO_UINT(id), NULL); }
static void on_activate(void) { push(EV_SHOW, 0, NULL); }
void od_gui_clicked(uint32_t id) { push(EV_SIGNAL, id, NULL); }
void od_gui_show(void) { push(EV_SHOW, 0, NULL); }

static gboolean on_close(void)
{
    push(EV_CLOSE, 0, NULL);
    return TRUE; /* Blood decides whether the window goes */
}

static void on_action(GSimpleAction *a, GVariant *v, gpointer id)
{
    (void)a; (void)v;
    on_signal(id);
}

/* 1 = this is the running program, 0 = another one is and was asked to show
 * its window, -1 = no display. */
int32_t od_gui_start(const char *app_id)
{
    if (!gtk_init_check())
        return -1;
    adw_init();
    app = G_APPLICATION(adw_application_new(app_id, G_APPLICATION_DEFAULT_FLAGS));
    if (!g_application_register(app, NULL, NULL))
        return -1;
    g_signal_connect_swapped(app, "activate", G_CALLBACK(on_activate), NULL);
    g_application_activate(app);
    if (!g_application_get_is_remote(app))
        return 1;
    g_dbus_connection_flush_sync(g_application_get_dbus_connection(app), NULL, NULL);
    return 0;
}

uint64_t od_gui_app(void) { return (uint64_t)(uintptr_t)app; }

/* `id` is reported each time `signal` fires on the object. */
void od_gui_on(uint64_t object, const char *signal, uint32_t id)
{
    g_signal_connect_swapped((gpointer)(uintptr_t)object, signal, G_CALLBACK(on_signal), GUINT_TO_POINTER(id));
}

/* The same for a notification's button, as application action `name`. */
void od_gui_action(const char *name, uint32_t id)
{
    GSimpleAction *a = g_simple_action_new(name, NULL);
    g_signal_connect(a, "activate", G_CALLBACK(on_action), GUINT_TO_POINTER(id));
    g_action_map_add_action(G_ACTION_MAP(app), G_ACTION(a));
}

void od_gui_on_close(uint64_t window)
{
    g_signal_connect_swapped((gpointer)(uintptr_t)window, "close-request", G_CALLBACK(on_close), NULL);
}

void od_gui_css(const char *css)
{
    GtkCssProvider *p = gtk_css_provider_new();
    gtk_css_provider_load_from_string(p, css);
    gtk_style_context_add_provider_for_display(gdk_display_get_default(), GTK_STYLE_PROVIDER(p),
                                               GTK_STYLE_PROVIDER_PRIORITY_APPLICATION);
}

/* A list of texts for a combo row; `texts` separates them with newlines. */
uint64_t od_gui_texts(const char *texts)
{
    char **v = g_strsplit(texts, "\n", -1);
    GtkStringList *l = gtk_string_list_new((const char *const *)v);
    g_strfreev(v);
    return (uint64_t)(uintptr_t)l;
}

static void read_next(struct child *c);

static void on_line(GObject *src, GAsyncResult *res, gpointer data)
{
    struct child *c = data;
    char *line = g_data_input_stream_read_line_finish(G_DATA_INPUT_STREAM(src), res, NULL, NULL);
    if (line) {
        push(EV_LINE, c->id, line);
        read_next(c);
        return;
    }
    push(EV_EXIT, c->id, NULL);
    g_object_unref(c->proc);
    g_object_unref(c->out);
    c->proc = NULL;
    c->out = NULL;
}

static void read_next(struct child *c)
{
    g_data_input_stream_read_line_async(c->out, G_PRIORITY_DEFAULT, NULL, on_line, c);
}

/* Starts a program whose words are separated by newlines. Its standard output
 * comes back as EV_LINE and its end as EV_EXIT, both with `id`. 0 = failed. */
uint64_t od_gui_spawn(uint32_t id, const char *words)
{
    char **argv = g_strsplit(words, "\n", -1);
    GSubprocess *p = g_subprocess_newv((const char *const *)argv, G_SUBPROCESS_FLAGS_STDOUT_PIPE | G_SUBPROCESS_FLAGS_STDIN_PIPE, NULL);
    g_strfreev(argv);
    if (!p)
        return 0;
    struct child *c = g_new0(struct child, 1); /* kept: a late stop may still name it */
    c->id = id;
    c->proc = p;
    c->in = g_subprocess_get_stdin_pipe(p);
    c->out = g_data_input_stream_new(g_subprocess_get_stdout_pipe(p));
    read_next(c);
    return (uint64_t)(uintptr_t)c;
}

void od_gui_stop(uint64_t child)
{
    struct child *c = (struct child *)(uintptr_t)child;
    if (c && c->proc)
        g_subprocess_send_signal(c->proc, SIGTERM);
}

/* Writes a line to a child's standard input. */
void od_gui_answer(uint64_t child, const char *line)
{
    struct child *c = (struct child *)(uintptr_t)child;
    if (c && c->proc)
        g_output_stream_write_all(c->in, line, strlen(line), NULL, NULL, NULL);
}

/* A choice between two pages, side by side. */
uint64_t od_gui_pages(const char *first, const char *second)
{
    AdwToggleGroup *g = ADW_TOGGLE_GROUP(adw_toggle_group_new());
    const char *names[] = { first, second };
    for (int i = 0; i < 2; i++) {
        AdwToggle *t = adw_toggle_new();
        adw_toggle_set_label(t, names[i]);
        adw_toggle_group_add(g, t);
    }
    adw_toggle_group_set_homogeneous(g, TRUE);
    gtk_widget_add_css_class(GTK_WIDGET(g), "round");
    return (uint64_t)(uintptr_t)g;
}

/* A slider that stands on one of `count` places, with a mark at each. */
uint64_t od_gui_slider(uint32_t count, uint32_t at, const char *name)
{
    GtkWidget *s = gtk_scale_new_with_range(GTK_ORIENTATION_HORIZONTAL, 0, count - 1, 1);
    for (uint32_t i = 0; i < count; i++)
        gtk_scale_add_mark(GTK_SCALE(s), i, GTK_POS_BOTTOM, NULL);
    gtk_range_set_round_digits(GTK_RANGE(s), 0);
    gtk_range_set_value(GTK_RANGE(s), at);
    gtk_accessible_update_property(GTK_ACCESSIBLE(s), GTK_ACCESSIBLE_PROPERTY_LABEL, name, -1);
    /* Scrolling the page with the pointer over it must not move it. */
    GListModel *all = gtk_widget_observe_controllers(s);
    for (guint i = 0; i < g_list_model_get_n_items(all); i++) {
        GtkEventController *c = g_list_model_get_item(all, i);
        if (GTK_IS_EVENT_CONTROLLER_SCROLL(c))
            gtk_event_controller_set_propagation_phase(c, GTK_PHASE_NONE);
        g_object_unref(c);
    }
    g_object_unref(all);
    return (uint64_t)(uintptr_t)s;
}

uint32_t od_gui_slider_at(uint64_t slider)
{
    return (uint32_t)(gtk_range_get_value(GTK_RANGE((gpointer)(uintptr_t)slider)) + 0.5);
}

/* A field for `digits` digits. */
uint64_t od_gui_code(int32_t digits, const char *name)
{
    GtkWidget *e = gtk_entry_new();
    gtk_entry_set_input_purpose(GTK_ENTRY(e), GTK_INPUT_PURPOSE_DIGITS);
    gtk_entry_set_max_length(GTK_ENTRY(e), digits + 1); /* a space in the middle is how the iPad shows it */
    gtk_editable_set_width_chars(GTK_EDITABLE(e), digits + 1);
    gtk_editable_set_max_width_chars(GTK_EDITABLE(e), digits + 1);
    gtk_editable_set_alignment(GTK_EDITABLE(e), 0.5);
    gtk_accessible_update_property(GTK_ACCESSIBLE(e), GTK_ACCESSIBLE_PROPERTY_LABEL, name, -1);
    return (uint64_t)(uintptr_t)e;
}

int64_t od_gui_typed(uint64_t field, uint8_t *text, size_t cap)
{
    const char *s = gtk_editable_get_text(GTK_EDITABLE((gpointer)(uintptr_t)field));
    size_t n = strlen(s);
    if (n > cap)
        n = cap;
    memcpy(text, s, n);
    return (int64_t)n;
}

/* Waits for the next event. Returns the length of its text, cut to `cap`. */
int64_t od_gui_next(struct od_event *out, uint8_t *text, size_t cap)
{
    while (g_queue_is_empty(&events))
        g_main_context_iteration(NULL, TRUE);
    struct item *it = g_queue_pop_head(&events);
    *out = it->ev;
    size_t n = it->text ? strlen(it->text) : 0;
    if (n > cap)
        n = cap;
    if (n)
        memcpy(text, it->text, n);
    g_free(it->text);
    g_free(it);
    return (int64_t)n;
}

/* Test only: draws the window into a PNG file. */
int32_t od_gui_picture(uint64_t window, const char *path)
{
    GtkWidget *w = GTK_WIDGET((gpointer)(uintptr_t)window);
    for (gint64 until = g_get_monotonic_time() + 700000; g_get_monotonic_time() < until;)
        if (!g_main_context_iteration(NULL, FALSE))
            g_usleep(2000);
    GdkPaintable *p = gtk_widget_paintable_new(w);
    int width = gdk_paintable_get_intrinsic_width(p), height = gdk_paintable_get_intrinsic_height(p);
    GtkSnapshot *s = gtk_snapshot_new();
    gdk_paintable_snapshot(p, GDK_SNAPSHOT(s), width, height);
    GskRenderNode *node = gtk_snapshot_free_to_node(s);
    if (!node)
        return 0;
    GdkTexture *t = gsk_renderer_render_texture(gtk_native_get_renderer(GTK_NATIVE(w)), node, NULL);
    int ok = gdk_texture_save_to_png(t, path);
    g_object_unref(t);
    gsk_render_node_unref(node);
    g_object_unref(p);
    return ok;
}
