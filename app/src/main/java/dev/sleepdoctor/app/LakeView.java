package dev.sleepdoctor.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.Random;

/** Static vector landscape. No frame loop while monitoring. */
final class LakeView extends View {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final Picture scene = new Picture();

    LakeView(Context context) {
        super(context);
        if (android.os.Build.VERSION.SDK_INT < 28) setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    @Override protected void onDraw(Canvas canvas) {
        scene.draw(canvas);
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        if (width == 0 || height == 0) return;
        Canvas canvas = scene.beginRecording(width, height);
        paintScene(canvas);
        scene.endRecording();
    }

    private void paintScene(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float x = w * .50f, y = h * .40f, r = Math.min(w,h) * .113f;
        Random rand = new Random(723);
        ink.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xff091422, 0xff122a46, 0xff38627c, 0xff699399, 0xff162e45, 0xff091422},
                new float[]{0, .32f, .58f, .686f, .75f, 1}, Shader.TileMode.CLAMP));
        canvas.drawPaint(ink);
        ink.setShader(new RadialGradient(x, y, r * 3.1f, 0x65bdeee4, 0x00a9d9f6, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, r * 3.1f, ink);
        ink.setShader(null);
        for (int i = 0; i < 95; i++) {
            float sx = rand.nextFloat() * w, sy = rand.nextFloat() * h * .63f;
            if (Math.hypot(sx - x, sy - y) < 1.22f * r) continue;
            ink.setColor(0xffdaefef);
            ink.setAlpha(55 + rand.nextInt(160));
            canvas.drawCircle(sx, sy, r * (.005f + rand.nextFloat() * .015f), ink);
            if (i % 13 == 0) {
                ink.setStrokeWidth(.011f * r);
                canvas.drawLine(sx - .052f*r, sy, sx + .052f*r, sy, ink);
                canvas.drawLine(sx, sy - .075f*r, sx, sy + .075f*r, ink);
            }
        }
        shape.reset();
        shape.addCircle(x, y, r, Path.Direction.CW);
        Path cut = new Path();
        cut.addCircle(x + .49f*r, y - .4f*r, .91f*r, Path.Direction.CW);
        shape.op(cut, Path.Op.DIFFERENCE);
        ink.setColor(0xfffff2ca);
        canvas.drawPath(shape, ink);

        for (int layer = 0; layer < 3; layer++) {
            ink.setColor(new int[]{0xff305271, 0xff1c3a56, 0xff10263c}[layer]);
            shape.reset();
            shape.moveTo(0, .69f*h);
            for (int i = 0; i <= 180; i++) {
                double f = i / 180.0;
                double edge = Math.abs(f - .5) * 2;
                double ridge = .655 + .026*layer - edge * (.19 - .048*layer)
                        + .027*Math.sin(f*19 + layer*2.4) + .014*Math.sin(f*44 + layer)
                        + .007*Math.cos(f*102) + rand.nextDouble()*.008;
                shape.lineTo((float)f*w, (float)Math.min(.69, ridge)*h);
            }
            shape.lineTo(w, .69f*h);
            canvas.drawPath(shape, ink);
        }
        for (int i = 0; i < 170; i++) {
            float t = rand.nextFloat();
            float py = h * (.693f + .25f*t);
            float px = x + (rand.nextFloat() - .5f) * w * (i < 110 ? .24f + .28f*t : 1);
            ink.setColor(i < 110 ? 0xffffefd1 : 0xff96cfd3);
            ink.setAlpha((int)((1-t)*(35 + rand.nextInt(115))));
            ink.setStrokeWidth(r * (.005f + .02f*rand.nextFloat()));
            canvas.drawLine(px, py, px + r * rand.nextFloat() * .4f, py, ink);
        }
        for (int side = 0; side <= 1; side++) {
            canvas.save();
            if (side == 1) canvas.scale(-1, 1, x, 0);
            ink.setColor(0xff091422);
            shape.reset();
            shape.moveTo(0, h);
            for (int i = 0; i <= 90; i++) {
                float f = i / 90f;
                float px = f*w*.52f;
                float py = h*(.71f + .29f*f + .023f*(float)Math.sin(12*f+side));
                shape.lineTo(px, py);
                if (i < 55) tree(canvas, px, py, h*(.065f+rand.nextFloat()*.25f)*(1-i/55f));
            }
            shape.lineTo(w*.52f, h);
            canvas.drawPath(shape, ink);
            canvas.restore();
        }
    }

    private void tree(Canvas c, float x, float y, float height) {
        Path fir = new Path();
        for (int i = 0; i < 6; i++) {
            float radius = height*(.03f + i*.017f);
            float top = y - height*(1 - i*.133f);
            fir.moveTo(x, top);
            fir.lineTo(x + radius, top + height*.36f);
            fir.lineTo(x - radius, top + height*.36f);
            fir.close();
        }
        c.drawPath(fir, ink);
    }
}
