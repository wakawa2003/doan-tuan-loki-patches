/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.loki.extension;

import android.app.Activity;
import android.content.Context;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;

import java.lang.reflect.Field;

/**
 * Adds "View call recording" to the three-dot menu of a contact's call history. Truecaller builds that menu from a
 * renamed synthetic class, so this is reached from the patched listener rather than by a name of our own: the popup
 * wrapper and the listener are searched for the field that holds the Menu and the Context.
 */
public final class CallHistoryMenu {
    private static final String FLAG = "app.loki.menu.callrec";
    private static final String ITEM = "action_recording";

    private CallHistoryMenu() {
    }

    /** Called from the popup builder with the popup wrapper and its click listener. */
    public static void installFromPopup(Object popup, Object listener) {
        try {
            Menu menu = menu(popup);
            Context context = context(listener);
            if (menu == null || context == null) return;
            int id = context.getResources().getIdentifier(ITEM, "id", context.getPackageName());
            if (id == 0) return;
            MenuItem item = menu.findItem(id);
            if (item == null) return;
            if (!MenuInfo.on(context, FLAG)) {
                menu.removeItem(id);
                return;
            }
            item.setVisible(true);
            item.setTitle("View call recording");
            item.setOnMenuItemClickListener(clicked -> {
                CallRecorder.showRecordings(context, contactName(context));
                return true;
            });
        } catch (Throwable error) {
            LokiLog.note("call recording: could not add the history menu: " + error);
        }
    }

    private static Menu menu(Object popup) {
        if (popup == null) return null;
        for (Class<?> type = popup.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Menu.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    Object value = field.get(popup);
                    if (value instanceof Menu) return (Menu) value;
                } catch (Throwable ignored) {
                    // Another field then.
                }
            }
        }
        return null;
    }

    private static Context context(Object listener) {
        if (listener == null) return null;
        for (Class<?> type = listener.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!Context.class.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    Object value = field.get(listener);
                    if (value instanceof Context) return (Context) value;
                } catch (Throwable ignored) {
                    // Another field then.
                }
            }
        }
        return null;
    }

    /** The contact whose screen this is: the name Truecaller fills in the toolbar. */
    private static String contactName(Context context) {
        try {
            int id = context.getResources().getIdentifier("contact_name", "id", context.getPackageName());
            if (id != 0 && context instanceof Activity) {
                View view = ((Activity) context).findViewById(id);
                if (view instanceof TextView) {
                    CharSequence text = ((TextView) view).getText();
                    if (text != null && text.length() > 0) return text.toString();
                }
            }
        } catch (Throwable ignored) {
            // The full list is still useful.
        }
        return null;
    }
}
