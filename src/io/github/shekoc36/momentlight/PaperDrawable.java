package io.github.shekoc36.momentlight;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** Paper surface with a small lower-left corner. Shadow and tape stay within its bounds. */
public final class PaperDrawable extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final RectF face = new RectF();
    private final float density;
    private final boolean featured;
    private final boolean dark;
    private int drawableAlpha = 255;
    private ColorFilter colorFilter;

    public PaperDrawable(Context context, boolean featured) {
        this.featured = featured;
        dark = Ui.dark(context);
        density = context.getResources().getDisplayMetrics().density;
    }

    @Override public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        int save = canvas.save();
        canvas.clipRect(bounds);
        float shadowX = (featured ? 3 : 1.5f) * density;
        float shadowY = (featured ? 4 : 3) * density;
        float top = (featured ? 9 : 1) * density;
        float border = density;
        face.set(bounds.left + border, bounds.top + top,
                bounds.right - shadowX - border, bounds.bottom - shadowY - border);
        if (face.width() <= 0 || face.height() <= 0) {
            canvas.restoreToCount(save);
            return;
        }
        float radius = Math.min(24 * density, Math.min(face.width(), face.height()) / 2f);
        float small = Math.min(5 * density, radius);
        shape.reset();
        shape.addRoundRect(face, new float[]{radius,radius,radius,radius,radius,radius,small,small}, Path.Direction.CW);

        paint.setStyle(Paint.Style.FILL);
        // Restrained offset layers provide paper lift without clipping a blurred outer shadow.
        int shadow = dark ? 0xff202718 : 0xffe7e5d8;
        canvas.save();
        canvas.translate(shadowX, shadowY);
        color(shadow, featured ? 150 : 90);
        canvas.drawPath(shape, paint);
        canvas.restore();
        canvas.save();
        canvas.translate(shadowX * .55f, shadowY * .55f);
        color(shadow, featured ? 100 : 65);
        canvas.drawPath(shape, paint);
        canvas.restore();

        color(dark ? (featured ? 0xff353b2b : 0xff2c3227)
                   : (featured ? 0xfffffef5 : 0xfffffefa), 255);
        canvas.drawPath(shape, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(border);
        color(dark ? (featured ? 0xffa7ad93 : 0xff525a46)
                   : (featured ? 0xff5f6054 : 0xffdeded4), 255);
        canvas.drawPath(shape, paint);

        if (featured) {
            paint.setStyle(Paint.Style.FILL);
            float tapeWidth = Math.min(47 * density, face.width() * .26f);
            float tapeHeight = 14 * density;
            float centerX = face.right - Math.min(56 * density, face.width() * .28f);
            float centerY = face.top + density;
            canvas.save();
            canvas.rotate(6, centerX, centerY);
            color(0xffffdf6a, 192);
            canvas.drawRect(centerX-tapeWidth/2, centerY-tapeHeight/2,
                    centerX+tapeWidth/2, centerY+tapeHeight/2, paint);
            canvas.restore();
        }
        canvas.restoreToCount(save);
    }

    private void color(int value, int opacity) {
        paint.setColor(value);
        paint.setAlpha(Color.alpha(value) * opacity / 255 * drawableAlpha / 255);
        paint.setColorFilter(colorFilter);
    }

    @Override public void setAlpha(int alpha) { drawableAlpha = Math.max(0, Math.min(255, alpha)); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { colorFilter = filter; invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
