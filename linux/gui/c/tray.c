/* The icon in the system tray: a StatusNotifierItem with a com.canonical.dbusmenu
 * menu, spoken over D-Bus. GTK 4 has no tray of its own. Ubuntu's GNOME shows these
 * through its AppIndicator extension; without a tray nothing here has any effect.
 * What the menu holds is decided in Blood; clicks go into the queue of gui.c.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
#include <gio/gio.h>
#include <stdlib.h>
#include <string.h>

#include "gui.h"

#define ITEM "org.kde.StatusNotifierItem"
#define MENU "com.canonical.dbusmenu"
#define WATCHER "org.kde.StatusNotifierWatcher"
#define ITEM_PATH "/StatusNotifierItem"
#define MENU_PATH "/StatusNotifierItem/Menu"

static const char xml[] =
    "<node><interface name='" ITEM "'>"
    "<property name='Category' type='s' access='read'/><property name='Id' type='s' access='read'/>"
    "<property name='Title' type='s' access='read'/><property name='Status' type='s' access='read'/>"
    "<property name='WindowId' type='i' access='read'/><property name='IconName' type='s' access='read'/>"
    "<property name='IconThemePath' type='s' access='read'/><property name='IconAccessibleDesc' type='s' access='read'/>"
    "<property name='ToolTip' type='(sa(iiay)ss)' access='read'/>"
    "<property name='ItemIsMenu' type='b' access='read'/><property name='Menu' type='o' access='read'/>"
    "<method name='Activate'><arg type='i' direction='in'/><arg type='i' direction='in'/></method>"
    "<method name='SecondaryActivate'><arg type='i' direction='in'/><arg type='i' direction='in'/></method>"
    "<method name='ContextMenu'><arg type='i' direction='in'/><arg type='i' direction='in'/></method>"
    "<method name='Scroll'><arg type='i' direction='in'/><arg type='s' direction='in'/></method>"
    "<signal name='NewTitle'/><signal name='NewIcon'/><signal name='NewToolTip'/>"
    "<signal name='NewStatus'><arg type='s'/></signal>"
    "</interface><interface name='" MENU "'>"
    "<property name='Version' type='u' access='read'/><property name='TextDirection' type='s' access='read'/>"
    "<property name='Status' type='s' access='read'/><property name='IconThemePath' type='as' access='read'/>"
    "<method name='GetLayout'><arg type='i' direction='in'/><arg type='i' direction='in'/><arg type='as' direction='in'/>"
    "<arg type='u' direction='out'/><arg type='(ia{sv}av)' direction='out'/></method>"
    "<method name='GetGroupProperties'><arg type='ai' direction='in'/><arg type='as' direction='in'/>"
    "<arg type='a(ia{sv})' direction='out'/></method>"
    "<method name='GetProperty'><arg type='i' direction='in'/><arg type='s' direction='in'/><arg type='v' direction='out'/></method>"
    "<method name='Event'><arg type='i' direction='in'/><arg type='s' direction='in'/><arg type='v' direction='in'/>"
    "<arg type='u' direction='in'/></method>"
    "<method name='EventGroup'><arg type='a(isvu)' direction='in'/><arg type='ai' direction='out'/></method>"
    "<method name='AboutToShow'><arg type='i' direction='in'/><arg type='b' direction='out'/></method>"
    "<method name='AboutToShowGroup'><arg type='ai' direction='in'/><arg type='ai' direction='out'/><arg type='ai' direction='out'/></method>"
    "<signal name='LayoutUpdated'><arg type='u'/><arg type='i'/></signal>"
    "<signal name='ItemsPropertiesUpdated'><arg type='a(ia{sv})'/><arg type='a(ias)'/></signal>"
    "</interface></node>";

/* One entry is a line "ID LABEL"; "0" is a separator, and a "-" before the ID greys it out. */
struct entry {
    uint32_t id;
    gboolean off;
    char *label;
};

static GDBusConnection *bus;
static GPtrArray *entries;
static char *lines, *icon, *title;
static uint32_t revision = 1;
static gboolean shown;

static void drop_entry(gpointer p)
{
    struct entry *e = p;
    g_free(e->label);
    g_free(e);
}

/* The place in the list, counted from 1, is the number the tray knows an entry by. */
static GVariant *entry_props(int32_t n)
{
    GVariantBuilder b;
    g_variant_builder_init(&b, G_VARIANT_TYPE("a{sv}"));
    if (n == 0) {
        g_variant_builder_add(&b, "{sv}", "children-display", g_variant_new_string("submenu"));
    } else if (n > 0 && (guint)n <= entries->len) {
        struct entry *e = g_ptr_array_index(entries, n - 1);
        if (e->id == 0) {
            g_variant_builder_add(&b, "{sv}", "type", g_variant_new_string("separator"));
        } else {
            g_variant_builder_add(&b, "{sv}", "label", g_variant_new_string(e->label));
            g_variant_builder_add(&b, "{sv}", "enabled", g_variant_new_boolean(!e->off));
        }
        g_variant_builder_add(&b, "{sv}", "visible", g_variant_new_boolean(TRUE));
    }
    return g_variant_builder_end(&b);
}

