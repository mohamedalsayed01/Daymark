package dev.daymark.watch;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Build;
import android.text.format.DateFormat;
import androidx.lifecycle.AndroidViewModel;
import java.io.File;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public final class WatchModel extends AndroidViewModel {
    enum Page { HOME, WRITE, CHAT, MENU, MODELS, HISTORY, RESET, SWITCH, DOWNLOAD, DELETE, ABOUT }

    // A new activity must wait for any previous session to finish unmapping the same file.
    private static final Executor WORKER = Executors.newSingleThreadExecutor(
            task -> new Thread(task, "daymark-inference"));
    private static final String LARGER = "use_larger";
    private final ArrayDeque<Page> backStack = new ArrayDeque<>();
    final ChatSession session;
    Page page = Page.HOME;
    Model switchTo = Model.STARTER;
    String draft = "";
    int inputMessage;

    public WatchModel(Application app) {
        super(app);
        SharedPreferences preferences = app.getSharedPreferences("daymark", Application.MODE_PRIVATE);
        Model preferred = preferences.getBoolean(LARGER, false) ? Model.LARGER : Model.STARTER;
        ModelStore models = new ModelStore(new File(app.getNoBackupFilesDir(), "models"),
                (model, stop) -> model.bundled() ? app.getAssets().open(model.fileName())
                        : ModelDownload.open(model, stop));
        session = new ChatSession(WORKER, app.getMainExecutor(), models,
                new NativeEngine(Build.SUPPORTED_ABIS[0]),
                preferred, model -> preferences.edit().putBoolean(LARGER, model == Model.LARGER).apply());
    }

    void navigate(Page next) {
        if (next == Page.HOME || next == Page.CHAT) {
            backStack.clear();
        } else if (page != next) {
            backStack.push(page);
        }
        page = next;
    }

    void back() {
        if (page == Page.WRITE) {
            draft = "";
            inputMessage = 0;
        }
        page = backStack.isEmpty() ? Page.HOME : backStack.pop();
    }

    boolean submit(String text) {
        String trimmed = ChatSession.trimInput(text);
        if (trimmed.isEmpty() || trimmed.length() > ChatSession.INPUT_LIMIT || session.state().busy()) {
            return false;
        }
        Application app = getApplication();
        BatteryManager manager = app.getSystemService(BatteryManager.class);
        int battery = manager == null ? -1 : manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        draft = "";
        inputMessage = 0;
        navigate(Page.CHAT);
        return session.ask(trimmed, Clock.systemDefaultZone(), battery, DateFormat.is24HourFormat(app));
    }

    @Override protected void onCleared() {
        session.close();
    }
}
