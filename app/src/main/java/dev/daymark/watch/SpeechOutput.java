package dev.daymark.watch;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntConsumer;

/** Creates a system speech client only after an explicit playback request. */
final class SpeechOutput {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final IntConsumer finished;
    private TextToSpeech tts;
    private int generation;

    SpeechOutput(Context context, IntConsumer finished) {
        this.context = context.getApplicationContext();
        this.finished = finished;
    }

    boolean active() {
        return tts != null;
    }

    void play(String text) {
        stop();
        int request = generation;
        try {
            tts = new TextToSpeech(context, status ->
                    main.post(() -> ready(request, status, text)));
            main.postDelayed(() -> complete(request, R.string.voice_error), 90_000);
        } catch (RuntimeException unavailable) {
            complete(request, R.string.voice_error);
        }
    }

    private void ready(int request, int status, String text) {
        if (request != generation || tts == null) {
            return;
        }
        if (status != TextToSpeech.SUCCESS) {
            complete(request, R.string.no_voice);
            return;
        }
        try {
            Voice voice = offlineVoice(tts.getVoices(), Arabic.contains(text) ? Arabic.LOCALE : Locale.US);
            if (voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS) {
                complete(request, R.string.no_voice);
                return;
            }
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {
                    // The button already offers Stop while the engine is initializing.
                }

                @Override public void onDone(String id) {
                    main.post(() -> complete(request, 0));
                }

                // This deprecated overload remains abstract on UtteranceProgressListener.
                @SuppressWarnings("deprecation")
                @Override public void onError(String id) {
                    main.post(() -> complete(request, R.string.voice_error));
                }
            });
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "daymark") != TextToSpeech.SUCCESS) {
                complete(request, R.string.voice_error);
            }
        } catch (RuntimeException unavailable) {
            complete(request, R.string.voice_error);
        }
    }

    static Voice offlineVoice(Set<Voice> voices, Locale preferred) {
        Voice fallback = null;
        if (voices != null) {
            for (Voice voice : voices) {
                if (voice.isNetworkConnectionRequired()
                        || !preferred.getLanguage().equals(voice.getLocale().getLanguage())
                        || voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) {
                    continue;
                }
                if (preferred.equals(voice.getLocale())) {
                    return voice;
                }
                fallback = voice;
            }
        }
        return fallback;
    }

    private void complete(int request, int error) {
        if (generation == request) {
            stop();
            finished.accept(error);
        }
    }

    void stop() {
        generation++;
        main.removeCallbacksAndMessages(null);
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
    }
}
