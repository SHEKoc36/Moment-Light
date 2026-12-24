package io.github.shekoc36.momentlight;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Two-piece capsule shared by the side handle, opening motion and app branding. */
public final class CapsuleGlyph extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float openFraction;
    private boolean tucked;

    public CapsuleGlyph(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setOpenFraction(float value) {
        openFraction = Float.isNaN(value) ? 0 : Math.max(0, Math.min(1, value));
        invalidate();
    }
    public float getOpenFraction() { return openFraction; }
    public void setTucked(boolean value) { tucked = value; invalidate(); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(Ui.dp(getContext(), 160), widthSpec),
                resolveSize(Ui.dp(getContext(), 72), heightSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (tucked) { drawHandle(canvas); return; }
        float w = getWidth() - getPaddingLeft() - getPaddingRight();
        float h = getHeight() - getPaddingTop() - getPaddingBottom();
        float scale = Math.min(w / 160f, h / 72f);
        if (scale <= 0) return;
        canvas.save();
        canvas.translate(getPaddingLeft() + w / 2f, getPaddingTop() + h / 2f);
        canvas.scale(scale, scale);
        canvas.rotate(-12);
        drawHalf(canvas, true);
        drawHalf(canvas, false);
        if (openFraction > .1f) {
            float strength = Math.min(1, (openFraction - .1f) / .9f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Ui.dark(getContext()) ? 0xffffe388 : 0xff242421);
            paint.setAlpha(Math.round(255 * strength));
            float r = 7 * strength;
            path.reset(); path.moveTo(0, -r);
            path.quadTo(r*.22f, -r*.22f, r, 0);
            path.quadTo(r*.22f, r*.22f, 0, r);
            path.quadTo(-r*.22f, r*.22f, -r, 0);
            path.quadTo(-r*.22f, -r*.22f, 0, -r); path.close();
            canvas.drawPath(path, paint);
            paint.setAlpha(255);
        }
        canvas.restore();
    }

    private void drawHalf(Canvas canvas, boolean left) {
        canvas.save();
        float sign = left ? -1 : 1;
        canvas.translate(sign * 20 * openFraction, sign * 4 * openFraction);
        canvas.rotate(sign * 8 * openFraction, left ? -22 : 22, 0);
        path.reset();
        if (left) {
            path.moveTo(0, -18); path.lineTo(-25, -18);
            path.cubicTo(-35, -18, -43, -10, -43, 0);
            path.cubicTo(-43, 10, -35, 18, -25, 18);
            path.lineTo(0, 18); path.close();
        } else {
            path.moveTo(0, -18); path.lineTo(25, -18);
            path.cubicTo(35, -18, 43, -10, 43, 0);
            path.cubicTo(43, 10, 35, 18, 25, 18);
            path.lineTo(0, 18); path.close();
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(left ? Ui.accent() : (Ui.dark(getContext()) ? 0xffe9eadb : 0xfffffefa));
        canvas.drawPath(path, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.3f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(0xff242421);
        canvas.drawPath(path, paint);
        if (left) {
            paint.setColor(0xb3ffffff); paint.setStrokeWidth(2); paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(-32, -7, -22, -11, paint);
        }
        canvas.restore();
    }

    private void drawHandle(Canvas canvas) {
        float unit = getResources().getDisplayMetrics().density;
        float pad = Math.max(1, unit);
        float h = Math.min(getHeight() - 2 * pad, 36 * unit);
        if (h <= 0) return;
        float top = (getHeight() - h) / 2f;
        paint.setStyle(Paint.Style.FILL); paint.setColor(Ui.accent());
        canvas.drawRoundRect(pad, top, getWidth()+h/2, top+h, h/2, h/2, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(1.2f*unit); paint.setColor(0xff242421);
        canvas.drawRoundRect(pad, top, getWidth()+h/2, top+h, h/2, h/2, paint);
        paint.setStrokeWidth(unit); paint.setStrokeCap(Paint.Cap.ROUND);
        float x = Math.min(getWidth()*.62f, 11*unit);
        canvas.drawLine(x, top+h*.38f, x, top+h*.62f, paint);
    }
}
