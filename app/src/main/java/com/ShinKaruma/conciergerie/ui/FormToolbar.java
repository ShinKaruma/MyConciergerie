package com.ShinKaruma.conciergerie.ui;

import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.Window;
import android.view.WindowManager;

import androidx.appcompat.app.AlertDialog;

import com.ShinKaruma.conciergerie.R;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** Places the form's primary action in the fixed dialog header, outside the scrolling content. */
public final class FormToolbar {
    private FormToolbar() {}

    public static MenuItem attach(MaterialAlertDialogBuilder builder, int title) {
        MaterialToolbar toolbar = (MaterialToolbar) LayoutInflater.from(builder.getContext())
                .inflate(R.layout.dialog_form_toolbar, null);
        toolbar.setTitle(title);
        toolbar.inflateMenu(R.menu.form_actions);
        builder.setCustomTitle(toolbar);
        return toolbar.getMenu().findItem(R.id.action_save_form);
    }

    public static AlertDialog create(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.create();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return dialog;
    }
}
