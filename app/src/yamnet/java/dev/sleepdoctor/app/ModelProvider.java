package dev.sleepdoctor.app;

import android.content.Context;

final class ModelProvider {
    static SoundModel open(Context context) { return new SoundModel(context); }
}
