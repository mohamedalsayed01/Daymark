package dev.daymark.watch;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class WatchTest {
    private ActivityScenario<MainActivity> scenario;

    @Before public void launch() {
        scenario = ActivityScenario.launch(MainActivity.class);
        awaitIdle();
    }

    @After public void close() {
        if (scenario != null) {
            scenario.close();
        }
    }

    private static WatchModel model(MainActivity activity) {
        return new ViewModelProvider(activity).get(WatchModel.class);
    }

    private ChatSession.State awaitIdle() {
        AtomicReference<ChatSession.State> state = new AtomicReference<>();
        long limit = SystemClock.elapsedRealtime() + 130_000;
        do {
            scenario.onActivity(a -> state.set(model(a).session.state()));
            if (!state.get().busy()) {
                return state.get();
            }
            SystemClock.sleep(50);
        } while (SystemClock.elapsedRealtime() < limit);
        throw new AssertionError("Stuck in " + state.get().phase());
    }

    private static View find(View view, Predicate<View> matches) {
        if (matches.test(view)) {
            return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); ++i) {
                View child = find(group.getChildAt(i), matches);
                if (child != null) {
                    return child;
                }
            }
        }
        return null;
    }

    private static View control(MainActivity activity, int description) {
        String label = activity.getString(description);
        View button = find(activity.findViewById(android.R.id.content),
                v -> v.isClickable() && (label.equals(v.getContentDescription())
                || v instanceof TextView text && label.contentEquals(text.getText())));
        assertNotNull("Missing control " + label, button);
        return button;
    }

    private static void tap(MainActivity activity, int description) {
        assertTrue(control(activity, description).performClick());
    }

    private static EditText input(MainActivity activity) {
        EditText edit = (EditText) find(activity.findViewById(android.R.id.content),
                v -> v instanceof EditText);
        assertNotNull("Missing keyboard input", edit);
        return edit;
    }

    private static void type(MainActivity activity, String text) {
        tap(activity, R.string.type);
        input(activity).setText(text);
        tap(activity, R.string.send);
    }

    private void dictate(int result, Intent response) {
        Instrumentation test = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor monitor = test.addMonitor(
                new IntentFilter(RecognizerIntent.ACTION_RECOGNIZE_SPEECH),
                new Instrumentation.ActivityResult(result, response), true);
        try {
            scenario.onActivity(a -> tap(a, R.string.speak));
            test.waitForIdleSync();
            assertEquals(1, monitor.getHits());
        } finally {
            test.removeMonitor(monitor);
        }
    }

    @Test public void dictationShowsEditableTextAndNeverAutomaticallyStartsATimer() {
        Intent result = new Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS,
                new ArrayList<>(List.of("مؤقت ٣ دقائق", "timer 3 minutes")));
        dictate(Activity.RESULT_OK, result);
        scenario.onActivity(a -> {
            assertEquals(WatchModel.Page.WRITE, model(a).page);
            assertEquals("مؤقت ٣ دقائق", input(a).getText().toString());
            assertTrue(model(a).session.state().turns().isEmpty());
            input(a).setText("مؤقت ٤ دقائق");
            tap(a, R.string.send);
            assertEquals(240, model(a).session.state().turns().get(0).tool().seconds());
            assertTrue(control(a, R.string.open_timer).isEnabled());
        });
    }

    @Test public void cancelledAndEmptyDictationKeepKeyboardAccess() {
        dictate(Activity.RESULT_CANCELED, null);
        scenario.onActivity(a -> {
            assertEquals(WatchModel.Page.HOME, model(a).page);
            assertTrue(control(a, R.string.type).isEnabled());
        });
        dictate(Activity.RESULT_OK, new Intent());
        scenario.onActivity(a -> {
            assertEquals(WatchModel.Page.WRITE, model(a).page);
            assertEquals(R.string.no_speech, model(a).inputMessage);
            input(a).setText("٣ × ٤");
            tap(a, R.string.send);
            assertEquals("١٢", model(a).session.state().turns().get(0).text());
        });
    }

    @Test public void arabicResourcesEnableRtlAndEveryLocalizedToolExampleWorks() {
        scenario.onActivity(a -> {
            Configuration config = new Configuration(a.getResources().getConfiguration());
            config.setLocale(Arabic.LOCALE);
            var resources = a.createConfigurationContext(config).getResources();
            assertEquals(View.LAYOUT_DIRECTION_RTL, resources.getConfiguration().getLayoutDirection());
            assertEquals("إرسال", resources.getString(R.string.send));
            for (int id : new int[]{R.string.timer_example, R.string.calculate_example,
                    R.string.convert_example, R.string.time, R.string.date, R.string.battery}) {
                assertTrue(model(a).submit(resources.getString(id)));
                ChatSession.State state = model(a).session.state();
                assertFalse(state.busy());
                assertNotNull(state.turns().get(state.turns().size() - 1).tool());
            }
        });
    }

    @Test public void invisibleSpeechAndKeyboardTextStayInTheEditor() {
        Intent result = new Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS,
                new ArrayList<>(List.of("\u200f\u00a0\u200b")));
        dictate(Activity.RESULT_OK, result);
        scenario.onActivity(a -> {
            assertEquals(R.string.no_speech, model(a).inputMessage);
            input(a).setText("\u200e\u3000");
            tap(a, R.string.send);
            assertEquals(R.string.no_text, model(a).inputMessage);
            assertTrue(model(a).session.state().turns().isEmpty());
            input(a).setText("\u061c١٥ ناقص ٦\u200f");
            tap(a, R.string.send);
            assertEquals("٩", model(a).session.state().turns().get(0).text());
        });
    }

    @Test public void missingRecognizerOffersManualInput() {
        Instrumentation test = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent request) {
                assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, request.getAction());
                assertTrue(request.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false));
                throw new ActivityNotFoundException("No speech provider installed");
            }
        };
        test.addMonitor(monitor);
        try {
            scenario.onActivity(a -> {
                tap(a, R.string.speak);
                assertEquals(R.string.voice_unavailable, model(a).inputMessage);
                assertTrue(input(a).isEnabled());
                input(a).setText("4 times 5");
                tap(a, R.string.send);
                assertEquals("20", model(a).session.state().turns().get(0).text());
            });
        } finally {
            test.removeMonitor(monitor);
        }
    }

    @Test public void clockReceivesOnlyTheConfirmedDurationAndShowsItsUi() {
        AtomicReference<Intent> handoff = new AtomicReference<>();
        Instrumentation test = InstrumentationRegistry.getInstrumentation();
        Instrumentation.ActivityMonitor blockClock = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent request) {
                handoff.set(request);
                return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        test.addMonitor(blockClock);
        try {
            scenario.onActivity(a -> {
                type(a, "ظبط تايمر دقيقتين");
                assertNull(handoff.get());
                tap(a, R.string.open_timer);
                assertNotNull(handoff.get());
                assertEquals(AlarmClock.ACTION_SET_TIMER, handoff.get().getAction());
                assertEquals(120, handoff.get().getIntExtra(AlarmClock.EXTRA_LENGTH, -1));
                assertFalse(handoff.get().getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, true));
            });
        } finally {
            test.removeMonitor(blockClock);
        }
    }

    @Test public void readingUsesAnInstalledLocalVoiceInTheRequestedLanguageOnly() {
        Voice english = new Voice("english", Locale.US, 300, 300, false, Set.of());
        Voice arabic = new Voice("arabic", Arabic.LOCALE, 300, 300, false, Set.of());
        Voice remote = new Voice("remote", Arabic.LOCALE, 300, 300, true, Set.of());
        Voice missing = new Voice("missing", Locale.US, 300, 300, false,
                Set.of(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED));
        assertSame(arabic, SpeechOutput.offlineVoice(Set.of(english, remote, arabic), Arabic.LOCALE));
        assertSame(english, SpeechOutput.offlineVoice(Set.of(missing, english), Locale.UK));
        assertNull(SpeechOutput.offlineVoice(Set.of(remote, english), Arabic.LOCALE));
        assertNull(SpeechOutput.offlineVoice(Set.of(arabic, missing), Locale.US));
        assertNull(SpeechOutput.offlineVoice(null, Locale.US));
    }

    @Test public void inputValidationImeAndConfirmedReset() {
        scenario.onActivity(a -> {
            tap(a, R.string.type);
            EditText edit = input(a);
            assertFalse(edit.isSaveEnabled());
            assertEquals(EditorInfo.IME_ACTION_SEND, edit.getImeOptions() & EditorInfo.IME_MASK_ACTION);
            edit.setText("   ");
            tap(a, R.string.send);
            assertEquals(R.string.no_text, model(a).inputMessage);
            edit.setText(String.join("", Collections.nCopies(241, "x")));
            tap(a, R.string.send);
            assertEquals(R.string.shorten, model(a).inputMessage);
            edit.setText(" 1 / 3 ");
            edit.onEditorAction(EditorInfo.IME_ACTION_SEND);
            assertEquals(WatchModel.Page.CHAT, model(a).page);
            assertEquals("0.333333", model(a).session.state().turns().get(0).text());
            tap(a, R.string.clear);
            tap(a, R.string.cancel);
            assertEquals(1, model(a).session.state().turns().size());
            tap(a, R.string.clear);
            tap(a, R.string.clear_action);
            assertEquals(WatchModel.Page.HOME, model(a).page);
            assertTrue(model(a).session.state().turns().isEmpty());
        });
    }

    @Test public void toolsAndTimerAreLocalAndRequireExplicitClockHandoff() {
        scenario.onActivity(a -> {
            tap(a, R.string.tools);
            tap(a, R.string.timer);
            assertEquals(a.getString(R.string.timer_example), model(a).draft);
            tap(a, R.string.send);
            ChatSession.Turn timer = model(a).session.state().turns().get(0);
            assertEquals(300, timer.tool().seconds());
            assertNull(timer.reply());
            assertTrue(control(a, R.string.open_timer).isEnabled());
            // No external timer is created by this test.
            tap(a, R.string.ask_again);
            tap(a, R.string.tools);
            tap(a, R.string.battery);
            List<ChatSession.Turn> turns = model(a).session.state().turns();
            assertEquals(2, turns.size());
            assertNotNull(turns.get(1).tool());
            tap(a, R.string.history);
            assertEquals(WatchModel.Page.HISTORY, model(a).page);
            a.getOnBackPressedDispatcher().onBackPressed();
            assertEquals(WatchModel.Page.CHAT, model(a).page);
        });
    }

    @Test public void draftSurvivesRecreationAndIsDiscardedOnBack() {
        scenario.onActivity(a -> {
            tap(a, R.string.tools);
            tap(a, R.string.convert);
            input(a).setText("32 F to C");
        });
        scenario.recreate();
        scenario.onActivity(a -> {
            assertEquals("32 F to C", input(a).getText().toString());
            tap(a, R.string.back);
            assertEquals(WatchModel.Page.MENU, model(a).page);
            assertEquals("", model(a).draft);
            tap(a, R.string.models);
            if (!model(a).session.state().optionalPresent()) {
                tap(a, R.string.get_larger);
                assertEquals(WatchModel.Page.DOWNLOAD, model(a).page);
                tap(a, R.string.cancel);
                assertFalse(model(a).session.state().busy());
                assertEquals(Model.STARTER, model(a).session.state().selected());
            }
        });
    }

    @Test public void realReplySurvivesRecreationAndBackground() {
        scenario.onActivity(a -> {
            type(a, "What is the capital of France?");
            assertTrue(model(a).session.state().asking());
            assertTrue(control(a, R.string.stop).isEnabled());
        });
        scenario.recreate();
        ChatSession.State result = awaitIdle();
        assertEquals(Issue.NONE, result.error());
        assertEquals(1, result.turns().size());
        ChatSession.Turn answer = result.turns().get(0);
        assertNotNull(answer.reply());
        assertTrue(answer.firstMillis() >= 0 && answer.firstMillis() <= answer.elapsedMillis());
        assertFalse(answer.text().isEmpty());
        scenario.moveToState(Lifecycle.State.CREATED);
        scenario.moveToState(Lifecycle.State.RESUMED);
        scenario.onActivity(a -> {
            assertEquals(answer, model(a).session.state().turns().get(0));
            assertTrue(control(a, R.string.read).isEnabled());
            tap(a, R.string.ask_again);
            type(a, "2 x 4");
            assertEquals("8", model(a).session.state().turns().get(1).text());
        });
    }

    @Test public void stopThenRetryDoesNotCommitStaleReply() {
        scenario.onActivity(a -> {
            type(a, "What is the capital of France?");
            tap(a, R.string.stop);
            assertFalse(model(a).session.state().busy());
            assertTrue(model(a).session.state().turns().isEmpty());
            assertEquals(Issue.REPLY_STOPPED, model(a).session.state().error());
            tap(a, R.string.try_again);
        });
        ChatSession.State result = awaitIdle();
        assertEquals(Issue.NONE, result.error());
        assertEquals(1, result.turns().size());
        assertEquals(0, result.turns().get(0).reply().reused());
    }
}
