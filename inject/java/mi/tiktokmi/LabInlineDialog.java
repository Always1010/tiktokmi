package mi.tiktokmi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Build;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;

/** Alert controls hosted in the playing window, including editors that need the keyboard. */
final class LabInlineDialog extends AlertDialog {
    private static final ArrayList<LabInlineDialog> opened = new ArrayList<>();
    private final Activity activity;
    private FrameLayout layer, card;
    private View content;
    private ListView choices;
    private WeakReference<View> previousFocus;
    private boolean showing, cancelable = true, outside = true;
    private OnShowListener showListener;
    private OnCancelListener cancelListener;
    private OnDismissListener dismissListener;
    private final ViewTreeObserver.OnGlobalLayoutListener geometry = this::layout;

    private LabInlineDialog(Activity activity, Context theme) { super(theme); this.activity = activity; }
    static boolean shown(Activity activity) {
        for (LabInlineDialog dialog : opened) if (dialog.activity == activity) return true;
        return false;
    }
    static boolean back(Activity activity) {
        for (int i = opened.size() - 1; i >= 0; i--) {
            LabInlineDialog dialog = opened.get(i);
            if (dialog.activity == activity) { if (dialog.cancelable) dialog.cancel(); return true; }
        }
        return false;
    }
    static void dismissAll(Activity activity) {
        for (LabInlineDialog dialog : new ArrayList<>(opened)) if (dialog.activity == activity) dialog.dismiss();
    }
    @Override public void show() {
        if (showing || activity.isFinishing() || activity.isDestroyed()) return;
        create();
        View decor = activity.getWindow().getDecorView();
        if (!(decor instanceof ViewGroup)) return;
        if (content == null) content = getWindow().findViewById(android.R.id.content);
        if (content == null) return;
        if (content.getParent() instanceof ViewGroup) ((ViewGroup) content.getParent()).removeView(content);
        previousFocus = new WeakReference<>(activity.getCurrentFocus());
        layer = new FrameLayout(activity); layer.setBackgroundColor(0x66000000); layer.setClickable(true);
        layer.setOnClickListener(v -> { if (cancelable && outside) cancel(); });
        card = new FrameLayout(activity); card.setBackground(LabUi.background(activity, LabUi.paper(activity), 16));
        if (Build.VERSION.SDK_INT >= 29) { layer.setForceDarkAllowed(false); card.setForceDarkAllowed(false); }
        card.setClipToOutline(true); card.setElevation(LabUi.dp(activity, 24)); card.setClickable(true);
        card.addView(content, new FrameLayout.LayoutParams(-1, -2));
        layer.addView(card, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.LEFT));
        showing = true; opened.add(this);
        ((ViewGroup) decor).addView(layer, new ViewGroup.LayoutParams(-1, -1));
        layer.getViewTreeObserver().addOnGlobalLayoutListener(geometry);
        layer.setFocusableInTouchMode(true); layer.requestFocus();
        onStart();
        for (int which : new int[]{BUTTON_POSITIVE, BUTTON_NEGATIVE, BUTTON_NEUTRAL}) {
            android.widget.Button button = getButton(which);
            if (button != null) button.setTextColor(LabUi.ink(activity));
        }
        if (showListener != null) showListener.onShow(this);
        layout(); layer.post(this::layout); LabPanels.changed(activity);
    }
    private void layout() {
        if (!showing || layer.getWidth() == 0) return;
        Rect bounds = new Rect(); int[] origin = new int[2];
        layer.getWindowVisibleDisplayFrame(bounds); layer.getLocationOnScreen(origin); bounds.offset(-origin[0], -origin[1]);
        bounds.intersect(0, 0, layer.getWidth(), layer.getHeight());
        if (bounds.width() <= 0 || bounds.height() <= 0) return;
        int gap = LabUi.dp(activity, 16), width = Math.max(1, Math.min(LabUi.dp(activity, 480), bounds.width() - gap * 2));
        int height = Math.max(1, bounds.height() - gap * 2);
        int requested = getWindow().getAttributes().height;
        if (requested > 0) height = Math.min(height, requested);
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, requested > 0 ? View.MeasureSpec.EXACTLY : View.MeasureSpec.AT_MOST));
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        int top = bounds.top + (bounds.height() - card.getMeasuredHeight()) / 2, left = bounds.left + (bounds.width() - width) / 2;
        if (params.width != width || params.height != card.getMeasuredHeight() || params.topMargin != top || params.leftMargin != left) {
            params.width = width; params.height = card.getMeasuredHeight(); params.topMargin = top; params.leftMargin = left; card.setLayoutParams(params);
        }
    }
    @Override public boolean isShowing() { return showing; }
    @Override public void hide() { dismiss(); }
    @Override public void dismiss() {
        if (!showing) return;
        showing = false; opened.remove(this);
        View focused = layer.findFocus();
        if (focused != null) {
            InputMethodManager input = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (input != null) input.hideSoftInputFromWindow(layer.getWindowToken(), 0);
        }
        if (layer.getViewTreeObserver().isAlive()) layer.getViewTreeObserver().removeOnGlobalLayoutListener(geometry);
        if (layer.getParent() instanceof ViewGroup) ((ViewGroup) layer.getParent()).removeView(layer);
        if (content.getParent() instanceof ViewGroup) ((ViewGroup) content.getParent()).removeView(content);
        View old = previousFocus == null ? null : previousFocus.get();
        if (old != null && old.isAttachedToWindow()) old.requestFocus();
        onStop(); LabPanels.changed(activity);
        if (dismissListener != null) dismissListener.onDismiss(this);
    }
    @Override public void cancel() {
        if (!showing) return;
        if (cancelListener != null) cancelListener.onCancel(this);
        dismiss();
    }
    @Override public void setCancelable(boolean value) { cancelable = value; }
    @Override public void setCanceledOnTouchOutside(boolean value) { outside = value; if (value) cancelable = true; }
    @Override public void setOnShowListener(OnShowListener listener) { showListener = listener; }
    @Override public void setOnCancelListener(OnCancelListener listener) { cancelListener = listener; }
    @Override public void setOnDismissListener(OnDismissListener listener) { dismissListener = listener; }
    @Override public ListView getListView() { return choices; }

    static class Builder extends AlertDialog.Builder {
        private final Activity activity;
        private CharSequence title, message, positive, negative, neutral;
        private OnClickListener positiveClick, negativeClick, neutralClick, choiceClick;
        private OnMultiChoiceClickListener multiClick;
        private OnCancelListener cancelListener;
        private OnDismissListener dismissListener;
        private View view;
        private CharSequence[] items;
        private boolean[] checks;
        private int selected = -1;
        private boolean single, multiple, cancelable = true;
        Builder(Activity activity) {
            super(new android.view.ContextThemeWrapper(activity, LabUi.night(activity) ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert));
            this.activity = activity;
        }
        @Override public Builder setTitle(CharSequence value) { title = value; return this; }
        @Override public Builder setMessage(CharSequence value) { message = value; return this; }
        @Override public Builder setView(View value) { view = value; return this; }
        @Override public Builder setPositiveButton(CharSequence value, OnClickListener action) { positive = value; positiveClick = action; return this; }
        @Override public Builder setNegativeButton(CharSequence value, OnClickListener action) { negative = value; negativeClick = action; return this; }
        @Override public Builder setNeutralButton(CharSequence value, OnClickListener action) { neutral = value; neutralClick = action; return this; }
        @Override public Builder setCancelable(boolean value) { cancelable = value; return this; }
        @Override public Builder setOnCancelListener(OnCancelListener value) { cancelListener = value; return this; }
        @Override public Builder setOnDismissListener(OnDismissListener value) { dismissListener = value; return this; }
        @Override public Builder setItems(CharSequence[] values, OnClickListener action) { items = values; choiceClick = action; return this; }
        @Override public Builder setSingleChoiceItems(CharSequence[] values, int checked, OnClickListener action) { items = values; selected = checked; choiceClick = action; single = true; return this; }
        @Override public Builder setMultiChoiceItems(CharSequence[] values, boolean[] checked, OnMultiChoiceClickListener action) { items = values; checks = checked; multiClick = action; multiple = true; return this; }
        @Override public AlertDialog create() {
            LabInlineDialog dialog = new LabInlineDialog(activity, getContext());
            dialog.setTitle(title); dialog.setMessage(message); dialog.setCancelable(cancelable);
            dialog.setOnCancelListener(cancelListener); dialog.setOnDismissListener(dismissListener);
            if (positive != null) dialog.setButton(BUTTON_POSITIVE, positive, positiveClick);
            if (negative != null) dialog.setButton(BUTTON_NEGATIVE, negative, negativeClick);
            if (neutral != null) dialog.setButton(BUTTON_NEUTRAL, neutral, neutralClick);
            if (items == null) { if (view != null) dialog.setView(view); }
            else {
                LinearLayout contents = LabUi.column(getContext());
                ListView list = new ListView(getContext()); dialog.choices = list;
                int resource = multiple ? android.R.layout.simple_list_item_multiple_choice : single ? android.R.layout.simple_list_item_single_choice : android.R.layout.simple_list_item_1;
                list.setAdapter(new ArrayAdapter<CharSequence>(getContext(), resource, items));
                list.setChoiceMode(multiple ? ListView.CHOICE_MODE_MULTIPLE : single ? ListView.CHOICE_MODE_SINGLE : ListView.CHOICE_MODE_NONE);
                for (int i = 0; i < items.length; i++) list.setItemChecked(i, multiple ? checks != null && i < checks.length && checks[i] : i == selected);
                list.setOnItemClickListener((parent, row, index, id) -> {
                    if (multiple) {
                        boolean checked = list.isItemChecked(index);
                        if (checks != null && index < checks.length) checks[index] = checked;
                        if (multiClick != null) multiClick.onClick(dialog, index, checked);
                    } else {
                        if (choiceClick != null) choiceClick.onClick(dialog, index);
                        if (!single) dialog.dismiss();
                    }
                });
                contents.addView(list, new LinearLayout.LayoutParams(-1, Math.min(LabUi.dp(activity, 320), items.length * LabUi.dp(activity, 56))));
                if (view != null) contents.addView(view);
                dialog.setView(contents);
            }
            return dialog;
        }
        @Override public AlertDialog show() { AlertDialog dialog = create(); dialog.show(); return dialog; }
    }
}