static GVariant *layout(int32_t n, int32_t depth)
{
    GVariantBuilder kids;
    g_variant_builder_init(&kids, G_VARIANT_TYPE("av"));
    if (n == 0 && depth != 0)
        for (guint i = 0; i < entries->len; i++)
            g_variant_builder_add(&kids, "v", layout((int32_t)i + 1, 0));
    return g_variant_new("(i@a{sv}av)", n, entry_props(n), &kids);
}

static void click(int32_t n, const char *what)
{
    if (strcmp(what, "clicked") || n < 1 || (guint)n > entries->len)
        return;
    struct entry *e = g_ptr_array_index(entries, n - 1);
    if (e->id && !e->off)
        od_gui_clicked(e->id);
}

static void on_call(GDBusConnection *c, const char *who, const char *path, const char *iface, const char *member,
                    GVariant *args, GDBusMethodInvocation *inv, gpointer data)
{
    (void)c; (void)who; (void)path; (void)data;
    GVariant *out = NULL;
    if (!strcmp(iface, ITEM)) {
        if (!strcmp(member, "Activate"))
            od_gui_show();
    } else if (!strcmp(member, "GetLayout")) {
        int32_t n, depth;
        g_variant_get(args, "(ii@as)", &n, &depth, NULL);
        if (n < 0 || (guint)n > entries->len) {
            g_dbus_method_invocation_return_dbus_error(inv, MENU ".Error", "no such entry");
            return;
        }
        out = g_variant_new("(u@(ia{sv}av))", revision, layout(n, depth));
    } else if (!strcmp(member, "GetGroupProperties")) {
        GVariantBuilder b;
        GVariantIter *ids;
        int32_t n;
        g_variant_builder_init(&b, G_VARIANT_TYPE("a(ia{sv})"));
        g_variant_get(args, "(ai@as)", &ids, NULL);
        if (g_variant_iter_n_children(ids) == 0)
            for (guint i = 0; i <= entries->len; i++)
                g_variant_builder_add(&b, "(i@a{sv})", (int32_t)i, entry_props((int32_t)i));
        while (g_variant_iter_next(ids, "i", &n))
            if (n >= 0 && (guint)n <= entries->len)
                g_variant_builder_add(&b, "(i@a{sv})", n, entry_props(n));
        g_variant_iter_free(ids);
        out = g_variant_new("(a(ia{sv}))", &b);
    } else if (!strcmp(member, "GetProperty")) {
        int32_t n;
        const char *name;
        g_variant_get(args, "(i&s)", &n, &name);
        GVariant *all = g_variant_ref_sink(entry_props(n)), *v = g_variant_lookup_value(all, name, NULL);
        g_variant_unref(all);
        if (!v) {
            g_dbus_method_invocation_return_dbus_error(inv, MENU ".Error", "no such property");
            return;
        }
        out = g_variant_new("(v)", v);
        g_variant_unref(v);
    } else if (!strcmp(member, "Event")) {
        int32_t n;
        const char *what;
        g_variant_get(args, "(i&s@vu)", &n, &what, NULL, NULL);
        click(n, what);
    } else if (!strcmp(member, "EventGroup")) {
        GVariantIter *it;
        int32_t n;
        const char *what;
        g_variant_get(args, "(a(isvu))", &it);
        while (g_variant_iter_next(it, "(i&s@vu)", &n, &what, NULL, NULL))
            click(n, what);
        g_variant_iter_free(it);
        out = g_variant_new("(ai)", NULL);
    } else if (!strcmp(member, "AboutToShow")) {
        out = g_variant_new("(b)", FALSE);
    } else if (!strcmp(member, "AboutToShowGroup")) {
        out = g_variant_new("(aiai)", NULL, NULL);
    }
    g_dbus_method_invocation_return_value(inv, out);
}

