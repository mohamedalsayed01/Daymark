package dev.daymark.watch;

import static dev.daymark.watch.WatchModel.Page;
import static dev.daymark.watch.WatchViews.LIGHT;
import static dev.daymark.watch.WatchViews.MINT;
import static dev.daymark.watch.WatchViews.MUTED;
import static dev.daymark.watch.WatchViews.PEACH;
import static dev.daymark.watch.WatchViews.SURFACE;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.speech.RecognizerIntent;
import android.text.TextUtils;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.lifecycle.ViewModelProvider;
import java.util.List;

public final class MainActivity extends ComponentActivity {
    private final ActivityResultLauncher<Intent> dictation = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), this::voiceResult);
    private WatchModel model;
    private WatchViews ui;
    private SpeechOutput speech;
    private Button readButton;
    private QuestionEditor editor;
    private TextView status;
    private TextView stream;
    private ProgressBar progress;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        model = new ViewModelProvider(this).get(WatchModel.class);
        speech = new SpeechOutput(this, this::finishedReading);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                back();
            }
        });
    }

    @Override protected void onStart() {
        super.onStart();
        model.session.listen(this::render);
    }

    @Override protected void onStop() {
        model.session.listen(null);
        speech.stop();
        if (!isChangingConfigurations()) {
            model.session.background();
        }
        super.onStop();
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (ui != null && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
                && event.getAction() == MotionEvent.ACTION_SCROLL) {
            ui.scrollBy(event.getAxisValue(MotionEvent.AXIS_SCROLL));
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    private void navigate(Page page) {
        model.navigate(page);
        render();
    }

    private void back() {
        ChatSession.State state = model.session.state();
        if (state.canStop()) {
            model.session.stop();
        } else if (model.page == Page.HOME) {
            finish();
        } else {
            if (editor != null) {
                editor.hide();
            }
            model.back();
            render();
        }
    }

    private void render() {
        ChatSession.State state = model.session.state();
        if (state.busy() && status != null) {
            updateProgress(state);
            return;
        }
        speech.stop();
        readButton = null;
        editor = null;
        status = null;
        stream = null;
        progress = null;
        ui = new WatchViews(this, model.page == Page.HOME && !state.busy(), this::back);
        ui.root.setKeepScreenOn(state.busy());
        if (state.busy()) {
            status = ui.text("", 15, MINT, 0);
            progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            ui.add(progress, 7);
            progress.getLayoutParams().height = ui.dp(12);
            stream = ui.text("", 16, LIGHT, 7);
            if (state.canStop()) {
                ui.pinStop(model.session::stop);
            }
            updateProgress(state);
        } else {
            switch (model.page) {
                case HOME -> ui.home(state.selected() == Model.STARTER ? R.string.small : R.string.large,
                        this::dictate, () -> write("", 0, true), () -> navigate(Page.MENU));
                case WRITE -> editor = new QuestionEditor(this, ui, model, this::back);
                case CHAT -> chat(state);
                case MENU -> menu(state);
                case HISTORY -> history(state.turns());
                case MODELS -> models(state);
                case ABOUT -> about();
                case RESET -> confirm(R.string.clear_title, getString(R.string.clear_detail),
                        R.string.clear_action, PEACH, () -> {
                            model.navigate(Page.HOME);
                            model.session.reset();
                        });
                case SWITCH -> confirm(R.string.switch_title,
                        getString(R.string.switch_detail, model.switchTo.name()),
                        model.switchTo == Model.STARTER ? R.string.use_starter : R.string.use_larger,
                        MINT, () -> choose(model.switchTo, false));
                case DOWNLOAD -> confirm(R.string.download_title, getString(R.string.download_detail),
                        R.string.download, MINT, () -> choose(Model.LARGER, true));
                case DELETE -> confirm(R.string.remove_title, getString(R.string.remove_detail),
                        R.string.remove, PEACH, () -> {
                            model.back();
                            model.session.removeOptional();
                        });
            }
        }
        setContentView(ui.root);
    }

    private void updateProgress(ChatSession.State state) {
        int message = switch (state.phase()) {
            case PREPARING -> R.string.preparing;
            case GENERATING -> state.partial().isEmpty() ? R.string.writing : R.string.app_name;
            case INSTALLING -> R.string.downloading;
            case VERIFYING -> R.string.verifying;
            case REMOVING -> R.string.removing;
            default -> R.string.working;
        };
        if (!getString(message).contentEquals(status.getText())) {
            status.setText(message);
        }
        int percent = state.progress();
        boolean measured = percent > 0 && state.phase() != ChatSession.Phase.GENERATING;
        progress.setIndeterminate(!measured);
        if (measured) {
            progress.setProgress(percent);
        }
        progress.setVisibility(state.partial().isEmpty() ? View.VISIBLE : View.GONE);
        stream.setVisibility(measured || !state.partial().isEmpty() ? View.VISIBLE : View.GONE);
        stream.setText(measured ? getString(R.string.progress, percent) : state.partial());
    }

    private int message(Issue issue) {
        return switch (issue) {
            case REPLY_STOPPED -> R.string.reply_stopped;
            case INSTALL_STOPPED -> R.string.install_stopped;
            case MODEL_MISSING -> R.string.model_missing;
            case NO_SPACE -> R.string.no_space;
            case VERIFY_FAILED -> R.string.verify_failed;
            case DOWNLOAD_FAILED -> R.string.download_failed;
            case REMOVE_FAILED -> R.string.remove_failed;
            case STORAGE_FAILED -> R.string.storage_failed;
            case ENGINE_UNAVAILABLE -> R.string.engine_unavailable;
            case EMPTY_REPLY -> R.string.empty_reply;
            case INPUT_TOO_LONG -> R.string.input_too_long;
            case TIMEOUT -> R.string.timeout;
            case REPLY_FAILED -> R.string.reply_failed;
            case NONE -> throw new IllegalArgumentException("No issue to display");
        };
    }

    private void chat(ChatSession.State state) {
        if (state.error() != Issue.NONE) {
            question(state.question());
            ui.text(getText(message(state.error())), 15, PEACH, 7);
            if (!state.partial().isEmpty()) {
                ui.text(state.partial(), 15, MUTED, 7);
            }
            ui.button(R.string.try_again, MINT, () -> model.submit(state.question()));
            ui.link(R.string.edit_question, () -> write(state.question(), 0, false));
            ui.link(R.string.models, () -> navigate(Page.MODELS));
        } else if (!state.turns().isEmpty()) {
            ChatSession.Turn turn = state.turns().get(state.turns().size() - 1);
            question(turn.question());
            ui.text(getString(turn.tool() == null ? R.string.app_name : R.string.tool), 13, MINT, 9);
            ui.text(turn.text(), 17, LIGHT, 4);
            if (turn.reply() != null) {
                if (turn.reply().limited()) {
                    ui.text(getText(R.string.answer_limit), 13, PEACH, 8);
                }
                int count = turn.reply().generated();
                ui.text(getResources().getQuantityString(R.plurals.timing, count, count,
                        turn.elapsedMillis() / 1000.0), 12, MUTED, 7);
            } else if (turn.tool().kind() == QuickTools.Kind.TIMER) {
                ui.button(R.string.open_timer, PEACH, () -> openClock(turn.tool().seconds()));
            }
            ui.button(R.string.ask_again, MINT, () -> navigate(Page.HOME));
            readButton = ui.button(R.string.read, SURFACE, () -> read(turn.text()));
        } else {
            ui.button(R.string.speak_prompt, MINT, () -> navigate(Page.HOME));
        }
        if (!state.turns().isEmpty()) {
            ui.link(R.string.history, () -> navigate(Page.HISTORY));
        }
        ui.link(R.string.clear, () -> navigate(Page.RESET));
    }

    private void question(String question) {
        TextView heading = ui.text(question, 14, MUTED, 0);
        heading.setMaxLines(2);
        heading.setEllipsize(TextUtils.TruncateAt.END);
    }

    private void history(List<ChatSession.Turn> turns) {
        ui.title(R.string.history);
        for (int i = turns.size() - 1; i >= 0; --i) {
            ChatSession.Turn turn = turns.get(i);
            ui.text(turn.question(), 14, MINT, 14);
            ui.text(turn.text(), 15, LIGHT, 5);
        }
        ui.link(R.string.back, this::back);
        ui.link(R.string.clear, () -> navigate(Page.RESET));
    }

    private void menu(ChatSession.State state) {
        ui.title(R.string.tools_title);
        if (!state.turns().isEmpty() || state.error() != Issue.NONE) {
            ui.button(R.string.chat, MINT, () -> navigate(Page.CHAT));
        }
        ui.link(R.string.models, () -> navigate(Page.MODELS));
        ui.link(R.string.battery, () -> model.submit(getString(R.string.battery)));
        ui.link(R.string.time, () -> model.submit(getString(R.string.time)));
        ui.link(R.string.date, () -> model.submit(getString(R.string.date)));
        ui.link(R.string.timer, () -> write(getString(R.string.timer_example), 0, false));
        ui.link(R.string.convert, () -> write(getString(R.string.convert_example), 0, false));
        ui.link(R.string.calculate, () -> write(getString(R.string.calculate_example), 0, false));
        ui.link(R.string.about, () -> navigate(Page.ABOUT));
        ui.link(R.string.back, this::back);
    }

    private void models(ChatSession.State state) {
        ui.title(R.string.models);
        ui.text(getString(R.string.active_model, getString(state.selected() == Model.STARTER
                ? R.string.small : R.string.large)), 15, LIGHT, 7);
        if (state.modelError() != Issue.NONE) {
            ui.text(getText(message(state.modelError())), 14, PEACH, 7);
        }
        ui.text(getText(R.string.model_family), 14, MUTED, 12);
        ui.note(R.string.starter_detail);
        if (state.selected() != Model.STARTER) {
            ui.button(R.string.use_starter, MINT, () -> switchModel(Model.STARTER));
        }
        ui.note(R.string.larger_detail);
        if (!state.optionalPresent()) {
            ui.button(R.string.get_larger, MINT, () -> navigate(Page.DOWNLOAD));
        } else {
            if (state.selected() != Model.LARGER) {
                ui.button(R.string.use_larger, MINT, () -> switchModel(Model.LARGER));
            }
            ui.link(R.string.repair, () -> navigate(Page.DOWNLOAD));
            ui.link(R.string.remove, () -> navigate(Page.DELETE));
        }
        ui.link(R.string.back, this::back);
    }

    private void switchModel(Model model) {
        this.model.switchTo = model;
        navigate(Page.SWITCH);
    }

    private void choose(Model choice, boolean download) {
        model.back();
        model.session.choose(choice, download);
    }

    private void confirm(int title, String detail, int action, int color, Runnable onConfirm) {
        ui.title(title);
        ui.text(detail, 15, LIGHT, 8);
        ui.button(action, color, onConfirm);
        ui.link(R.string.cancel, this::back);
    }

    private void about() {
        ui.title(R.string.app_name);
        ui.note(R.string.about_model);
        ui.note(R.string.about_tools);
        ui.note(R.string.about_storage);
        ui.note(R.string.about_privacy);
        ui.note(R.string.credits);
        ui.link(R.string.back, this::back);
    }

    private void write(String draft, int message, boolean keyboard) {
        model.draft = draft;
        model.inputMessage = ChatSession.trimInput(draft).length() > ChatSession.INPUT_LIMIT
                ? R.string.shorten : message;
        navigate(Page.WRITE);
        if (keyboard && editor != null) {
            editor.show();
        }
    }

    private void dictate() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,
                        getResources().getConfiguration().getLocales().get(0).toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.speak_prompt));
        try {
            dictation.launch(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            write("", R.string.voice_unavailable, false);
        }
    }

    private void voiceResult(ActivityResult result) {
        if (result.getResultCode() == RESULT_CANCELED) {
            return;
        }
        Intent data = result.getData();
        List<?> choices = data == null ? null :
                data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        String text = choices != null && !choices.isEmpty() && choices.get(0) instanceof String first
                ? ChatSession.trimInput(first) : "";
        if (result.getResultCode() != RESULT_OK || text.isEmpty()) {
            write("", R.string.no_speech, false);
        } else {
            write(text, 0, false);
        }
    }

    private void openClock(int seconds) {
        Intent intent = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, false);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, R.string.clock_error, Toast.LENGTH_LONG).show();
        }
    }

    private void read(String answer) {
        if (speech.active()) {
            speech.stop();
            finishedReading(0);
        } else {
            readButton.setText(R.string.mute);
            speech.play(answer);
        }
    }

    private void finishedReading(int message) {
        if (readButton != null) {
            readButton.setText(R.string.read);
        }
        if (message != 0) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }
    }
}
