package com.ShinKaruma.conciergerie.account;

import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Patterns;
import android.view.MenuItem;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.appcompat.app.AlertDialog;

import com.ShinKaruma.conciergerie.R;
import com.ShinKaruma.conciergerie.pojo.OwnerDraft;
import com.ShinKaruma.conciergerie.ui.FormToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.function.Consumer;

public final class OwnerForm {
    private OwnerForm() {}

    public static void show(Context context, OwnerDraft existing, Consumer<OwnerDraft> onSubmit) {
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * context.getResources().getDisplayMetrics().density);
        form.setPadding(padding, 0, padding, 0);
        int person = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS;
        EditText first = field(form, R.string.owner_first_name, person, 255);
        EditText last = field(form, R.string.owner_last_name, person, 255);
        EditText email = field(form, R.string.owner_email, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 180);
        EditText phone = field(form, R.string.owner_optional_phone, InputType.TYPE_CLASS_PHONE, 255);
        if (existing != null) {
            first.setText(existing.prenom());
            last.setText(existing.nom());
            email.setText(existing.email());
            phone.setText(existing.telephone());
        }
        ScrollView scroll = new ScrollView(context);
        scroll.addView(form);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
        MenuItem saveAction = FormToolbar.attach(builder,
                existing == null ? R.string.owner_add : R.string.sync_edit_proposal);
        AlertDialog dialog = FormToolbar.create(builder.setView(scroll)
                .setNegativeButton(android.R.string.cancel, null));
        saveAction.setOnMenuItemClickListener(item -> {
            OwnerDraft draft = new OwnerDraft(value(last), value(first), value(email), value(phone));
            if (draft.prenom().isEmpty()) {
                first.setError(context.getString(R.string.error_empty_fields));
                first.requestFocus();
            } else if (draft.nom().isEmpty()) {
                last.setError(context.getString(R.string.error_empty_fields));
                last.requestFocus();
            } else if (!Patterns.EMAIL_ADDRESS.matcher(draft.email()).matches()) {
                email.setError(context.getString(R.string.account_invalid_email));
                email.requestFocus();
            } else {
                saveAction.setEnabled(false);
                onSubmit.accept(draft);
                dialog.dismiss();
            }
            return true;
        });
        dialog.show();
    }

    private static EditText field(LinearLayout form, int hint, int inputType, int maxLength) {
        EditText input = new EditText(form.getContext());
        input.setHint(hint);
        input.setInputType(inputType);
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));
        return input;
    }

    private static String value(EditText input) {
        return input.getText().toString();
    }
}