static GVariant *on_get(GDBusConnection *c, const char *who, const char *path, const char *iface, const char *name,
                        GError **err, gpointer data)
{
    (void)c; (void)who; (void)path; (void)err; (void)data;
    if (!strcmp(iface, MENU)) {
        if (!strcmp(name, "Version"))
            return g_variant_new_uint32(3);
        if (!strcmp(name, "TextDirection"))
            return g_variant_new_string("ltr");
        if (!strcmp(name, "Status"))
            return g_variant_new_string("normal");
        return g_variant_new_strv(NULL, 0);
    }
    if (!strcmp(name, "Category"))
        return g_variant_new_string("Hardware");
    if (!strcmp(name, "Id"))
        return g_variant_new_string("blood-display");
    if (!strcmp(name, "Status"))
        return g_variant_new_string("Active");
    if (!strcmp(name, "WindowId"))
        return g_variant_new_int32(0);
    if (!strcmp(name, "IconName"))
        return g_variant_new_string(icon);
    if (!strcmp(name, "IconThemePath"))
        return g_variant_new_string("");
    if (!strcmp(name, "ToolTip"))
        return g_variant_new("(sa(iiay)ss)", icon, NULL, "Blood Display", title);
    if (!strcmp(name, "ItemIsMenu"))
        return g_variant_new_boolean(FALSE);
    if (!strcmp(name, "Menu"))
        return g_variant_new_object_path(MENU_PATH);
    return g_variant_new_string(title); /* Title, IconAccessibleDesc */
}

static void on_registered(GObject *src, GAsyncResult *res, gpointer data)
{
    (void)data;
    GVariant *v = g_dbus_connection_call_finish(G_DBUS_CONNECTION(src), res, NULL);
    shown = v != NULL;
    if (v)
        g_variant_unref(v);
}

static void on_watcher(GDBusConnection *c, const char *name, const char *owner, gpointer data)
{
    (void)name; (void)data;
    g_dbus_connection_call(c, owner, "/StatusNotifierWatcher", WATCHER, "RegisterStatusNotifierItem",
                           g_variant_new("(s)", ITEM_PATH), NULL, G_DBUS_CALL_FLAGS_NONE, -1, NULL, on_registered, NULL);
}

static void on_watcher_gone(GDBusConnection *c, const char *name, gpointer data)
{
    (void)c; (void)name; (void)data;
    shown = FALSE;
}

static void tell(const char *path, const char *iface, const char *signal, GVariant *args)
{
    g_dbus_connection_emit_signal(bus, NULL, path, iface, signal, args, NULL);
}

/* What the tray shows: an icon name, what the icon stands for, and the menu, one entry
 * a line. The first call puts the icon up as soon as there is a tray. */
void od_gui_tray(const char *icon_name, const char *text, const char *menu)
{
    static const GDBusInterfaceVTable table = { on_call, on_get, NULL, { 0 } };
    gboolean first = !lines, new_icon = g_strcmp0(icon, icon_name), new_title = g_strcmp0(title, text);
    if (first)
        bus = g_application_get_dbus_connection(G_APPLICATION(g_application_get_default()));
    if (!bus)
        return;
    if (new_icon) {
        g_free(icon);
        icon = g_strdup(icon_name);
    }
    if (new_title) {
        g_free(title);
        title = g_strdup(text);
    }
    if (g_strcmp0(lines, menu)) {
        g_free(lines);
        lines = g_strdup(menu);
        if (entries)
            g_ptr_array_unref(entries);
        entries = g_ptr_array_new_with_free_func(drop_entry);
        char **v = g_strsplit(menu, "\n", -1);
        for (char **l = v; *l; l++) {
            struct entry *e = g_new0(struct entry, 1);
            char *rest;
            e->off = **l == '-';
            e->id = (uint32_t)strtoul(*l + e->off, &rest, 10);
            /* An underscore marks the next letter as a shortcut, two are one. */
            char **parts = g_strsplit(*rest == ' ' ? rest + 1 : rest, "_", -1);
            e->label = g_strjoinv("__", parts);
            g_strfreev(parts);
            g_ptr_array_add(entries, e);
        }
        g_strfreev(v);
        revision++;
        if (!first)
            tell(MENU_PATH, MENU, "LayoutUpdated", g_variant_new("(ui)", revision, 0));
    }
    if (!first) {
        if (new_icon)
            tell(ITEM_PATH, ITEM, "NewIcon", NULL);
        if (new_title)
            tell(ITEM_PATH, ITEM, "NewTitle", NULL);
        return;
    }
    GDBusNodeInfo *info = g_dbus_node_info_new_for_xml(xml, NULL);
    g_dbus_connection_register_object(bus, ITEM_PATH, info->interfaces[0], &table, NULL, NULL, NULL);
    g_dbus_connection_register_object(bus, MENU_PATH, info->interfaces[1], &table, NULL, NULL, NULL);
    g_dbus_node_info_unref(info);
    g_bus_watch_name_on_connection(bus, WATCHER, G_BUS_NAME_WATCHER_FLAGS_NONE, on_watcher, on_watcher_gone, NULL, NULL);
}

/* Whether a tray has taken the icon. */
int32_t od_gui_in_tray(void) { return shown; }
