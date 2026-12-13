package dev.daymark.watch;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;

/** Draft lives only in the retained view model. A voice result is editable before sending. */
final class QuestionEditor {
    private final EditText input;
    private final TextView warning;
    private final WatchModel model;

    QuestionEditor(Context context, WatchViews ui, WatchModel model, Runnable back) {
        this.model = model;
        ui.title(R.string.your_question);
        input = new EditText(context);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        // Wrap on the round display but give the IME a single-question Send action.
        input.setSingleLine(false);
        input.setHorizontallyScrolling(false);
        input.setRawInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setHint(R.string.speak_prompt);
        input.setTextColor(WatchViews.LIGHT);
        input.setHintTextColor(WatchViews.MUTED);
        input.setTextSize(15);
        input.setGravity(Gravity.CENTER);
        input.setMinHeight(ui.dp(48));
        input.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
        input.setBackground(ui.shape(WatchViews.SURFACE, 19));
        input.setText(model.draft);
        input.setSelection(input.length());
        ui.add(input, 8);
        warning = ui.text("", 14, WatchViews.PEACH, 5);
        warning.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        message(model.inputMessage);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable text) {}

            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                model.draft = text.toString();
                message(ChatSession.trimInput(model.draft).length() > ChatSession.INPUT_LIMIT
                        ? R.string.shorten : 0);
            }
        });
        input.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEND || action == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN)) {
                send();
                return true;
            }
            return false;
        });
        ui.button(R.string.send, WatchViews.MINT, this::send);
        ui.link(R.string.back, back);
    }

    private void message(int res) {
        model.inputMessage = res;
        if (res != 0) {
            warning.setText(res);
        }
        warning.setVisibility(res == 0 ? View.GONE : View.VISIBLE);
    }

    private void send() {
        if (model.page != WatchModel.Page.WRITE) {
            return;
        }
        String text = ChatSession.trimInput(model.draft);
        if (text.isEmpty() || text.length() > ChatSession.INPUT_LIMIT) {
            message(text.isEmpty() ? R.string.no_text : R.string.shorten);
            return;
        }
        hide();
        model.submit(text);
    }

    void show() {
        input.requestFocus();
        input.post(() -> {
            if (input.isAttachedToWindow() && input.hasFocus()
                    && input.getWindowInsetsController() != null) {
                input.getWindowInsetsController().show(WindowInsets.Type.ime());
            }
        });
    }

    void hide() {
        input.getContext().getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(input.getWindowToken(), 0);
        input.clearFocus();
    }
}
