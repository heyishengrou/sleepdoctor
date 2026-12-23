package dev.sleepdoctor.app;

import android.content.Context;
import android.util.Log;
import ai.onnxruntime.*;
import dev.sleepdoctor.core.EventDetector;

import java.io.*;
import java.nio.FloatBuffer;
import java.util.Collections;

/** CED-tiny from the pinned Sleep Secret export. The output named logits already contains sigmoid scores. */
final class ModelProvider {
    static SoundModel open(Context context) {
        if ("gray".equals(BuildConfig.BUILD_TYPE) &&
                !context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("ced",false)) {
            return new SoundModel(context);
        }
        try (InputStream file = context.getAssets().open("ced-tiny.onnx");
             ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             OrtSession.SessionOptions opts = new OrtSession.SessionOptions()) {
            byte[] chunk = new byte[32768];
            for (int n; (n = file.read(chunk)) != -1;) bytes.write(chunk,0,n);
            opts.setIntraOpNumThreads(1);
            opts.setInterOpNumThreads(1);
            OrtEnvironment env = OrtEnvironment.getEnvironment();
            OrtSession session = env.createSession(bytes.toByteArray(), opts);
            EventDetector detector = new EventDetector(EventDetector.Profile.CED_TINY, (pcm,out) -> {
                try (OnnxTensor input = OnnxTensor.createTensor(env,FloatBuffer.wrap(pcm),new long[]{1,pcm.length});
                     OrtSession.Result result = session.run(Collections.singletonMap("waveform",input))) {
                    OnnxValue tensor = result.get("logits").orElseThrow(IllegalStateException::new);
                    float[] scores = ((float[][])tensor.getValue())[0];
                    if (scores.length != out[0].length) throw new IllegalStateException("CED output size");
                    System.arraycopy(scores,0,out[0],0,scores.length);
                } catch (OrtException ex) {
                    throw new IllegalStateException("CED inference",ex);
                }
            });
            return new SoundModel(detector, () -> {
                try { session.close(); }
                catch (OrtException ex) { Log.w("CedLab","Could not close runtime",ex); }
            });
        } catch (IOException | OrtException | RuntimeException | LinkageError ex) {
            Log.e("CedLab","Could not initialize CED",ex);
            return new SoundModel(null,null);
        }
    }
}
