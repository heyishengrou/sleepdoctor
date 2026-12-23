package dev.sleepdoctor.app;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import java.io.*;
import java.nio.channels.FileChannel;
import org.tensorflow.lite.Interpreter;
import dev.sleepdoctor.core.EventDetector;

/** Optional on-device analysis. Failure degrades to the original sound meter. */
final class SoundModel implements AutoCloseable {
    private Runnable release;
    private EventDetector events;
    private final boolean ced;
    boolean unavailable;

    SoundModel(EventDetector detector, Runnable release) {
        ced = true;
        this.events = detector;
        this.release = release;
        this.unavailable = detector == null;
    }

    SoundModel(Context context) {
        ced = false;
        try (AssetFileDescriptor file = context.getAssets().openFd("yamnet.tflite");
             FileInputStream input = new FileInputStream(file.getFileDescriptor())) {
            Interpreter model = new Interpreter(input.getChannel().map(FileChannel.MapMode.READ_ONLY,
                    file.getStartOffset(), file.getDeclaredLength()), new Interpreter.Options().setNumThreads(1));
            release = model::close;
            if (model.getInputTensor(0).numElements()!=EventDetector.WINDOW ||
                model.getOutputTensor(0).numElements()!=521) throw new IllegalStateException("YAMNet shape");
            events = new EventDetector(model::run);
        } catch (IOException | RuntimeException | LinkageError failure) {
            unavailable = true;
            close();
        }
    }

    void observe(dev.sleepdoctor.core.NightAudio journal) {
        if (events!=null) events.observe(journal);
    }

    void accept(short[] data, int length) {
        if (unavailable) return;
        try {
            events.accept(data,length);
        } catch (RuntimeException | LinkageError failure) {
            if (BuildConfig.DEBUG) android.util.Log.e("SoundModel","Inference unavailable",failure);
            unavailable = true;
            close();
        }
    }

    void save(android.content.SharedPreferences.Editor edit) {
        edit.putBoolean("modelError",unavailable).putBoolean("ced",ced);
        if (events == null) return;
        edit.putInt("snore",events.snoring()).putInt("voice",events.voice())
                .putInt("cough",events.coughing()).putInt("inferences",events.inferences())
                .putInt("windows",events.windows());
    }

    @Override public void close() {
        if (release != null) release.run();
        release = null;
    }
}
