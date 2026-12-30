package com.ShinKaruma.conciergerie.ui;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.ShinKaruma.conciergerie.R;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class FormToolbarTest {
    @Test
    public void apartmentToolbarStaysVisibleWhenFormScrollsInShortWindow() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = themedContext();
            LinearLayout root = (LinearLayout) LayoutInflater.from(context)
                    .inflate(R.layout.activity_add_appartment, null);
            MaterialToolbar toolbar = root.findViewById(R.id.toolbar);
            ScrollView form = (ScrollView) root.getChildAt(1);
            toolbar.inflateMenu(R.menu.form_actions);

            int width = dp(context, 320), height = dp(context, 240);
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, height);

            assertSame(root, toolbar.getParent());
            assertSame(root, form.getParent());
            assertTrue(toolbar.getHeight() > 0);
            assertEquals(0, toolbar.getTop());
            assertEquals(toolbar.getBottom(), form.getTop());
            assertTrue(form.canScrollVertically(1));

            form.scrollTo(0, dp(context, 200));
            assertTrue(form.getScrollY() > 0);
            assertEquals(0, toolbar.getTop());
            MenuItem save = toolbar.getMenu().findItem(R.id.action_save_form);
            assertNotNull(save);
            assertTrue(save.isVisible());
        });
    }

    @Test
    public void dialogHeaderExposesAccessibleSaveActionAndSupportsDisablingIt() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = themedContext();
            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
            MenuItem save = FormToolbar.attach(builder, R.string.add_location_title);
            assertEquals(R.id.action_save_form, save.getItemId());
            assertEquals(context.getString(R.string.detail_save), save.getTitle().toString());
            assertNotNull(save.getIcon());
            assertTrue(save.isVisible());
            save.setEnabled(false);
            assertFalse(save.isEnabled());
            save.setEnabled(true);
            assertTrue(save.isEnabled());
        });
    }

    @Test
    public void serviceToolbarHasThreeActionsAndNoSeparateFooter() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout root = (LinearLayout) LayoutInflater.from(themedContext())
                    .inflate(R.layout.fragment_service_editor, null);
            MaterialToolbar toolbar = root.findViewById(R.id.serviceEditorToolbar);
            toolbar.inflateMenu(R.menu.service_editor_actions);
            assertEquals(2, root.getChildCount());
            assertTrue(root.getChildAt(1) instanceof ScrollView);
            assertNotNull(toolbar.getMenu().findItem(R.id.catalogServiceSave));
            assertNotNull(toolbar.getMenu().findItem(R.id.action_edit_detail));
            assertNotNull(toolbar.getMenu().findItem(R.id.action_delete_detail));
        });
    }

    private static Context themedContext() {
        return new ContextThemeWrapper(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                R.style.Theme_MyConciergerie);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
