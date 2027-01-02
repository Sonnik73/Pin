package com.sonnik.pinprobe;

import android.app.Instrumentation;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

/** Внешняя проба на эмуляторе. У APK Pin нет ни тестовых команд, ни зависимости от пробы. */
public final class SearchProbe extends Instrumentation {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, String text) {
        if (node == null) return null;
        if (text == null ? node.isEditable() : text.contentEquals(String.valueOf(node.getText()))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = find(node.getChild(i), text);
            if (found != null) return found;
        }
        return null;
    }

    private AccessibilityNodeInfo waitFor(String text) {
        long end = SystemClock.uptimeMillis() + 4000;
        do {
            AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
            if (root != null && "com.sonnik.pin".contentEquals(String.valueOf(root.getPackageName()))) {
                AccessibilityNodeInfo match = find(root, text);
                if (match != null) return match;
            }
            SystemClock.sleep(10);
        } while (SystemClock.uptimeMillis() < end);
        throw new IllegalStateException("Нет элемента " + text);
    }

    private long change(String query, String expected) {
        AccessibilityNodeInfo field = waitFor(null);
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query);
        long start = SystemClock.elapsedRealtimeNanos();
        if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            throw new IllegalStateException("Ввод отклонён");
        }
        if (expected != null) waitFor(expected);
        return (SystemClock.elapsedRealtimeNanos() - start) / 1000000;
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            // До первого измерения проверяем оба перехода. После каждой попытки возвращается одна задача.
            change("Buy milk", "Found: 1");
            StringBuilder rows = new StringBuilder();
            for (int i = -1; i < 5; i++) {
                long miss = change("zzzzzzzz", "Found: 0");
                long hit = change("Buy milk", "Found: 1");
                if (i >= 0) rows.append(miss).append(',').append(hit).append(' ');
            }
            change("", null);
            result.putString("search_ms", rows.toString());
        } catch (RuntimeException error) {
            result.putString("probe_error", error.toString());
        }
        finish(0, result);
    }
}
