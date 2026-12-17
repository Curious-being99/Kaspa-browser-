#include <gtk/gtk.h>
#include <webkit2/webkit2.h>
#include "wallet_bridge.h"

static void activate(GtkApplication* app, gpointer user_data) {
    GtkWidget* window = gtk_application_window_new(app);
    gtk_window_set_title(GTK_WINDOW(window), "Kazium Browser (WebKitGTK)");
    gtk_window_set_default_size(GTK_WINDOW(window), 1200, 800);

    GtkWidget* web_view = webkit_web_view_new();
    webkit_web_view_load_uri(WEBKIT_WEB_VIEW(web_view), "https://kaspa.org");

    gtk_container_add(GTK_CONTAINER(window), web_view);
    gtk_widget_show_all(window);
}

int main(int argc, char** argv) {
    GtkApplication* app = gtk_application_new("org.kazium.webkit", G_APPLICATION_DEFAULT_FLAGS);
    g_signal_connect(app, "activate", G_CALLBACK(activate), NULL);
    int status = g_application_run(G_APPLICATION(app), argc, argv);
    g_object_unref(app);
    return status;
}
